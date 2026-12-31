package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * 描画・当たり判定・ホイールが同じ順序・切り抜き・スクロールバーの位置を使う（BX-313D。計画書 §3.5）。期待値は旧経路でなく、仕様から決めた要素と
 * 描いた画素の色（独立した期待値）: 切り抜きの境界と角丸、包含ブロックが外にある流れの外の箱、手前の {@code pointer-events: none}、透明でも
 * 操作できる要素、モーダル、ホイールの的の順、スクロールバーと外へ逃げる子の前後、色の違う箱を重ねた文書の全点での画素と当たりの一致。
 */
class SharedHitOrderTest {
    private static final int W = 240, H = 200;
    private static final String CSS = "<style>html,body{margin:0}</style>";

    /** 1 枚描いたビューの画素・当たり・ホイールの的。 */
    private static final class Probe implements AutoCloseable {
        final StandaloneHost view;
        final SoftwareRenderBackend cpu;
        int[] px;

        Probe(String html) {
            view = new StandaloneHost(CSS + html, W, H, FontResolver.FALLBACK);
            cpu = new SoftwareRenderBackend(W, H, 1f);
            draw(1000);
        }

        void draw(long ms) {
            view.frame(ms, cpu, true);
            assertEquals(0, view.ui().v3().emitter().routeMisses(), "置く層に届かなかった流れの外の層");
            px = java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        }

        int pixel(int x, int y) { return px[y * W + x]; }

        SceneHit hit(double x, double y) { return view.ui().hitTest(x, y); }

        String hitId(double x, double y) {
            SceneHit h = hit(x, y);
            return h == null ? null : h.baseId();
        }

        List<String> wheelIds(double x, double y) {
            List<String> ids = new ArrayList<>();
            for (SceneHit h : view.ui().scrollContainersAt(x, y)) ids.add(h.baseId());
            return ids;
        }

        /** 点 {@code (x, y)} で 30px 下へのホイール（ホイールの的の列挙から最初に動いた箱）。動かしたか。 */
        boolean wheel(double x, double y) {
            boolean moved = view.input().scrolling().wheel(x, y, 0, -30);
            view.ui().flushInvalidation();
            return moved;
        }

        HtmlElement el(String id) { return (HtmlElement) view.ui().rootNode().getElementById(id); }

        @Override
        public void close() {
            cpu.close();
            view.close();
        }
    }

    /** {@code overflow: hidden} の境界と角丸（内側の角の外）で、描いた所と当たる所が同じ。 */
    @Test
    void clipEdgesAndRoundedCornersCutHitsWhereTheyCutPaint() {
        String html = "<div id=clip style='position:absolute;left:20px;top:20px;width:100px;height:100px;overflow:hidden;border-radius:40px'>"
                + "<div id=kid style='width:300px;height:300px;background:#00f'></div></div>";
        try (Probe p = new Probe(html)) {
            assertEquals(0xFF0000FF, p.pixel(70, 70));
            assertEquals("kid", p.hitId(70.5, 70.5), "切り抜きの中");
            assertEquals("kid", p.hitId(119.5, 70.5), "右の縁の内側");
            assertNotEquals(0xFF0000FF, p.pixel(121, 70));
            assertNull(p.hitId(121.5, 70.5), "右の縁の外は切られた子に当たらない");
            assertNotEquals(0xFF0000FF, p.pixel(23, 23));
            assertNull(p.hitId(23.5, 23.5), "角丸の外は切られた子に当たらない");
            assertEquals(0xFF0000FF, p.pixel(40, 40));
            assertEquals("kid", p.hitId(40.5, 40.5), "角丸の内側");
        }
    }

