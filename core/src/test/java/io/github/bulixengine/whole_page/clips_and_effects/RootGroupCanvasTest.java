package io.github.bulixengine.whole_page.clips_and_effects;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-322 ②: ルートのグループの背景は透明（合成 1 §3.1）。UA の塗りの色（{@link SoftwareRenderBackend#clearColor}）は根のグループを描いた後に
 * 下へ敷くので、{@code mix-blend-mode} は塗りの色と混ざらない（WPT mix-blend-mode-root-element-group）。根へ直に重ねる {@code backdrop-filter}
 * の背景には塗りの色が入る（WPT backdrop-filter-basic: 白い地の反転は黒）。差分の描き直しと保つ層の合成でも同じ絵になる。
 */
class RootGroupCanvasTest {
    private static final int W = 320, H = 300, WHITE = 0xFFFFFFFF;
    /**
     * WPT mix-blend-mode-root-element-group の重なりと描く順（青の上に緑を soft-light で混ぜる）。{@code wrap} なら参照（isolation: isolate の箱で
     * 包む）。青は WPT の絶対配置でなく相対配置にする: 包含ブロック（初期包含ブロック）の流れの子 {@code html} の中の位置指定の子孫と、絶対配置の箱の
     * 間の順は、包含ブロックの流れの子の粒度でしか決まらない（BX-313 ① の残す穴。計画書 §3.5）。
     */
    private static String blendPage(boolean wrap, String extra) {
        return "<style>div{width:200px;height:200px}.green{background:rgba(0,160,0,0.5);mix-blend-mode:soft-light;margin-top:-200px}"
                + ".blue{position:relative;top:75px;left:75px;background:rgba(0,0,160,0.5)}.wrapper{isolation:isolate}</style>"
                + (wrap ? "<div class=wrapper>" : "") + "<div class=blue></div><div class=green></div>" + (wrap ? "</div>" : "") + extra;
    }

    @Test
    void blendModesDoNotMixWithTheCanvasColor() {
        int[] test = render(blendPage(false, ""));
        int[] ref = render(blendPage(true, ""));
        assertSame(ref, test, "根のグループの中の soft-light は透明な背景と混ざる（isolation: isolate で包んだ参照と同じ）");
    }

    @Test
    void backdropFilterOnTheRootReadsTheCanvasColor() {
        int[] px = render("<div style='position:absolute;left:50px;top:50px;width:100px;height:100px;backdrop-filter:invert(1)'></div>");
        assertEquals(0xFF000000, px[100 * W + 100], "白い地の反転は黒（背景のフィルターの背景には塗りの色が入る）");
        assertEquals(WHITE, px[20 * W + 20], "箱の外は塗りの色");
    }

    @Test
    void translucentContentSitsOnTheCanvasColor() {
        int[] px = render("<div style='width:100px;height:100px;background:rgba(0,0,255,0.5)'></div>");
        int c = px[50 * W + 50];
        assertEquals(0xFF, c >>> 24, "不透明");
        assertEquals(0xFF, c & 0xFF, "青");
        assertTrue(Math.abs(((c >>> 16) & 0xFF) - 127) <= 1 && Math.abs(((c >>> 8) & 0xFF) - 127) <= 1, "半透明の青は白い地の上: " + Integer.toHexString(c));
    }

    /** 差分の描き直し（汚れたタイルだけを透明に消して描き、塗りの色を下へ敷く）の絵は、同じ文書を初めから描いた絵と同じ。 */
    @Test
    void partialRepaintMatchesAFreshFrame() {
        String extra = "<p id=t style='position:absolute;left:230px;top:10px;margin:0;width:80px;height:30px;background:rgba(255,0,0,0.4)'></p>";
        StandaloneHost view = new StandaloneHost(page(blendPage(false, extra)), W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f).clearColor(WHITE)) {
            view.frame(1000, cpu, true);
            long partial = cpu.partialFrames();
            ((HtmlElement) view.root().getNodeById("t")).setAttribute("style",
                    "position:absolute;left:230px;top:120px;margin:0;width:80px;height:30px;background:rgba(255,0,0,0.4)");
            view.frame(1016, cpu, true);
            assertTrue(cpu.partialFrames() > partial, "2 枚目は差分の描き直し");
            int[] fresh = render(blendPage(false, extra.replace("top:10px", "top:120px")));
            assertSame(fresh, cpu.pixmap().pixels().clone(), "差分の描き直しは初めから描いた絵と同じ");
        } finally {
            view.close();
        }
    }

    /** 保つ層のあるフレーム（混ぜる箱を動かして保つ層にし、段と層の合成で重ねる）でも、混ぜる背景は透明・画面は塗りの色の上。 */
    @Test
    void retainedLayersKeepTheRootGroupTransparent() {
        String kept = "<style>@keyframes mv{to{transform:translateX(40px)}}.green{animation:mv 1s linear infinite}</style>";
        assertSame(render(blendPage(true, kept), 4), render(blendPage(false, kept), 4), "保つ層があっても参照と同じ");
    }

    private static void assertSame(int[] expected, int[] actual, String message) {
        int over = 0, max = 0, at = -1;
        for (int i = 0; i < W * H; i++) {
            int m = 0;
            for (int s = 0; s <= 24; s += 8) m = Math.max(m, Math.abs(((expected[i] >>> s) & 0xFF) - ((actual[i] >>> s) & 0xFF)));
            if (m > 1) over++;
            if (m > max) { max = m; at = i; }
        }
        assertEquals(0, over, message + "（最大の差 " + max + " at " + (at % W) + "," + (at / W) + "）");
    }

    private static String page(String body) {
        return "<html><body style='margin:0'>" + body + "</body></html>";
    }

    private static int[] render(String body) {
        return render(body, 1);
    }

    /** {@code frames} 枚描いた最後の絵（2 枚目からは動く箱を、費用に依らず保つ層にする）。 */
    private static int[] render(String body, int frames) {
        StandaloneHost view = new StandaloneHost(page(body), W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f).clearColor(WHITE)) {
            if (frames > 1) cpu.promoteByCost(false);
            for (int i = 0; i < frames; i++) view.frame(1000 + 16L * i, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }
}
