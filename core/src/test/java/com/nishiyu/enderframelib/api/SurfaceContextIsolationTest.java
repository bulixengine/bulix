package com.nishiyu.enderframelib.api;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.nishiyu.enderframelib.core.EngineContext;
import com.nishiyu.enderframelib.core.HostServices;
import com.nishiyu.enderframelib.core.text.font.WebFonts;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * 計画書 M6a-0 の完了条件: 翻訳（{@code Builder#i18n}）・資源（{@code Builder#resources}）・書体（文書の {@code @font-face}。同じ名前に別の書体）
 * が異なる 2 つの面を、どちらの順で作っても・交互に更新しても・同時に別のスレッドで動かしても、各面の毎フレームの画素・翻訳の文字・文字の幅が
 * その面だけを作ったときと一致する。一方を閉じても他方は変わらず、作り直した面にも前の面の設定が混ざらない。プロセスの既定（global の文脈と
 * 共有の {@code @font-face} の登録簿）は変わらない。
 *
 * <p>以前は Builder の翻訳・資源が JVM 全体の文脈を書き換え（後の面が前の面を上書き）、{@code @font-face} はプロセスに 1 つの登録簿へ入った
 * （同じ名前を後の面が置き換え、閉じても残った）。</p>
 */
class SurfaceContextIsolationTest {
    private static final int W = 240, H = 120, STEPS = 6;
    private static final String AHEM = dataUrl("/wpt/smoke/tree/fonts/Ahem.ttf");
    private static final String CSSTEST = dataUrl("/wpt/smoke/tree/fonts/CSSTest/csstest-basic-regular.ttf");

    /** 面の設定。null の欄は差し込まない（素の面）。 */
    private record Config(String color, String translation, String font) {
        static final Config A = new Config("#d02020", "AAAAAAAA", AHEM);
        static final Config B = new Config("#2040d0", "b", CSSTEST);
        static final Config PLAIN = new Config(null, null, null);
    }

    /** 1 フレームの観測: 全画素・翻訳した要素の文字・{@code @font-face} の書体で組んだ文字の幅。 */
    private record Shot(int[] pixels, String text, float width) {}

    private static String dataUrl(String resource) {
        try (InputStream in = SurfaceContextIsolationTest.class.getResourceAsStream(resource)) {
            if (in == null) throw new IllegalStateException("試験の書体が無い: " + resource);
            return "data:font/ttf;base64," + Base64.getEncoder().encodeToString(in.readAllBytes());
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static String doc(Config c) {
        String face = c.font() == null ? "" : "@font-face{font-family:'Iso Face';src:url(" + c.font() + ")}";
        return "<html><head><link rel='stylesheet' href='iso-theme.css'><style>" + face
                + "body{margin:0;background:#fff}.box{width:40px;height:20px}"
                + "#w{font:20px 'Iso Face', monospace;color:#000;white-space:pre}</style></head><body>"
                + "<div class='box'></div><div id='t' data-i18n='iso.k' style='font:12px monospace;color:#000'>key</div>"
                + "<span id='w'>XXXX</span><div id='n' style='font:12px monospace'>0</div></body></html>";
    }

    /** 1 つの面（作るのも各フレームも、呼び手のスレッドでそのまま。文脈の切り替えは面がする）。 */
    private static final class Driven implements AutoCloseable {
        final WebViewSurface surface;
        final Config config;

        Driven(Config c) {
            this.config = c;
            EnderEngine.Builder b = EnderEngine.html(doc(c)).size(W, H).clearColor(0xFFFFFFFF);
            if (c.translation() != null) b.i18n(k -> k.equals("iso.k") ? c.translation() : k);
            if (c.color() != null) b.resources(n -> n.equals("iso-theme.css") ? ".box{background:" + c.color() + "}" : null);
            this.surface = b.build();
        }

        /** 交互の更新: 文字を替え、3 歩目で文書を読み直す（@font-face の登録・資源・翻訳をもう一度通す）。 */
        Shot step(int i) {
            if (i == 3) surface.load(doc(config));
            else if (i > 0) surface.dom().getElementById("n").updateTextContent("n" + i);
            surface.frame(1000 + i * 16L, true);
            var dom = surface.dom();
            return new Shot(surface.pixels().clone(), dom.getElementById("t").getTextContent(),
                    dom.getElementById("w").getBoundingClientRect().width());
        }

        @Override
        public void close() {
            surface.close();
        }
    }

    private static List<Shot> solo(Config c) {
        List<Shot> out = new ArrayList<>();
        try (Driven d = new Driven(c)) {
            for (int i = 0; i < STEPS; i++) out.add(d.step(i));
        }
        return out;
    }

    private static void assertShots(List<Shot> expected, List<Shot> actual, String what) {
        assertEquals(expected.size(), actual.size(), what);
        for (int i = 0; i < expected.size(); i++) {
            Shot e = expected.get(i), a = actual.get(i);
            assertEquals(e.text(), a.text(), what + " 翻訳 フレーム " + i);
            assertEquals(e.width(), a.width(), 0f, what + " @font-face の幅 フレーム " + i);
            assertArrayEquals(e.pixels(), a.pixels(), what + " 画素 フレーム " + i);
        }
    }

    /** 面を作って動かしても、プロセスの既定は変わらない。 */
    private static void assertProcessDefaultsUntouched(HostServices before) {
        assertSame(before, EngineContext.global().host(), "global の文脈を書き換えない");
        assertFalse(WebFonts.shared().has("iso face"), "面の @font-face は共有の登録簿に入らない");
    }

    @Test
    void theTwoConfigurationsActuallyDiffer() {
        List<Shot> a = solo(Config.A), b = solo(Config.B), plain = solo(Config.PLAIN);
        assertEquals("AAAAAAAA", a.get(0).text());
        assertEquals("b", b.get(0).text());
        assertEquals("key", plain.get(0).text(), "翻訳の無い面は文字のまま");
        assertEquals(80f, a.get(0).width(), 0.5f, "Ahem は 1 字 1em: 4 字 × 20px");
        assertNotEquals(a.get(0).width(), b.get(0).width(), "同じ名前の @font-face が面ごとに別の書体");
        assertNotEquals(a.get(0).width(), plain.get(0).width(), "@font-face の無い面は代わりの書体");
        int box = 10 * W + 10;
        assertEquals(0xFFD02020, a.get(0).pixels()[box], "面 A の資源の CSS");
        assertEquals(0xFF2040D0, b.get(0).pixels()[box], "面 B の資源の CSS");
        assertEquals(0xFFFFFFFF, plain.get(0).pixels()[box], "資源の無い面は塗らない");
    }

    @Test
    void bothOrdersOfCreationAndAlternatingUpdatesMatchEachSurfaceAlone() {
        HostServices before = EngineContext.global().host();
        List<Shot> soloA = solo(Config.A), soloB = solo(Config.B);
        for (boolean aFirst : new boolean[]{true, false}) {
            List<Shot> a = new ArrayList<>(), b = new ArrayList<>();
            Driven first = new Driven(aFirst ? Config.A : Config.B);
            Driven second = new Driven(aFirst ? Config.B : Config.A);
            try (Driven da = aFirst ? first : second; Driven db = aFirst ? second : first) {
                for (int i = 0; i < STEPS; i++) { // 1 フレームずつ交互に。順も毎回入れ替える
                    if (i % 2 == 0) {
                        a.add(da.step(i));
                        b.add(db.step(i));
                    } else {
                        b.add(db.step(i));
                        a.add(da.step(i));
                    }
                }
            }
            String order = aFirst ? "A → B" : "B → A";
            assertShots(soloA, a, "面 A（" + order + "）");
            assertShots(soloB, b, "面 B（" + order + "）");
        }
        assertProcessDefaultsUntouched(before);
    }

    @Test
    void closingOneSurfaceLeavesTheOtherAndRecreatedSurfacesGetNothingFromTheClosedOne() {
        HostServices before = EngineContext.global().host();
        List<Shot> soloA = solo(Config.A), soloB = solo(Config.B), soloPlain = solo(Config.PLAIN);
        List<Shot> b = new ArrayList<>();
        try (Driven db = new Driven(Config.B)) {
            Driven da = new Driven(Config.A);
            b.add(db.step(0));
            da.step(0);
            b.add(db.step(1));
            da.close(); // A の登録簿・資源・翻訳を捨てる
            for (int i = 2; i < STEPS; i++) b.add(db.step(i));
            assertShots(soloB, b, "面 B（A を閉じた後も）");

            // B が開いたまま、A を作り直す・何も差し込まない面を作る
            List<Shot> again = new ArrayList<>(), plain = new ArrayList<>();
            try (Driven da2 = new Driven(Config.A); Driven dp = new Driven(Config.PLAIN)) {
                for (int i = 0; i < STEPS; i++) {
                    again.add(da2.step(i));
                    plain.add(dp.step(i));
                }
            }
            assertShots(soloA, again, "作り直した面 A");
            assertShots(soloPlain, plain, "素の面（A・B の設定が混ざらない）");
        }
        assertProcessDefaultsUntouched(before);
    }

    @Test
    void twoThreadsDrivingTheirSurfacesAtTheSameTimeMatchEachAlone() throws Exception {
        HostServices before = EngineContext.global().host();
        List<Shot> soloA = solo(Config.A), soloB = solo(Config.B);
        List<List<Shot>> got = new ArrayList<>(List.of(List.of(), List.of()));
        AtomicReference<Throwable> error = new AtomicReference<>();
        Thread[] ts = new Thread[2];
        for (int t = 0; t < 2; t++) {
            int idx = t;
            Config mine = t == 0 ? Config.A : Config.B;
            ts[t] = new Thread(() -> {
                try {
                    List<Shot> out = new ArrayList<>();
                    for (int round = 0; round < 3; round++) { // 何度か作り直して同時の期間を長くする
                        out.clear();
                        try (Driven d = new Driven(mine)) {
                            for (int i = 0; i < STEPS; i++) out.add(d.step(i));
                        }
                    }
                    synchronized (got) {
                        got.set(idx, List.copyOf(out));
                    }
                } catch (Throwable e) {
                    error.compareAndSet(null, e);
                }
            }, "iso-surface-" + t);
            ts[t].start();
        }
        for (Thread t : ts) t.join();
        assertNull(error.get(), String.valueOf(error.get()));
        assertShots(soloA, got.get(0), "面 A（同時）");
        assertShots(soloB, got.get(1), "面 B（同時）");
        assertProcessDefaultsUntouched(before);
    }
}