    /**
     * 包含ブロックが切り抜きの箱の外にある絶対配置の箱は、その切り抜きを受けない（CSS 2.2 §11.1.1）。間の箱が重ねの文脈・スクロールコンテナでも同じ。
     * 切り抜きの箱が包含ブロックなら切られる。固定配置は変形した箱が包含ブロック。
     */
    @Test
    void anOutOfFlowBoxIsClippedOnlyByItsContainingBlockChain() {
        for (String wrap : new String[]{"overflow:hidden", "opacity:.99;overflow:hidden", "isolation:isolate;overflow:hidden", "overflow:auto",
                "transform:translateZ(0);overflow:hidden", "position:relative;overflow:hidden"}) {
            boolean contains = wrap.contains("transform") || wrap.contains("relative"); // 切り抜きの箱が包含ブロック
            String html = "<div style='position:relative'><div id=clip style='" + wrap + ";width:50px;height:50px'>"
                    + "<div id=abs style='position:absolute;left:60px;top:0;width:40px;height:40px;background:#00f'></div>"
                    + "<div id=flow style='width:200px;height:120px;background:#0f0'></div></div></div>";
            try (Probe p = new Probe(html)) {
                assertEquals(!contains, "abs".equals(p.hitId(80.5, 20.5)), wrap + ": 外へ出た絶対配置の箱（包含ブロックが切るなら当たらない）");
                assertEquals(!contains, isBlue(p.pixel(80, 20)), wrap + ": 描いた所と同じ");
                assertEquals("flow", p.hitId(20.5, 20.5), wrap + ": 切り抜きの中の流れの子");
                assertNull(p.hitId(150.5, 100.5), wrap + ": 切り抜きの外の流れの子は当たらない");
            }
        }
        String fixed = "<div id=clip style='transform:translateX(0);overflow:hidden;width:50px;height:50px'>"
                + "<div id=fx style='position:fixed;left:0;top:0;width:150px;height:40px;background:#00f'></div></div>";
        try (Probe p = new Probe(fixed)) {
            assertEquals("fx", p.hitId(20.5, 20.5));
            assertNotEquals("fx", p.hitId(100.5, 20.5), "変形した包含ブロックの切り抜きの外");
            assertFalse(isBlue(p.pixel(100, 20)));
        }
    }

    /** 手前の {@code pointer-events: none} の箱は描かれるが、当たりは後ろの箱へ通す。その中の {@code auto} の子には当たる。 */
    @Test
    void aPointerEventsNoneBoxInFrontPassesHitsToTheBoxBehind() {
        String html = "<button id=b style='position:absolute;left:10px;top:10px;width:80px;height:40px'>B</button>"
                + "<div id=over style='position:absolute;left:0;top:0;width:200px;height:120px;background:#00f;pointer-events:none'>"
                + "<div id=hole style='position:absolute;left:120px;top:60px;width:40px;height:40px;background:#0f0;pointer-events:auto'></div></div>";
        try (Probe p = new Probe(html)) {
            assertEquals(0xFF0000FF, p.pixel(50, 30), "手前の箱が描かれる");
            assertEquals("b", p.hitId(50.5, 30.5), "当たりは後ろのボタン");
            assertNull(p.hitId(150.5, 30.5), "後ろに何も無ければ当たらない");
            assertEquals("hole", p.hitId(140.5, 80.5), "auto の子には当たる");
        }
    }

    /** 透明な箱も当たる（Chrome の {@code elementFromPoint} と同じく、描いた色でなく箱で当たる）: ボタン・title を持つ箱・ふつうの箱。 */
    @Test
    void transparentBoxesTakeHits() {
        String under = "<div id=under style='position:absolute;left:0;top:0;width:200px;height:120px;background:#0f0'></div>";
        String box = "position:absolute;left:10px;top:10px;width:60px;height:30px;background:transparent;border:0;";
        try (Probe p = new Probe(under + "<button id=btn style='" + box + "'></button>")) {
            assertEquals(0xFF00FF00, p.pixel(30, 20), "透明なので後ろの緑が見える");
            assertEquals("btn", p.hitId(30.5, 20.5));
        }
        try (Probe p = new Probe(under + "<div id=tip title=t style='" + box + "'></div>")) {
            assertEquals("tip", p.hitId(30.5, 20.5));
        }
        try (Probe p = new Probe(under + "<div id=plain style='" + box + "'></div>")) {
            assertEquals("plain", p.hitId(30.5, 20.5), "ふつうの透明な箱");
            assertEquals("under", p.hitId(100.5, 60.5), "箱の外は後ろの箱");
        }
    }

    /** モーダルの間、背面のスクロールコンテナはホイールの的にならず、ダイアログの中のスクロールコンテナは動く。閉じれば背面が動く。 */
    @Test
    void aModalDialogKeepsTheWheelAwayFromInertScrollers() {
        String html = "<div id=page style='position:absolute;left:0;top:0;width:220px;height:180px;overflow:auto;background:#eee'>"
                + "<div style='height:900px'></div></div>"
                + "<dialog id=dlg style='margin:0;left:20px;top:20px;width:100px;height:100px;padding:0;border:0'>"
                + "<div id=inner style='width:100px;height:100px;overflow:auto;background:#00f'><div style='height:600px'></div></div></dialog>";
        try (Probe p = new Probe(html)) {
            HtmlElement page = p.el("page"), inner = p.el("inner");
            p.el("dlg").showModal();
            p.draw(1016);
            assertFalse(p.wheel(180, 150), "背面は動かない");
            assertEquals(0f, p.view.ui().scrollState().getScrollY(page), 0.01f);
            assertTrue(p.wheel(60, 60), "ダイアログの中は動く");
            assertTrue(p.view.ui().scrollState().getScrollY(inner) > 0f);
            assertEquals(0f, p.view.ui().scrollState().getScrollY(page), 0.01f);
            assertNull(p.hitId(180.5, 150.5), "背面に当たらない");
            List<String> ids = p.wheelIds(60.5, 60.5);
            assertEquals("inner", ids.get(0), "的は手前から（Top Layer の中が先）: " + ids);
            assertTrue(ids.indexOf("dlg") < ids.indexOf("page"), "Top Layer の後に背面: " + ids);
            p.el("dlg").close();
            p.draw(1032);
            assertTrue(p.wheel(180, 150), "閉じれば背面が動く");
            assertTrue(p.view.ui().scrollState().getScrollY(page) > 0f);
        }
    }

