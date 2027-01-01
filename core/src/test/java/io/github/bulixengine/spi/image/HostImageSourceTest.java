package io.github.bulixengine.spi.image;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * ホストの画像の出所（{@code View.Builder#images}・拡張のスキーム）の契約（BX-366A）: 答えはビューごと（同じ名前を 2 つのビューが別々の
 * 画像に解く）、非同期の取得は {@code null} を返して届いたら {@code invalidate().images()} で知らせる、ファイルの中身（{@link EncodedImage}）は
 * エンジンが復号する（ラスタの画像と SVG）、再読込・終了の後の遅い知らせは今の文書を変えない。以前は MOD が global の文脈へ画像の固有サイズの
 * 解決と SVG の取得元を入れ、全てのビューが同じ名前を同じ資源に解き、届いたら全てのビューを組み直していた。
 */
class HostImageSourceTest {

    private static final int W = 120;
    private static final int H = 60;
    private static final int RED = 0xFFFF0000;
    private static final int BLUE = 0xFF0000FF;
    private static final int GREEN = 0xFF00FF00;
    private static final int WHITE = 0xFFFFFFFF;

    private static SurfaceImage solid(int w, int h, int argb) {
        int[] px = new int[w * h];
        Arrays.fill(px, argb);
        return SurfaceImage.of(w, h, px);
    }

    private static byte[] png(int w, int h, int argb) throws Exception {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        javax.imageio.ImageIO.write(img, "png", out);
        return out.toByteArray();
    }

    private static byte[] svg(int w, int h, String fill) {
        return ("<svg xmlns='http://www.w3.org/2000/svg' width='" + w + "' height='" + h + "'><rect width='" + w + "' height='" + h
                + "' fill='" + fill + "'/></svg>").getBytes(StandardCharsets.UTF_8);
    }

    private static String page(String body) {
        return "<html><body style='margin:0;background:#fff'>" + body + "</body></html>";
    }

    private static DOMRect rect(View v, String id) {
        AtomicReference<DOMRect> r = new AtomicReference<>();
        v.post(w -> r.set(w.getDocument().getElementById(id).getBoundingClientRect())).join();
        return r.get();
    }

    private static int pixel(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    /** 要素の矩形の左上から {@code (dx, dy)} の画素。 */
    private static int pixelIn(View v, String id, int dx, int dy) {
        DOMRect r = rect(v, id);
        return pixel(v, (int) Math.floor(r.getX()) + dx, (int) Math.floor(r.getY()) + dy);
    }

    @Test
    void twoViewsResolveTheSameNameToTheirOwnImages() {
        SurfaceImage red = solid(10, 10, RED), blue = solid(20, 5, BLUE);
        String html = page("<img id='i' src='pic'>");
        try (View a = BulixEngine.html(html).size(W, H).clearColor(WHITE).images(src -> src.equals("pic") ? red : null).build();
             View b = BulixEngine.html(html).size(W, H).clearColor(WHITE).images(src -> src.equals("pic") ? blue : null).build()) {
            a.frame(0, true);
            b.frame(0, true);
            assertEquals(10.0, rect(a, "i").getWidth(), 0.01);
            assertEquals(10.0, rect(a, "i").getHeight(), 0.01);
            assertEquals(20.0, rect(b, "i").getWidth(), 0.01);
            assertEquals(5.0, rect(b, "i").getHeight(), 0.01);
            assertEquals(RED, pixelIn(a, "i", 5, 5));
            assertEquals(BLUE, pixelIn(b, "i", 15, 2));
        }
    }

    @Test
    void anAnswerThatArrivesLaterIsLaidOutAndDrawnAfterImagesInvalidation() {
        AtomicReference<HostImage> answer = new AtomicReference<>();
        List<String> asked = new CopyOnWriteArrayList<>();
        try (View v = BulixEngine.html(page("<img id='i' src='https://cdn.test/a.png'><div id='after' style='display:inline-block;width:4px;height:4px'></div>"
                        + "<br><img id='none' src='https://cdn.test/none.png'>"))
                .size(W, H).clearColor(WHITE).images(src -> {
                    asked.add(src);
                    return src.equals("https://cdn.test/a.png") ? answer.get() : null;
                }).build()) {
            v.frame(0, true);
            assertTrue(asked.contains("https://cdn.test/a.png"), "HTTP の名前もホストの出所に聞く（webImages を使わない）");
            double pendingWidth = rect(v, "none").getWidth();
            assertEquals(pendingWidth, rect(v, "i").getWidth(), 0.01, "取り寄せの途中は答えの無い画像と同じ（固有の大きさが無い）");

            answer.set(solid(30, 20, GREEN)); // 取得が届いた
            v.invalidate().images();
            v.frame(16, true);
            assertEquals(30.0, rect(v, "i").getWidth(), 0.01, "届いた画像の固有の大きさで組み直す");
            assertEquals(20.0, rect(v, "i").getHeight(), 0.01);
            assertEquals(30.0, rect(v, "after").getX(), 0.01, "後ろの兄弟も動く");
            assertEquals(GREEN, pixelIn(v, "i", 10, 10));
            assertEquals(pendingWidth, rect(v, "none").getWidth(), 0.01, "答えの無い画像はそのまま");
        }
    }

    @Test
    void encodedRasterImagesAndSvgsAreDecodedByTheEngine() throws Exception {
        byte[] png = png(4, 3, GREEN);
        byte[] svg = svg(30, 15, "red");
        byte[] broken = {1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12};
        String html = page("<img id='p' src='res:p.png'><img id='s' src='res:s.svg'><img id='x' src='res:x.png'><img id='none' src='res:none.png'>"
                + "<img id='big' src='res:s.svg' style='display:block;width:60px;height:30px'>");
        try (View v = BulixEngine.html(html).size(W, H).clearColor(WHITE).images(src -> switch (src) {
            case "res:p.png" -> new EncodedImage(png);
            case "res:s.svg" -> new EncodedImage(svg);
            case "res:x.png" -> new EncodedImage(broken);
            default -> null;
        }).build()) {
            v.frame(0, true);
            DOMRect p = rect(v, "p"), s = rect(v, "s");
            assertEquals(4.0, p.getWidth(), 0.01, "PNG はヘッダの寸法");
            assertEquals(3.0, p.getHeight(), 0.01);
            assertEquals(30.0, s.getWidth(), 0.01, "SVG は文書の寸法");
            assertEquals(15.0, s.getHeight(), 0.01);
            assertEquals(rect(v, "none").getWidth(), rect(v, "x").getWidth(), 0.01, "復号できない中身は答えの無い画像と同じ");
            assertEquals(rect(v, "none").getHeight(), rect(v, "x").getHeight(), 0.01);
            assertEquals(GREEN, pixelIn(v, "p", 1, 1));
            assertEquals(RED, pixelIn(v, "s", 15, 7));
            assertEquals(60.0, rect(v, "big").getWidth(), 0.01);
            assertEquals(RED, pixelIn(v, "big", 58, 28), "SVG は描く大きさでラスタライズする（端まで塗る）");
        }
    }

    @Test
    void anExtensionSchemeMayAnswerWithFileContents() {
        byte[] svg = svg(12, 8, "blue");
        try (View v = BulixEngine.html(page("<img id='i' src='icon:star.svg'>")).size(W, H).clearColor(WHITE)
                .extension(ctx -> ctx.resources().register("icon", src -> src.equals("icon:star.svg") ? new EncodedImage(svg) : null))
                .build()) {
            v.frame(0, true);
            assertEquals(12.0, rect(v, "i").getWidth(), 0.01);
            assertEquals(BLUE, pixelIn(v, "i", 6, 4));
        }
    }

    @Test
    void lateAnswersAfterAReloadOrCloseDoNotChangeTheCurrentDocument() {
        AtomicReference<HostImage> answer = new AtomicReference<>();
        List<String> asked = new CopyOnWriteArrayList<>();
        View v = BulixEngine.html(page("<img id='i' src='slow'>")).size(W, H).clearColor(WHITE).images(src -> {
            asked.add(src);
            return answer.get();
        }).build();
        try {
            v.frame(0, true);
            v.load(page("<p id='q' style='margin:0;width:40px;height:10px;background:#00f'></p>")); // 別の文書へ
            v.frame(16, true);
            int[] before = v.pixels().clone();

            asked.clear();
            answer.set(solid(50, 50, RED)); // 前の文書の画像が遅れて届いた
            v.invalidate().images();
            v.frame(32, true);
            assertArrayEquals(before, v.pixels(), "今の文書に画像の要素は無いので、遅い知らせで何も変わらない");
            assertFalse(asked.contains("slow"), "前の文書の画像は引き直さない");
        } finally {
            v.close();
        }
        asked.clear();
        v.invalidate().images(); // 閉じた後の知らせは何もしない
        assertTrue(asked.isEmpty());
    }

    @Test
    void encodedImagesMustHoldBytes() {
        assertThrows(IllegalArgumentException.class, () -> new EncodedImage(new byte[0]));
        assertThrows(IllegalArgumentException.class, () -> new EncodedImage(null));
    }
}
