package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 包含ブロックとの間に重ねの文脈（不透明度・{@code clip-path}・{@code isolation} など）がある流れの外の箱は、その重ねの文脈の効果と z-index の
 * 局所性を受け、位置・スクロール・切り抜きは包含ブロックに従う（CSS 2.2 付録 E・CSS Position 3 §3・CSS Masking 1 §5.1。BX-313 ①）。以前はシーンが
 * 流れの外の層を包含ブロックの子に置き、間の重ねの文脈の外で描いた。
 */
class OofStackingRoutePaintTest {
    private static final String CSS = "<style>html,body{margin:0}html{background:#fff}</style>";
    private static final int W = 160, H = 120, HALF_BLUE = 0xFF8080FF, BLUE = 0xFF0000FF, RED = 0xFFFF0000, WHITE = 0xFFFFFFFF;
    /** 文書をスクロールできる（本文がスクロールコンテナ）。 */
    private static final String SCROLL_CSS = "<style>html,body{height:100%;margin:0}html{background:#fff}body{overflow-y:auto}</style>";
    private static final String ABS = "position:absolute;width:40px;height:40px;background:#00f;";

    @Test
    void theOpacityBetweenTheContainingBlockAndAnAbsoluteBoxReachesIt() {
        int[] px = render(CSS + "<div style='position:relative'><div style='opacity:.5'><div style='" + ABS + "left:10px;top:10px'></div>"
                + "</div></div>");
        assertNear(HALF_BLUE, px[30 * W + 30], "半透明の青");
    }

    @Test
    void theOpacityOfAnAncestorReachesAFixedBox() {
        int[] px = render(CSS + "<div style='opacity:.5;height:10px'><div style='" + ABS.replace("absolute", "fixed") + "left:10px;top:20px'>"
                + "</div></div>");
        assertNear(HALF_BLUE, px[40 * W + 30], "半透明の青");
    }

    /** 間の重ねの文脈の {@code overflow} は包含ブロックの外の箱を切らない（効果は掛かる）。 */
    @Test
    void theOverflowOfTheStackingContextDoesNotClipTheAbsoluteBox() {
        int[] px = render(CSS + "<div style='position:relative'><div style='opacity:.5;overflow:hidden;width:20px;height:20px'>"
                + "<div style='" + ABS + "left:30px;top:30px'></div></div></div>");
        assertNear(HALF_BLUE, px[50 * W + 50], "切られずに半透明");
    }

    /** z-index は重ねの文脈の中で比べる: 中の z-index: 10 は、外の z-index: 1 の兄弟の下。 */
    @Test
    void theZIndexOfTheAbsoluteBoxIsLocalToTheStackingContext() {
        int[] px = render(CSS + "<div style='position:relative'><div style='opacity:.99'><div style='" + ABS + "left:0;top:0;z-index:10'></div>"
                + "</div><div style='position:relative;z-index:1;width:40px;height:40px;background:#f00'></div></div>");
        assertNear(RED, px[20 * W + 20], "外の z-index: 1 の赤が上");
    }

    @Test
    void theClipPathBetweenClipsTheAbsoluteBox() {
        int[] px = render(CSS + "<div style='position:relative'><div style='clip-path:inset(0);height:20px'><div style='" + ABS + "left:0;top:0'>"
                + "</div></div></div>");
        assertEquals(BLUE, px[10 * W + 20], "切り抜きの中は青");
        assertEquals(WHITE, px[30 * W + 20], "切り抜きの外は描かない");
    }

    /** {@code isolation: isolate} の中の混ぜる箱は、重ねの文脈の外の背景と混ざらない。 */
    @Test
    void anIsolatedStackingContextKeepsTheBlendOfTheAbsoluteBoxInside() {
        int[] px = render(CSS + "<div style='position:relative;background:#ff0;height:60px'><div style='isolation:isolate'>"
                + "<div style='" + ABS + "left:10px;top:10px;mix-blend-mode:multiply'></div></div></div>");
        assertEquals(BLUE, px[30 * W + 30], "背景（黄）と掛け合わせない");
    }