    /**
     * ホイールの的は描く順の手前から: 文書の前の相対配置のスクロールコンテナは、文書の後のブロックのスクロールコンテナの上に描くので先
     * （以前の列挙は描く段を無視した子の逆順で、後ろのブロックが先だった）。
     */
    @Test
    void theWheelGoesToTheScrollerPaintedInFront() {
        String html = "<div id=front style='position:relative;width:120px;height:100px;overflow:auto;background:#00f'><div id=frontKid style='height:400px'></div></div>"
                + "<div id=back style='margin-top:-100px;width:120px;height:100px;overflow:auto;background:#0f0'><div id=backKid style='height:400px'></div></div>";
        try (Probe p = new Probe(html)) {
            assertEquals(0xFF0000FF, p.pixel(50, 50), "相対配置の青が上");
            assertEquals("frontKid", p.hitId(50.5, 50.5));
            List<String> ids = p.wheelIds(50.5, 50.5);
            assertTrue(ids.indexOf("front") >= 0 && ids.indexOf("front") < ids.indexOf("back"), "手前の箱が先: " + ids);
            assertTrue(p.wheel(50, 50));
            assertTrue(p.view.ui().scrollState().getScrollY(p.el("front")) > 0f, "手前の箱が動く");
            assertEquals(0f, p.view.ui().scrollState().getScrollY(p.el("back")), 0.01f);
        }
    }

    /**
     * 重ねの文脈のスクロールコンテナのスクロールバーは、含む子孫の後・外へ逃げる最初の子の前に描き、当たり判定も同じ所で調べる: 逃げる子（固定配置、
     * 包含ブロックはビューポート）とその後の子はスクロールバーの上、前の子は下。逃げる子が無ければスクロールバーは全ての子の上。
     */
    @Test
    void scrollbarsSitBelowTheFirstEscapingChildForPaintAndHits() {
        String outer = "<div id=sc style='position:fixed;left:0;top:0;width:100px;height:100px;overflow:auto;background:#fff'>";
        String html = outer + "<div id=a style='position:absolute;left:0;top:0;width:100px;height:30px;background:#f00'></div>"
                + "<div id=esc style='position:fixed;left:0;top:30px;width:200px;height:30px;background:#0f0'></div>"
                + "<div id=b style='position:absolute;left:0;top:60px;width:100px;height:30px;background:#00f'></div>"
                + "<div style='height:500px'></div></div>";
        try (Probe p = new Probe(html)) {
            int x = 96;
            assertNotEquals(0xFFFF0000, p.pixel(x, 15), "前の子の上にスクロールバー");
            assertTrue(p.hit(x + 0.5, 15.5).isScrollbar(), "前の子の所はスクロールバーに当たる");
            assertEquals(0xFF00FF00, p.pixel(x, 45), "逃げる子はスクロールバーの上");
            assertEquals("esc", p.hitId(x + 0.5, 45.5));
            assertEquals(0xFF0000FF, p.pixel(x, 75), "逃げる子の後の子もスクロールバーの上");
            assertEquals("b", p.hitId(x + 0.5, 75.5));
        }
        String contained = outer + "<div id=a style='position:absolute;left:0;top:0;width:100px;height:90px;background:#f00'></div>"
                + "<div style='height:500px'></div></div>";
        try (Probe p = new Probe(contained)) {
            assertNotEquals(0xFFFF0000, p.pixel(96, 45));
            SceneHit h = p.hit(96.5, 45.5);
            assertNotNull(h);
            assertTrue(h.isScrollbar(), "逃げる子が無ければスクロールバーが上: " + h.baseId());
        }
    }

