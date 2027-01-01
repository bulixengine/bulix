package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 描画だけが変わったフレームで、シーンがレイアウトの入力の箱から最新の箱を引く対応（BX-278。{@code LatestBoxes}）。
 *
 * <p>対応は組む所でだけたどる（窓の外の行の部分木はたどらない）ので、組む層が部分木の深い所の箱を指す形で、最新の値を読み落とさないことを
 * 外から見た出力で確かめる: 継承する色を変えるたびに、スクロールの窓を掛けた面と窓を外した面（リストに補間の宣言。色では動かない {@code opacity} の {@code transition}。恒等の
 * {@code translate} は位置指定の子孫の包含ブロックを作るので使わない。BX-325 ④）の
 * 画素が、その色とスクロール量で最初から開いた面（前回の箱もシーンも無いので対応を使わない、独立の面）と一致すること。深い所を指す形は、窓の外の行の中から包含ブロック（初期包含ブロック）の
 * 流れの外へ上げた位置指定の子孫（窓の中に描く）・インラインの中の {@code inline-block}・{@code display: contents} の子の子・
 * リストのマーカー・行の中の入れ子のリスト。どれも {@code currentcolor} で描くので、古い箱を読めば色が違う。</p>
 */
class SceneLatestBoxesTest {
    private static final int W = 360, H = 480, ROWS = 2000, FAR_ROW = 1500, VIDEO_ROW = 1600;

    private static String html(boolean full, String color) {
        StringBuilder sb = new StringBuilder(ROWS * 80);
        sb.append("<style>body{margin:8px;font-size:13px} ul{list-style:none;padding:0;margin:0} li{padding:3px;border-bottom:1px solid currentcolor}"
                + " .ib{display:inline-block;border:2px solid currentcolor;padding:1px}"
                + " .far{position:absolute;left:250px;top:30px;width:40px;height:14px;background:currentcolor}")
                .append(full ? " #list{transition:opacity 1s}" : "").append("</style>")
                .append("<div id=\"scroller\" style=\"height:400px;overflow-y:auto;color:").append(color).append("\"><ul id=\"list\">");
        for (int i = 1; i <= ROWS; i++) {
            sb.append("<li id=\"item-").append(i).append("\">");
            switch (i) {
                case 2 -> sb.append("<span>in <span class=\"ib\">ib</span> line</span>");
                case 3 -> sb.append("<div style=\"display:contents\"><p style=\"margin:0;border-left:3px solid currentcolor\">contents</p></div>");
                case 4 -> sb.append("<ul style=\"list-style:square inside;padding-left:12px\"><li>nested</li><li>marker</li></ul>");
                case FAR_ROW -> sb.append("far row <span class=\"far\" id=\"far\"></span>");
                case VIDEO_ROW -> sb.append("<video id=\"vid\" src=\"a.mp4\" style=\"width:40px;height:20px\"></video>");
                default -> sb.append("Row item #").append(i);
            }
            sb.append("</li>");
        }
        return sb.append("</ul></div>").toString();
    }

    private static StandaloneHost open(boolean full) {
        return open(full, "#123");
    }

    private static StandaloneHost open(boolean full, String color) {
        StandaloneHost v = new StandaloneHost(html(full, color), W, H, FontResolver.FALLBACK);
        v.clock(new io.github.bulixengine.core.l1_base.primitives.Clock.Manual());
        return v;
    }

