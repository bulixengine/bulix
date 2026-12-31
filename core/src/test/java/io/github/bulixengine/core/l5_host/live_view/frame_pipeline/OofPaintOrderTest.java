package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * 深い流れの外の箱の描く順（CSS 2.2 付録 E の 8: z-index が auto / 0 の位置指定の子孫は文書の順。BX-313C ②）: 流れの外の層は箱の親の層に置き、文書の順の
 * 位置で描く。以前は包含ブロック（または道の上の最も内側の重ねの文脈）の子に、道の最初の子（via）の部分木の後として置き、後の兄弟の
 * {@code position: relative} の上に描いた。当たり判定も同じ順。
 */
class OofPaintOrderTest {
    private static final int W = 200, H = 160, BLUE = 0xFF0000FF, GREEN = 0xFF00FF00;
    private static final String CSS = "<style>html,body{margin:0}html{background:#fff}</style>";
    private static final String ABS = "position:absolute;left:10px;top:10px;width:40px;height:40px;background:#00f";
    private static final String LATER = "<div id=later style='position:relative;height:120px;background:#0f0'></div>";

    /** 深い絶対配置の箱（文書の前）は、後の兄弟の相対配置の箱の下（重ねの文脈が無くても）。 */
    @Test
    void aDeepAbsoluteBoxIsPaintedBelowALaterRelativeSibling() {
        for (String wrap : new String[]{"", "opacity:.99", "isolation:isolate"}) {
            String html = CSS + "<div style='" + wrap + "'><div><div><div id=abs style='" + ABS + "'></div></div>" + LATER + "</div></div>";
            int[] px = render(html);
            assertNear(GREEN, px[30 * W + 30], wrap + ": 後の相対配置の緑が上");
            assertEquals("later", hitId(html, 30, 30), wrap + ": 当たり判定も後の兄弟");
        }
    }

    /** 文書の後の深い絶対配置の箱は、前の兄弟の相対配置の箱の上。 */
    @Test
    void aDeepAbsoluteBoxAfterARelativeSiblingIsPaintedAboveIt() {
        String html = CSS + "<div><div id=before style='position:relative;height:120px;background:#0f0'></div><div><div id=abs style='" + ABS
                + "'></div></div></div>";
        assertEquals(BLUE, render(html)[30 * W + 30], "緑に重なる所は青が上");
        assertEquals("abs", hitId(html, 30, 30), "当たり判定も青");
    }

    /** 絶対配置の箱の中の固定配置の箱（道の途中に流れの外の箱）も、外側の箱が置かれた層を通って届き、後の兄弟の相対配置の箱の下。 */
    @Test
    void aFixedBoxInsideAnAbsoluteBoxIsPaintedBelowALaterRelativeSibling() {
        String html = CSS + "<div><div><div style='position:absolute;left:0;top:0;width:10px;height:10px'><div><div id=abs style='"
                + ABS.replace("absolute", "fixed") + "'></div></div></div></div>" + LATER + "</div>";
        assertEquals(GREEN, render(html)[30 * W + 30], "後の相対配置の緑が上");
        String last = CSS + "<div>" + LATER + "<div><div style='position:absolute;left:0;top:0;width:60px;height:60px;background:#f00'><div>"
                + "<div id=abs style='" + ABS.replace("absolute", "fixed") + "'></div></div></div></div></div>";
        assertEquals(BLUE, render(last)[30 * W + 30], "前の相対配置の緑と、外側の絶対配置の赤の上");
    }

    /** フレックスの項目の中の絶対配置の箱は、項目の {@code order} の順に描く（WPT order-abs-children-painting-order。包含ブロックがフレックスの容器）。 */
    @Test
    void absoluteBoxesInFlexItemsFollowTheOrderProperty() {
        String html = CSS + "<div style='display:flex;position:relative;width:100px;height:100px'>"
                + "<div style='order:2'><div style='position:absolute;inset:0;background:#0f0'></div></div>"
                + "<div style='order:1'><div style='position:absolute;inset:0;background:#00f'></div></div></div>";
        assertEquals(GREEN, render(html)[50 * W + 50], "order の後の項目（緑）が上");
    }

    /** インラインの箱の中の深い絶対配置の箱も、後の兄弟の相対配置の箱の下。 */
    @Test
    void aDeepAbsoluteBoxInsideASpanIsPaintedBelowALaterRelativeSibling() {
        String html = CSS + "<div><span><b><span id=abs style='" + ABS + "'></span></b></span>" + LATER + "</div>";
        assertEquals(GREEN, render(html)[30 * W + 30], "後の相対配置の緑が上");
    }