    /**
     * 色の違う不透明な箱（全ての箱が背景を持つ）を重ねた文書で、全点の画素の色と当たった箱の色が一致する（描画と当たり判定が同じ順・切り抜き・位置を使う）。切り抜き・
     * 負と正の z-index・入れ子の重ねの文脈・外へ出る絶対配置・float・インラインの位置指定・フレックスの order・変形を混ぜる。
     */
    @Test
    void everyPaintedPixelBelongsToTheBoxThatTheHitTestReturns() {
        String[] colors = {"#f00", "#0f0", "#00f", "#ff0", "#0ff", "#f0f", "#800", "#080", "#008", "#880", "#088", "#808", "#fa0", "#0af"};
        String[] docs = {
                "<div id=c0 style='position:relative;width:200px;height:150px;background:{0}'>"
                        + "<div id=c1 style='position:absolute;left:20px;top:20px;width:80px;height:80px;z-index:-1;background:{1}'></div>"
                        + "<div id=c2 style='width:120px;height:60px;background:{2};overflow:hidden'>"
                        + "<div id=c3 style='position:absolute;left:100px;top:40px;width:60px;height:60px;background:{3}'></div>"
                        + "<div id=c4 style='width:300px;height:30px;background:{4}'></div></div>"
                        + "<div id=c5 style='float:left;width:50px;height:50px;background:{5}'></div>"
                        + "<div id=c6 style='position:relative;margin-left:30px;margin-top:-20px;width:60px;height:40px;background:{6}'></div></div>",
                "<div id=c0 style='isolation:isolate;width:220px;height:180px;background:{0}'>"
                        + "<div id=c1 style='position:absolute;left:10px;top:10px;width:100px;height:100px;z-index:2;background:{1}'>"
                        + "<div id=c2 style='position:absolute;left:50px;top:50px;width:100px;height:60px;z-index:-1;background:{2}'></div></div>"
                        + "<div id=c3 style='position:absolute;left:40px;top:40px;width:100px;height:100px;z-index:1;background:{3};overflow:hidden;border-radius:30px'>"
                        + "<div id=c4 style='width:200px;height:50px;background:{4}'></div></div>"
                        + "<div id=c5 style='transform:translate(120px,20px);width:60px;height:60px;background:{5}'></div></div>",
                "<div id=c0 style='display:flex;position:relative;width:200px;height:100px;background:{0}'>"
                        + "<div id=c1 style='order:2;width:80px;background:{1}'><div id=c2 style='position:absolute;left:0;top:0;width:120px;height:50px;background:{2}'></div></div>"
                        + "<div id=c3 style='order:1;width:80px;background:{3}'><div id=c4 style='position:absolute;left:60px;top:30px;width:120px;height:50px;background:{4}'></div></div></div>"
                        + "<p style='margin:0'><span id=c5 style='position:relative;display:inline-block;width:40px;height:40px;background:{5}'>"
                        + "<span id=c6 style='position:absolute;left:30px;top:10px;width:60px;height:20px;background:{6}'></span></span></p>",
                "<div id=c0 style='width:200px;height:120px;overflow:hidden;isolation:isolate;background:{0}'>"
                        + "<div id=c1 style='height:200px;position:relative;background:{1}'><div id=c2 style='position:fixed;left:150px;top:60px;width:80px;height:80px;background:{2}'></div>"
                        + "<div id=c3 style='position:absolute;left:150px;top:0;width:80px;height:40px;background:{3}'></div>"
                        + "<div id=c4 style='width:300px;height:30px;margin-top:80px;background:{4}'></div></div></div>",
        };
        for (int d = 0; d < docs.length; d++) {
            String html = docs[d];
            Map<Integer, String> byColor = new HashMap<>();
            for (int i = 0; i < colors.length; i++) {
                if (!html.contains("{" + i + "}")) continue;
                html = html.replace("{" + i + "}", colors[i]);
                byColor.put(argb(colors[i]), "c" + i);
            }
            try (Probe p = new Probe(html)) {
                int checked = 0;
                for (int y = 1; y < H; y += 3) {
                    for (int x = 1; x < W; x += 3) {
                        String want = byColor.get(p.pixel(x, y));
                        if (want == null) continue; // 縁の混ざった画素・背景
                        assertEquals(want, p.hitId(x + 0.5, y + 0.5), "文書 " + d + " の (" + x + ", " + y + ")");
                        checked++;
                    }
                }
                assertTrue(checked > 500, "文書 " + d + " で調べた点が少ない: " + checked);
            }
        }
    }

    private static boolean isBlue(int argb) {
        return (argb & 0xFF) > 200 && ((argb >> 8) & 0xFF) < 40 && ((argb >> 16) & 0xFF) < 40;
    }

    private static int argb(String css) {
        int r = Character.digit(css.charAt(1), 16) * 17, g = Character.digit(css.charAt(2), 16) * 17, b = Character.digit(css.charAt(3), 16) * 17;
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }
}