    private static int[] fresh(StandaloneHost v, long now) {
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.frame(now, b, true);
            return b.pixmap().pixels().clone();
        }
    }

    /** 色 {@code color}・スクロール量 {@code y} で最初から開いた面の画素（独立の面）。 */
    private static int[] cold(String color, float y) {
        try (StandaloneHost c = open(false, color); SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            c.frame(1000, new MutationScenario.NoDraw(), true);
            ((HtmlElement) c.ui().findNode("scroller")).setScrollTop(y);
            c.frame(1016, b, true);
            return b.pixmap().pixels().clone();
        }
    }

    private static String diff(int[] want, int[] got) {
        int n = 0, first = -1;
        for (int i = 0; i < want.length; i++) {
            if (want[i] != got[i] && n++ == 0) first = i;
        }
        return n == 0 ? "" : n + " 画素が違う（最初は " + first % W + "," + first / W + "）";
    }

    private static void color(List<StandaloneHost> hosts, String c) {
        for (StandaloneHost h : hosts) {
            ((HtmlElement) h.ui().findNode("scroller")).setAttribute("style", "height:400px;overflow-y:auto;color:" + c);
        }
    }

    private static void scroll(List<StandaloneHost> hosts, float y) {
        for (StandaloneHost h : hosts) ((HtmlElement) h.ui().findNode("scroller")).setScrollTop(y);
    }

    private static int unbuilt(StandaloneHost v) {
        SceneLayer list = v.ui().scene().layerByNodeId(v.ui().findNode("list").nodeId());
        int n = 0;
        for (SceneChunk c : list.children.chunks) if (c.isUnbuilt()) n++;
        return n;
    }

    @Test
    void inheritedColorChangesReachEveryBoxTheBuiltLayersPointInto() {
        try (StandaloneHost v = open(false); StandaloneHost ref = open(true);
             SoftwareRenderBackend live = new SoftwareRenderBackend(W, H, 1f)) {
            List<StandaloneHost> both = List.of(v, ref);
            long now = 1000;
            v.frame(now, live, true);
            StringBuilder report = new StringBuilder();
            String[] colors = {"#c00", "#0a0", "#00c", "#a50"};
            float[] stops = {0, 0, 120, 29000};
            for (int k = 0; k < colors.length; k++) {
                scroll(both, stops[k]);
                color(both, colors[k]);
                now += 16;
                v.frame(now, live, false);
                String what = "color " + colors[k] + " scrollTop=" + stops[k];
                int[] want = cold(colors[k], stops[k]);
                String d = diff(want, live.pixmap().pixels());
                if (!d.isEmpty()) report.append("\n  ").append(what).append(": ").append(d);
                String full = diff(want, fresh(v, now));
                if (!full.isEmpty()) report.append("\n  ").append(what).append("（全面）: ").append(full);
                String all = diff(want, fresh(ref, now));
                if (!all.isEmpty()) report.append("\n  ").append(what).append("（窓なし）: ").append(all);
                assertTrue(unbuilt(v) > 0, "窓が効いている: " + what);
            }
            assertEquals("", report.toString());
            // 最初から作った面（スクロール量を写さない）と箱の木を比べる: 窓を先頭へ戻す
            scroll(both, 0);
            v.frame(now + 16, live, false);
            assertNull(FrameOracle.firstDifference(v), "最初から作った面と箱の木が同じ");
        }
    }

    @Test
    void theOutOfFlowDescendantOfAnUnbuiltRowIsPaintedWithItsLatestColor() {
        try (StandaloneHost v = open(false); StandaloneHost ref = open(true);
             SoftwareRenderBackend live = new SoftwareRenderBackend(W, H, 1f)) {
            List<StandaloneHost> both = List.of(v, ref);
            long now = 1000;
            v.frame(now, live, true);
            assertNull(v.ui().scene().layerByNodeId(v.ui().findNode("item-" + FAR_ROW).nodeId()), "遠い行は窓の外（組んでいない）");
            color(both, "#e0e");
            v.frame(now += 16, live, false);
            SceneEmitter e = v.ui().v3().emitter();
            assertTrue(e.builtLayers() < 600, "窓の外の行は組まない: " + e.builtLayers() + " 層");
            // 位置指定の子孫は窓の中（初期包含ブロックの top:30px）に描く。塗りは currentcolor（新しい色）
            int px = live.pixmap().pixels()[(30 + 7) * W + 250 + 20];
            assertEquals(0xFFEE00EE, px, String.format("流れの外へ上げた子孫は最新の色で描く: %08X", px));
            assertEquals("", diff(cold("#e0e", 0), live.pixmap().pixels()));
            assertEquals("", diff(cold("#e0e", 0), fresh(ref, now)));
        }
    }

    @Test
    void readersOfAnUnbuiltRowSeeItsLatestBox() {
        try (StandaloneHost v = open(false)) {
            var noDraw = new MutationScenario.NoDraw();
            long now = 1000;
            v.frame(now, noDraw, true);
            assertNull(v.ui().scene().layerByNodeId(v.ui().findNode("vid").nodeId()), "動画の行は窓の外（組んでいない）");
            // 描画だけが読む属性の変化（レイアウトは前回の断片のまま）と、継承する色の変化を同じフレームに
            ((HtmlElement) v.ui().findNode("vid")).setAttribute("src", "b.mp4");
            color(List.of(v), "#456");
            v.frame(now += 16, noDraw, false);
            var videos = v.ui().videos();
            assertEquals(List.of("b.mp4"), videos.stream().map(io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneVideo::src).toList(),
                    "窓の外の行の動画の一覧は最新の箱の属性");
            assertEquals("b.mp4", videos.get(0).playback().src(), "再生の鍵も新しい src の状態（BX-367B）");
        }
    }
}