    /**
     * WPT css/css-position/position-fixed-scroll-nested-fixed: 重ねの文脈のスクロールコンテナの中の固定配置の子（包含ブロックが外）は、そのスクロールバーの
     * 上（Chrome と同じく、スクロールバーは含む子孫の後・外へ逃げる子の前）。含む位置指定の子はスクロールバーの下のまま。
     */
    @Test
    void anEscapingFixedChildOfAScrollerIsPaintedAboveItsScrollbar() {
        String outer = "<div style='position:fixed;left:0;top:0;width:100px;height:100px;overflow:auto;background:#f00'>";
        int[] px = render(CSS + outer + "<div style='position:fixed;left:0;top:0;width:200px;height:100px;background:#0f0'></div>"
                + "<div style='height:500px'></div></div>");
        for (int x = 0; x < 200; x++) assertEquals(GREEN, px[50 * W + x], "x=" + x + ": 逃げる子がスクロールバーの上");
        int[] contained = render(CSS + outer + "<div style='position:relative;height:500px;background:#0f0'></div></div>");
        int bars = 0;
        for (int x = 0; x < 100; x++) if (contained[50 * W + x] != GREEN) bars++;
        assertNotEquals(0, bars, "含む子の上にはスクロールバー");
    }

    /**
     * WPT css/compositing/mix-blend-mode/mix-blend-mode-root-element-group: 本文の直下の青い絶対配置の箱（文書の前）と、混ぜる緑の箱（文書の後。
     * soft-light）。試験と参照（同じ 2 つの箱を {@code isolation: isolate} の箱に入れたもの）を別々に、期待する色で調べる: 青だけの所は
     * 半透明の青、緑だけの所は半透明の緑（根の群の背景は透明なので混ぜる相手が無い。画素は乗算済み）、重なる所は青の上で混ぜた色（青が後なら
     * 青が上に出る）。
     */
    @Test
    void theRootElementGroupTestAndItsReferenceAreEachRight() {
        String style = "<style>div{width:200px;height:200px}.green{background:rgba(0,160,0,0.5);mix-blend-mode:soft-light}"
                + ".blue{position:absolute;top:75px;left:75px;background:rgba(0,0,160,0.5)}.wrapper{isolation:isolate}</style>";
        String test = "<!DOCTYPE html>" + style + "<div class=blue></div><div class=green></div>";
        String ref = "<!DOCTYPE html>" + style + "<div class=wrapper><div class=blue></div><div class=green></div></div>";
        String blueOnTop = "<!DOCTYPE html>" + style + "<div class=green></div><div class=blue></div>";
        int w = 320, h = 320;
        int[] t = render(test, w, h), r = render(ref, w, h), wrong = render(blueOnTop, w, h);
        for (int[] px : new int[][]{t, r}) {
            String what = px == t ? "試験" : "参照";
            assertNear(0x80000050, px[250 * w + 250], what + ": 青だけ（半透明の青）");
            assertNear(0x80005000, px[20 * w + 20], what + ": 緑だけ（半透明の緑）");
        }
        assertNear(r[150 * w + 150], t[150 * w + 150], "重なる所: 試験 = 参照");
        assertNotEquals(wrong[150 * w + 150], t[150 * w + 150], "重なる所は、青を後に描いた色と違う");
    }

    private static void assertNear(int expected, int actual, String what) {
        for (int sh = 0; sh < 32; sh += 8) {
            int e = (expected >>> sh) & 0xFF, a = (actual >>> sh) & 0xFF;
            if (Math.abs(e - a) > 3) assertEquals(Integer.toHexString(expected), Integer.toHexString(actual), what);
        }
    }

    private static int[] render(String html) {
        return render(html, W, H);
    }

    private static int[] render(String html, int w, int h) {
        StandaloneHost view = new StandaloneHost(html, w, h, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(w, h, 1f)) {
            view.frame(1000, cpu, true);
            assertEquals(0, view.ui().v3().emitter().routeMisses(), "置く層に届かなかった流れの外の層");
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), w * h);
        } finally {
            view.close();
        }
    }

    private static String hitId(String html, int x, int y) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            var hit = view.ui().hitTest(x, y);
            return hit == null ? null : hit.baseId();
        } finally {
            view.close();
        }
    }
}