    /** 包含ブロックとの間のスクロールコンテナは、流れの外の箱を動かさず切らない（効果は掛かる）。 */
    @Test
    void aScrollerBetweenNeitherMovesNorClipsTheAbsoluteBox() {
        String html = CSS + "<div style='position:relative'><div id=s style='overflow:auto;height:50px;width:100px'>"
                + "<div style='opacity:.5;height:300px'><div style='" + ABS + "left:10px;top:60px'></div></div></div></div>";
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            assertNear(HALF_BLUE, cpu.pixmap().pixels()[80 * W + 30], "スクロールの前: 切られずに半透明");
            view.mouseMove(30, 20);
            view.scroll(0, -2);
            view.frame(1100, cpu, true);
            assertNear(HALF_BLUE, cpu.pixmap().pixels()[80 * W + 30], "スクロールの後も同じ所");
        } finally {
            view.close();
        }
    }

    /** 間のスクロールコンテナをスクロールしたフレームの部分の描き直しは、全面の描画と同じ（通した層は動かず、中身は動く）。 */
    @Test
    void scrollingAScrollerBetweenRepaintsLikeAFullFrame() {
        String html = CSS + "<div style='position:relative'><div id=s style='overflow:auto;height:60px;width:100px'>"
                + "<div style='opacity:.5;height:300px;background:linear-gradient(#f00,#0f0)'><div style='" + ABS + "left:30px;top:70px'></div>"
                + "</div></div></div>";
        List<int[]> partial = scrolled(html, true), full = scrolled(html, false);
        for (int i = 0; i < full.size(); i++) assertArrayEquals(full.get(i), partial.get(i), "フレーム " + i);
    }

    private static List<int[]> scrolled(String html, boolean damage) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f).partialRepaint(damage)) {
            List<int[]> out = new ArrayList<>();
            long now = 1000;
            view.frame(now, cpu, true);
            view.mouseMove(30, 20);
            for (int i = 0; i < 3; i++) {
                view.scroll(0, -1);
                view.frame(now += 100, cpu, true);
                out.add(cpu.pixmap().pixels().clone());
            }
            return out;
        } finally {
            view.close();
        }
    }

    /**
     * 入れ子: 不透明度の箱の中の z-index のある絶対配置の箱（それ自身が主に置かれる重ねの文脈）の中の固定配置の箱は、両方の重ねの文脈の中に
     * 描く（通す列は主に置かれる流れの外の層も通る）。
     */
    @Test
    void aFixedBoxInsideARoutedAbsoluteStackingContextReceivesBothEffects() {
        int[] px = render(CSS + "<div style='opacity:.5;height:10px'><div style='position:absolute;left:0;top:0;width:10px;height:10px;"
                + "z-index:1;opacity:.5'><div style='" + ABS.replace("absolute", "fixed") + "left:20px;top:30px'></div></div></div>");
        assertNear(0xFFBFBFFF, px[50 * W + 40], "不透明度 .25 の青");
    }

    /** 表の中の流れの外の箱も、表（重ねの文脈）の不透明度を受ける（道は行と行の群を通る）。 */
    @Test
    void anAbsoluteBoxInATableCellReceivesTheOpacityOfTheTable() {
        int[] px = render(CSS + "<div style='position:relative'><table style='opacity:.5;border-spacing:0'><tr><td>"
                + "<div style='" + ABS + "left:10px;top:10px'></div></td></tr></table></div>");
        assertNear(HALF_BLUE, px[30 * W + 30], "半透明の青");
    }

    /** z-index のある flex の項目は重ねの文脈: 中の z-index: 10 は、外の z-index: 2 の兄弟の下。 */
    @Test
    void aZIndexedFlexItemIsTheStackingContextOfTheAbsoluteBox() {
        int[] px = render(CSS + "<div style='position:relative'><div style='display:flex'><div style='z-index:1;width:50px;height:50px'>"
                + "<div style='" + ABS + "left:0;top:0;z-index:10'></div></div></div>"
                + "<div style='position:absolute;left:0;top:0;z-index:2;width:40px;height:40px;background:#f00'></div></div>");
        assertNear(RED, px[20 * W + 20], "外の z-index: 2 の赤が上");
    }

    /** 段に分かれた重ねの文脈の流れの外の箱は 1 度だけ描く（分かれた断片ごとに置かない）。 */
    @Test
    void aFragmentedStackingContextPaintsTheAbsoluteBoxOnce() {
        int[] px = render(CSS + "<div style='position:relative'><div style='columns:2;column-gap:0;width:160px;height:40px'>"
                + "<div style='opacity:.5;height:80px'><div style='" + ABS + "left:20px;top:10px'></div></div></div></div>");
        assertNear(HALF_BLUE, px[30 * W + 40], "1 度だけ描いた半透明の青");
    }

    /** ページをスクロールしても、不透明度の祖先の中の固定配置の箱は画面の同じ所に半透明で描く。 */
    @Test
    void aFixedBoxInAnOpacityAncestorStaysWithTheViewportOnPageScroll() {
        String html = SCROLL_CSS + "<div style='opacity:.5;height:400px'><div style='" + ABS.replace("absolute", "fixed") + "left:10px;top:20px'>"
                + "</div></div>";
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            assertNear(HALF_BLUE, cpu.pixmap().pixels()[40 * W + 30], "スクロールの前");
            view.input().scrolling().wheel(100, 100, 0, -30);
            view.ui().flushInvalidation();
            assertTrue(view.ui().propertyTrees().scroll.offsets().asMap().values().stream().anyMatch(xy -> xy[1] >= 20f), "前提: スクロールした");
            view.frame(1100, cpu, true);
            assertEquals(WHITE, cpu.pixmap().pixels()[19 * W + 30], "上の外");
            assertNear(HALF_BLUE, cpu.pixmap().pixels()[40 * W + 30], "スクロールの後も同じ所");
            assertEquals(0, view.ui().v3().emitter().routeMisses(), "道の上の重ねの文脈に届かなかった層");
        } finally {
            view.close();
        }
    }

    /** 重ねの文脈の不透明度だけを変えたフレームの部分の描き直しは、全面の描画と同じ。 */
    @Test
    void changingOnlyTheOpacityOfTheStackingContextRepaintsTheAbsoluteBox() {
        String html = CSS + "<div style='position:relative'><div id=h style='opacity:.5;overflow:hidden;width:20px;height:20px'>"
                + "<div style='" + ABS + "left:60px;top:50px'></div></div></div>";
        List<int[]> partial = run(html, true), full = run(html, false);
        for (int i = 0; i < full.size(); i++) assertArrayEquals(full.get(i), partial.get(i), "フレーム " + i);
        assertNear(0xFFBFBFFF, full.get(0)[70 * W + 80], "不透明度 .25 の青");
    }

    private static List<int[]> run(String html, boolean damage) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f).partialRepaint(damage)) {
            List<int[]> out = new ArrayList<>();
            view.frame(1000, cpu, true);
            long now = 1000;
            for (String o : new String[]{".25", ".75", "1"}) {
                ((HtmlElement) view.root().getNodeById("h")).setAttribute("style", "opacity:" + o + ";overflow:hidden;width:20px;height:20px");
                view.frame(now += 16, cpu, true);
                out.add(cpu.pixmap().pixels().clone());
            }
            return out;
        } finally {
            view.close();
        }
    }

    /**
     * 道は行の中のインラインの箱を通る（BX-313C。以前はインラインで止まり、包含ブロックに置いて不透明度を受けなかった）: 不透明度 .5 の {@code <span>}
     * の中の流れの外の箱は半透明に描き、当たり判定の先は箱のまま。
     */
    @Test
    void theOpacityOfAnInlineAncestorReachesTheOutOfFlowBox() {
        for (String pos : new String[]{"absolute", "fixed"}) {
            String html = CSS + "<div><span style='opacity:.5'><b><span id=c style='" + ABS.replace("absolute", pos) + "left:10px;top:10px'>"
                    + "</span></b></span></div>";
            int[] px = render(html);
            assertNear(HALF_BLUE, px[30 * W + 30], pos + ": 半透明の青");
            assertEquals(1600, nonWhite(px), pos + ": 非白色の画素");
            assertEquals("c", hitId(html, 30, 30), pos + ": 当たり判定");
        }
    }

    /** {@code display: contents} の箱は層を作らないので、道はその先へ進む（祖先の不透明度は受ける）。 */
    @Test
    void aDisplayContentsBoxOnThePathIsPassedThrough() {
        int[] px = render(CSS + "<div style='opacity:.5'><div style='display:contents'><span><div style='" + ABS.replace("absolute", "fixed")
                + "left:10px;top:10px'></div></span></div></div>");
        assertNear(HALF_BLUE, px[30 * W + 30], "半透明の青");
    }

    /**
     * 不透明度 .5 の sticky の箱の中の固定配置の箱（包含ブロックは画面）は、sticky の効果を受け、文書をスクロールして sticky が貼り付いても画面の
     * 同じ所にいる（位置は根の子の原点から: {@link io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.OofBase}。BX-313C）。描画・当たり判定・矩形とも。
     */
    @Test
    void aFixedBoxInATranslucentStickyStaysWithTheViewport() {
        String html = SCROLL_CSS + "<div style='height:30px'></div><div style='position:sticky;top:0;opacity:.5;height:20px'><div id=c style='"
                + ABS.replace("absolute", "fixed") + "left:10px;top:60px'></div></div><div style='height:400px'></div>";
        int[] at = scrolledOnce(html, "c", 100, 50);
        assertEquals(60, at[0], "描画の上端");
        assertEquals(60, at[1], "矩形の上端");
        assertEquals(1, at[2], "当たり判定");
        assertNear(HALF_BLUE, at[3], "半透明の青");
    }

    /**
     * 包含ブロックとの間のスクロールコンテナの中の重ねの文脈に置いた絶対配置の箱は、スクロールしても描画・当たり判定・矩形とも動かない（位置は
     * 包含ブロックの子の原点から。以前はスクロールを置いた層が戻した）。
     */
    @Test
    void anAbsoluteBoxBeyondAScrollerStaysForPaintHitAndRect() {
        String html = CSS + "<div style='position:relative'><div style='overflow:auto;height:50px;width:100px'><div style='opacity:.5;height:300px'>"
                + "<div id=c style='" + ABS + "left:10px;top:60px'></div></div></div></div>";
        int[] at = scrolledOnce(html, "c", 30, 20);
        assertEquals(60, at[0], "描画の上端");
        assertEquals(60, at[1], "矩形の上端");
        assertEquals(1, at[2], "当たり判定");
        assertNear(HALF_BLUE, at[3], "半透明の青");
    }

    /** 間のスクロールコンテナの中の、インラインの重ねの文脈に置いた流れの外の箱も、スクロールで動かない（部分の描き直しは全面と同じ）。 */
    @Test
    void scrollingAScrollerAroundATranslucentInlineRepaintsLikeAFullFrame() {
        String html = CSS + "<div style='position:relative'><div id=s style='overflow:auto;height:60px;width:100px'>"
                + "<span style='opacity:.5'><span style='" + ABS + "left:30px;top:70px'></span>x</span>"
                + "<div style='height:300px;background:linear-gradient(#f00,#0f0)'></div></div></div>";
        List<int[]> partial = scrolled(html, true), full = scrolled(html, false);
        for (int i = 0; i < full.size(); i++) assertArrayEquals(full.get(i), partial.get(i), "フレーム " + i);
        assertEquals(WHITE, full.get(2)[69 * W + 50], "スクロールしても動かない: 上の外");
        assertNear(HALF_BLUE, full.get(2)[70 * W + 50], "スクロールしても動かない: 上端");
        assertNear(HALF_BLUE, full.get(2)[109 * W + 50], "下端");
    }

    /**
     * {@code (wx, wy)} でホイールを回してスクロールした後の {@code [列 30 の 50 行目より上を除いた描画の上端, 矩形の上端, 当たり判定が id に当たれば 1,
     * (30, 上端 + 20) の画素]}。
     */
    private static int[] scrolledOnce(String html, String id, int wx, int wy) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            view.input().scrolling().wheel(wx, wy, 0, -30);
            view.ui().flushInvalidation();
            float scrolled = (float) view.ui().propertyTrees().scroll.offsets().asMap().values().stream().mapToDouble(xy -> xy[1]).max().orElse(0);
            assertTrue(scrolled >= 20f, "前提: スクロールした " + scrolled);
            view.frame(1100, cpu, true);
            int[] px = cpu.pixmap().pixels();
            int top = -1;
            for (int y = 50; y < H && top < 0; y++) if (px[y * W + 30] != WHITE) top = y;
            float y = (float) view.document().getElementById(id).getBoundingClientRect().getY();
            var hit = view.ui().hitTest(30, top + 35); // 下の端の近く（基準を外した位置とは重ならない）
            assertEquals(0, view.ui().v3().emitter().routeMisses(), "道の上の重ねの文脈に届かなかった層");
            return new int[]{top, Math.round(y), hit != null && id.equals(hit.baseId()) ? 1 : 0, px[(top + 20) * W + 30]};
        } finally {
            view.close();
        }
    }

    private static int nonWhite(int[] px) {
        int n = 0;
        for (int i = 0; i < W * H; i++) if (px[i] != WHITE) n++;
        return n;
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

    private static void assertNear(int expected, int actual, String what) {
        for (int sh = 0; sh < 32; sh += 8) {
            int e = (expected >>> sh) & 0xFF, a = (actual >>> sh) & 0xFF;
            if (Math.abs(e - a) > 3) assertEquals(Integer.toHexString(expected), Integer.toHexString(actual), what);
        }
    }

    private static int[] render(String html) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            view.frame(1000, cpu, true);
            assertEquals(0, view.ui().v3().emitter().routeMisses(), "道の上の重ねの文脈に届かなかった層");
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        } finally {
            view.close();
        }
    }
}
