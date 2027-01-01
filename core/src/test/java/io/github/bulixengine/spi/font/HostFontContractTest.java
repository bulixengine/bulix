package io.github.bulixengine.spi.font;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.spi.element.HostDrawing;
import io.github.bulixengine.spi.image.SurfaceImage;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 字形をホストが描く書体（{@link HostFont}・{@code ExtensionResources#fonts}。BX-365F）の契約: 測定は書体の送り幅、描画は書体が返した中身を
 * 片の矩形へ貼る。{@code font-family} の並びの順（ビューの書体・{@code @font-face} との先後）、答えの記憶と {@code invalidate().fonts()}、
 * 描き手の例外、欄の文字を聞かないことを公開の口だけで確かめる。以前は MOD がエンジンの内部の書体の解決とフレームごとの中身の集め
 * （{@code HostTextures}）で同じことをしていた。
 */
class HostFontContractTest {

    private static final int W = 200;
    private static final int H = 60;
    private static final int INK = 0xFF00C000;

    /** 1 字 6 px（太字 7 px）、1em = 10 px の書体。描くときは片の画素の大きさの単色の画像（同じ片には同じ参照）。 */
    static final class BoxFont implements HostFont {
        final List<HostTextRun> runs = Collections.synchronizedList(new ArrayList<>());
        final Map<HostTextRun, SurfaceImage> drawn = Collections.synchronizedMap(new HashMap<>());
        volatile float perChar = 6f;
        volatile boolean fail;

        @Override public float unitsPerEm() { return 10f; }
        @Override public float ascent() { return 8f; }
        @Override public float descent() { return 2f; }
        @Override public float advance(String text, boolean bold) { return text.length() * (bold ? perChar + 1f : perChar); }

        @Override
        public HostDrawing draw(HostTextRun run) {
            runs.add(run);
            if (fail) throw new IllegalStateException("描けない");
            return HostDrawing.pixels(drawn.computeIfAbsent(run, r -> {
                int[] px = new int[r.pixelWidth() * r.pixelHeight()];
                Arrays.fill(px, INK);
                return SurfaceImage.of(r.pixelWidth(), r.pixelHeight(), px);
            }));
        }
    }

    private static View view(String body, BoxFont font, AtomicInteger asked) {
        return BulixEngine.html("<html><body style='margin:0;background:#fff'>" + body + "</body></html>").size(W, H).clearColor(0xFFFFFFFF)
                .extension(ctx -> ctx.resources().fonts(name -> {
                    if (asked != null) asked.incrementAndGet();
                    return name.equals("box") ? font : null;
                }))
                .build();
    }

    private static DOMRect rect(View v, String id) {
        AtomicReference<DOMRect> r = new AtomicReference<>();
        v.post(w -> r.set(w.getDocument().getElementById(id).getBoundingClientRect())).join();
        return r.get();
    }

    private static int pixel(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    @Test
    void textInAHostFontIsMeasuredWithItsAdvancesAndDrawnByTheFont() {
        BoxFont font = new BoxFont();
        try (View v = view("<span id='t' style='font: 20px Box, sans-serif; color: #123456'>abcd</span>", font, null)) {
            v.frame(0, true);
            DOMRect r = rect(v, "t");
            assertEquals(48.0, r.getWidth(), 0.01, "4 字 × 6 px × (20 / 10)");
            assertFalse(font.runs.isEmpty(), "書体に描かせた");
            HostTextRun run = font.runs.getLast();
            assertEquals("abcd", run.text());
            assertEquals("box", run.family());
            assertEquals(20f, run.fontSize(), 0.01f);
            assertEquals(0xFF123456, run.color());
            assertFalse(run.bold());
            assertTrue(run.baseline() > 0f && run.baseline() <= run.height(), "ベースラインは片の中: " + run);
            assertEquals((int) Math.ceil(run.width()), run.pixelWidth(), "倍率 1 なら片の幅の画素");
            int cx = (int) (r.getX() + r.getWidth() / 2), cy = (int) (r.getY() + r.getHeight() / 2);
            assertEquals(INK, pixel(v, cx, cy), "書体が返した画素を片の矩形へ貼る");
            assertEquals(0xFFFFFFFF, pixel(v, W - 2, H - 2), "片の外は背景");
        }
    }

    @Test
    void boldRunsUseTheBoldAdvanceAndSayBold() {
        BoxFont font = new BoxFont();
        try (View v = view("<b id='t' style='font-family: Box; font-size: 10px'>ab</b>", font, null)) {
            v.frame(0, true);
            assertEquals(14.0, rect(v, "t").getWidth(), 0.01, "太字は 1 字 7 px");
            assertTrue(font.runs.getLast().bold());
        }
    }

    @Test
    void theFamilyListOrderDecidesBetweenAViewFontAndTheHostFont() throws IOException {
        byte[] ahem = Files.readAllBytes(Path.of("core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf"));
        BoxFont font = new BoxFont();
        String body = "<span id='a' style='font: 20px Ahem, Box'>abcd</span><br><span id='b' style='font: 20px Box, Ahem'>abcd</span>";
        try (View v = BulixEngine.html("<html><body style='margin:0'>" + body + "</body></html>").size(W, H).font("Ahem", ahem)
                .extension(ctx -> ctx.resources().fonts(name -> name.equals("box") ? font : null)).build()) {
            v.frame(0, true);
            assertEquals(80.0, rect(v, "a").getWidth(), 0.01, "前にあるビューの書体（Ahem は 1em 四方）");
            assertEquals(48.0, rect(v, "b").getWidth(), 0.01, "前にあるホストの書体");
            assertTrue(font.runs.stream().allMatch(r -> r.fontSize() == 20f) && !font.runs.isEmpty());
            assertEquals(1, font.runs.stream().map(HostTextRun::text).distinct().count(), "描かせたのは b の片だけ");
        }
    }

    @Test
    void theElementLanguageStillReachesOutlineFontsWhenAHostFontIsInstalled() throws IOException {
        // BX-361H: 要素の言語は輪郭の書体の locl へ届く。ホストの書体の拡張を入れたビューでも、ホストが答えない名前は言語つきで解決する
        byte[] locl = Files.readAllBytes(Path.of("core/src/test/resources/fonts/shaping/lang-locl-test.ttf"));
        String body = "<span id='ja' lang='ja' style='font-family:\"LangLocl Test\";font-size:100px'>漢</span><br>"
                + "<span id='ko' lang='ko' style='font-family:\"LangLocl Test\";font-size:100px'>漢</span>";
        try (View v = BulixEngine.html("<html><body style='margin:0'>" + body + "</body></html>").size(W, H).font("LangLocl Test", locl)
                .extension(ctx -> ctx.resources().fonts(name -> name.equals("box") ? new BoxFont() : null)).build()) {
            v.frame(0, true);
            assertNotEquals(rect(v, "ja").getWidth(), rect(v, "ko").getWidth(), 0.5,
                    "言語ごとの locl の字形の送り幅（ja " + rect(v, "ja").getWidth() + " / ko " + rect(v, "ko").getWidth() + "）");
        }
    }

    @Test
    void anAtFontFaceOfTheSameNameWinsOverTheHostFont() throws IOException {
        byte[] ahem = Files.readAllBytes(Path.of("core/src/test/resources/wpt/smoke/tree/fonts/Ahem.ttf"));
        String url = "data:font/ttf;base64," + java.util.Base64.getEncoder().encodeToString(ahem);
        BoxFont font = new BoxFont();
        String body = "<style>@font-face { font-family: Box; src: url(" + url + "); }</style><span id='t' style='font: 20px Box'>abcd</span>";
        try (View v = view(body, font, null)) {
            v.frame(0, true);
            assertEquals(80.0, rect(v, "t").getWidth(), 0.01, "@font-face で読めた名前は輪郭の書体");
            assertTrue(font.runs.isEmpty(), "ホストの書体に描かせない");
        }
    }

    @Test
    void answersAreRememberedUntilTheHostInvalidatesFonts() {
        BoxFont font = new BoxFont();
        AtomicInteger asked = new AtomicInteger();
        try (View v = view("<span id='t' style='font: 10px Box'>abcd</span><span style='font: 10px Box'>x</span>", font, asked)) {
            v.frame(0, true);
            assertEquals(24.0, rect(v, "t").getWidth(), 0.01);
            int first = asked.get();
            assertTrue(first >= 1);
            v.frame(16, true);
            assertEquals(first, asked.get(), "同じ名前は聞き直さない");

            font.perChar = 8f; // ホストが書体の中身を替えた
            v.invalidate().fonts();
            v.frame(32, true);
            assertTrue(asked.get() > first, "invalidate().fonts() の後は聞き直す");
            assertEquals(32.0, rect(v, "t").getWidth(), 0.01, "覚えた送り幅も忘れて測り直す");
        }
    }

    @Test
    void aThrowingFontLeavesTheRestOfTheFrame() {
        BoxFont font = new BoxFont();
        font.fail = true;
        try (View v = view("<span style='font: 20px Box'>abcd</span><div style='width:20px;height:20px;background:#f00'></div>", font, null)) {
            v.frame(0, true);
            assertFalse(font.runs.isEmpty(), "聞いた");
            int y = H - 50; // div は 1 行目（高さ約 24 px）の下
            boolean red = false;
            for (int yy = 20; yy < H && !red; yy++) red = pixel(v, 10, yy) == 0xFFFF0000;
            assertTrue(red, "後の要素は描く (y≥" + y + ")");
        }
    }

    @Test
    void textFieldsKeepTheOutlineFont() {
        BoxFont font = new BoxFont();
        try (View v = view("<input value='abcd' style='font: 20px Box'>", font, null)) {
            v.frame(0, true);
            assertTrue(font.runs.stream().noneMatch(r -> r.text().contains("abcd")), "欄の文字は輪郭の書体（余白とキャレットの計算）: " + font.runs);
        }
    }
}
