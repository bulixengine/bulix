package io.github.bulixengine.core.l5_host.live_view.frame_pipeline;

import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard.UiFocus;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.SceneEmitter;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneLocation;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneVideo;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.SceneWindows;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * シーンをスクロールの窓と先読みの帯だけ組む段（BX-271。計画書 §1.12 決定 BI・§3.5a の候補 ⑧）。
 *
 * <p>正しさは外から見た出力で確かめる: 窓の外を組まない面の画素・位置の問い・フォーカスの巡回・動画の一覧が、同じ文書の流れを全部組む面
 * （リストの {@code ul} に恒等の {@code translate} を置き、子を動かして描く層として窓を外した面。描く絵は同じ）と一致すること。窓を
 * 組まない仕組みが効いていること（窓の外のチャンクに層が無い・帯の中のスクロールはシーンを組み直さない）も構造で確かめる。</p>
 */
class SceneWindowTest {
    private static final int W = 360, H = 480, ROWS = 2000;

    private static String html(boolean full, String extraRows) {
        StringBuilder sb = new StringBuilder(ROWS * 90);
        sb.append("<style>body{margin:8px;font-size:13px} ul{list-style:none;padding:0;margin:0}"
                + " li{padding:4px;border-bottom:1px solid #ccc;background:#eef} li.b{background:#fee;padding:6px 4px}"
                + " .hdr{position:sticky;top:0;background:#fc6} #pad{height:0}")
                .append(full ? " #list{translate:0px 0px}" : "").append("</style>")
                .append("<div id=\"scroller\" style=\"height:400px;overflow-y:auto\"><div id=\"pad\"></div><ul id=\"list\">")
                .append(extraRows);
        for (int i = 1; i <= ROWS; i++) {
            sb.append("<li id=\"item-").append(i).append("\" class=\"").append(i % 3 == 0 ? "b" : "a").append("\">Row item #").append(i);
            if (i % 100 == 0) sb.append(" <button id=\"btn-").append(i).append("\">go</button>");
            if (i == 1900) sb.append("<video id=\"vid\" src=\"far.mp4\" loop style=\"width:40px;height:20px\"></video>");
            sb.append("</li>");
        }
        return sb.append("</ul></div>").toString();
    }

    private static StandaloneHost open(boolean full, String extraRows) {
        StandaloneHost v = new StandaloneHost(html(full, extraRows), W, H, FontResolver.FALLBACK);
        v.clock(new io.github.bulixengine.core.l1_base.primitives.Clock.Manual());
        return v;
    }

    private static SceneLayer list(StandaloneHost v) {
        DisplayScene scene = v.ui().scene();
        return scene.layerByNodeId(v.ui().findNode("list").nodeId());
    }

    /** 窓の外で組んでいないチャンクより前にある層（外側のマーカー・流れの外の子）は、組んだときと同じく前に並ぶ（BX-369。以前は末尾に回った）。 */
    @Test
    void layersBeforeAnUnbuiltChunkStayBeforeIt() {
        String rows = "<div>行</div>".repeat(80);
        String html = "<style>body{margin:0} li{position:relative;margin-left:40px} i{position:absolute}</style><ul><li style='height:%dpx'></li>"
                + "<li id=one><p>段落</p></li><li id=many><i id=a></i>" + rows + "<i id=b></i></li></ul>";
        for (int gap : new int[]{0, 9000}) {
            try (StandaloneHost v = new StandaloneHost(html.formatted(gap), W, H, FontResolver.FALLBACK); var none = new MutationScenario.NoDraw()) {
                v.clock(new io.github.bulixengine.core.l1_base.primitives.Clock.Manual());
                v.frame(10_000, none, true);
                TestBoxes.Box root = TestBoxes.root(v.ui());
                var one = TestBoxes.find(root, "one").paintChildren();
                var many = TestBoxes.find(root, "many").paintChildren();
                assertEquals(gap > 0, unbuilt(TestBoxes.find(root, "one").layer) > 0, "窓の外の塊は組まない");
                assertTrue(one.get(0).layer.source().box.markerBox(), "段落の前のマーカー " + gap);
                assertTrue(many.get(0).layer.source().box.markerBox(), "行の前のマーカー " + gap);
                assertEquals("a", many.get(1).key, "行の前の流れの外の子 " + gap);
                assertEquals("b", many.get(many.size() - 1).key, "行の後の流れの外の子 " + gap);
                assertEquals(83, many.size());
            }
        }
    }

    private static int unbuilt(SceneLayer l) {
        int n = 0;
        for (SceneChunk c : l.children.chunks) if (c.isUnbuilt()) n++;
        return n;
    }

    private static void scrollTo(StandaloneHost v, float y) {
        ((HtmlElement) v.ui().findNode("scroller")).setScrollTop(y);
    }

    /** 全面の画素（新しい描画器で描く）。 */
    private static int[] fresh(StandaloneHost v, long now) {
        try (SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.frame(now, b, true);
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

    @Test
    void onlyChunksNearTheScrollWindowAreBuilt() {
        try (StandaloneHost v = open(false, ""); StandaloneHost ref = open(true, "")) {
            v.frame(1000, new MutationScenario.NoDraw(), true);
            ref.frame(1000, new MutationScenario.NoDraw(), true);
            SceneLayer l = list(v);
            SceneChildren sc = l.children;
            assertTrue(sc.chunks.length > 50, "2,000 行は 60 余りのチャンク: " + sc.chunks.length);
            assertTrue(!sc.chunks[0].isUnbuilt(), "見えているチャンクは組む");
            assertTrue(sc.chunks[sc.chunks.length - 1].isUnbuilt(), "窓の外のチャンクは組まない");
            assertTrue(sc.chunks.length - unbuilt(l) <= 4, "組んだチャンクは窓と帯の分だけ: " + (sc.chunks.length - unbuilt(l)));
            assertEquals(0, sc.chunks[sc.chunks.length - 1].layers.length, "組んでいないチャンクは層を持たない");
            assertTrue(SceneWindows.hasUnbuilt(v.ui().scene()));
            assertEquals(0, unbuilt(list(ref)), "比べる相手は全部組む（子を動かして描く層の下へは窓を渡さない）");
        }
    }

    @Test
    void scrolledFramesPaintTheSamePixelsAsTheFullyBuiltList() {
        float[] stops = {0, 120, 240, 360, 480, 600, 720, 840, 960, 1500, 20000, 20150, 19900, 5000, 999999, 30000, 0};
        try (StandaloneHost v = open(false, ""); StandaloneHost ref = open(true, "");
             SoftwareRenderBackend live = new SoftwareRenderBackend(W, H, 1f)) {
            long now = 1000;
            v.frame(now, live, true);
            StringBuilder report = new StringBuilder();
            for (float y : stops) {
                scrollTo(v, y);
                scrollTo(ref, y);
                now += 16;
                v.frame(now, live, false); // 描き直す範囲だけ描く描画器（窓が動いて新しく組んだチャンクの範囲も足す）
                String d = diff(fresh(ref, now), live.pixmap().pixels());
                if (!d.isEmpty()) report.append("\n  scrollTop=").append(y).append(": ").append(d);
                String full = diff(fresh(ref, now), fresh(v, now));
                if (!full.isEmpty()) report.append("\n  scrollTop=").append(y).append("（全面）: ").append(full);
                assertTrue(unbuilt(list(v)) > 0, "窓が効いている: scrollTop=" + y);
            }
            assertEquals("", report.toString());
        }
    }

    @Test
    void scrollWithinTheBandKeepsTheSceneAndCrossingItBuildsOnlyTheNewChunks() {
        try (StandaloneHost v = open(false, "")) {
            var noDraw = new MutationScenario.NoDraw();
            long now = 1000;
            v.frame(now, noDraw, true);
            DisplayScene first = v.ui().scene();
            scrollTo(v, 150);
            v.frame(now += 16, noDraw, false);
            assertSame(first, v.ui().scene(), "帯の半分の内のスクロールはシーンを組み直さない（中身の節の移動で描く）");
            scrollTo(v, 12000);
            v.frame(now += 16, noDraw, false);
            assertNotSame(first, v.ui().scene(), "窓が帯の外へ動いたら組み直す");
            SceneEmitter e = v.ui().v3().emitter();
            assertTrue(e.builtLayers() < 600, "新しく窓に入ったチャンクだけを組む: " + e.builtLayers() + " 層");
            SceneLayer l = list(v);
            int built = 0;
            for (SceneChunk c : l.children.chunks) if (!c.isUnbuilt()) built++;
            assertTrue(built <= 4, "窓から外れたチャンクは組まないチャンクに戻す: " + built);
        }
    }

    @Test
    void restyleAndMutationsOutsideTheWindowPaintTheSamePixels() {
        try (StandaloneHost v = open(false, ""); StandaloneHost ref = open(true, "");
             SoftwareRenderBackend live = new SoftwareRenderBackend(W, H, 1f)) {
            long now = 1000;
            v.frame(now, live, true);
            StringBuilder report = new StringBuilder();
            for (StandaloneHost h : List.of(v, ref)) scrollTo(h, 8000);
            check(v, ref, live, now += 16, "スクロール", report);
            // 継承する色の変更（全部の行の箱が変わる。窓の外は組まない）
            for (StandaloneHost h : List.of(v, ref)) ((HtmlElement) h.ui().findNode("scroller")).setAttribute("style", "height:400px;overflow-y:auto;color:#c00");
            check(v, ref, live, now += 16, "継承する色", report);
            SceneEmitter e = v.ui().v3().emitter();
            assertTrue(e.builtLayers() < 600, "窓の外の行は組まない: " + e.builtLayers() + " 層");
            // リストの前の高さが変わる（リストの位置がずれる。受けた窓が変わった層は使い回さない）
            for (StandaloneHost h : List.of(v, ref)) ((HtmlElement) h.ui().findNode("pad")).setAttribute("style", "height:2600px");
            check(v, ref, live, now += 16, "前の高さ", report);
            // 窓の外の行を消す・足す
            for (StandaloneHost h : List.of(v, ref)) {
                HtmlNode li = h.ui().findNode("item-30");
                li.parent().removeChild(li);
                ((HtmlElement) h.ui().findNode("item-1700")).setAttribute("class", "b");
            }
            check(v, ref, live, now += 16, "窓の外の変更", report);
            assertEquals("", report.toString());
            // 最初から作った面（スクロール量を写さない）と箱の木を比べる: 窓を先頭へ戻す（窓の外の箱は入力から組んで読む）
            scrollTo(v, 0);
            v.frame(now += 16, live, false);
            assertTrue(FrameOracle.firstDifference(v) == null, "最初から作った面と箱の木が同じ: " + FrameOracle.firstDifference(v));
        }
    }

    private static void check(StandaloneHost v, StandaloneHost ref, SoftwareRenderBackend live, long now, String what, StringBuilder report) {
        v.frame(now, live, false);
        String d = diff(fresh(ref, now), live.pixmap().pixels());
        if (!d.isEmpty()) report.append("\n  ").append(what).append(": ").append(d);
    }

    @Test
    void queriesOutsideTheWindowAnswerFromTheInputs() {
        try (StandaloneHost v = open(false, ""); StandaloneHost ref = open(true, "")) {
            v.frame(1000, new MutationScenario.NoDraw(), true);
            ref.frame(1000, new MutationScenario.NoDraw(), true);
            for (String id : List.of("item-1500", "btn-1800", "item-2000", "vid")) {
                assertNull(v.ui().scene().layerByNodeId(v.ui().findNode(id).nodeId()), id + " は窓の外（層を組んでいない）");
                DOMRect a = ((HtmlElement) v.ui().findNode(id)).getBoundingClientRect();
                DOMRect b = ((HtmlElement) ref.ui().findNode(id)).getBoundingClientRect();
                assertEquals(b, a, id + " の境界の矩形（CSSOM）");
                SceneLocation la = v.ui().locate(v.ui().findNode(id)), lb = ref.ui().locate(ref.ui().findNode(id));
                assertNotNull(la, id + " の位置");
                assertEquals(lb.x(), la.x(), id);
                assertEquals(lb.y(), la.y(), id);
                assertEquals(lb.w(), la.w(), id);
                assertEquals(lb.h(), la.h(), id);
            }
            List<UiFocus.Candidate> tabs = UiFocus.tabOrder(v.ui()), refTabs = UiFocus.tabOrder(ref.ui());
            assertEquals(refTabs.size(), tabs.size(), "窓の外のボタンもフォーカスで巡る");
            assertEquals(ROWS / 100, tabs.size());
            List<SceneVideo> videos = v.ui().videos();
            // 再生の鍵（要素の再生の状態）は文書ごとの実体なので、別の文書の ref とは指定と属性で比べる（BX-367B）
            java.util.function.Function<SceneVideo, String> spec = x -> x.src() + " loop=" + x.loop() + " muted=" + x.muted();
            assertEquals(ref.ui().videos().stream().map(spec).toList(), videos.stream().map(spec).toList(), "窓の外の動画も一覧に入る（音を出し続ける）");
            assertEquals(List.of("far.mp4 loop=true muted=false"), videos.stream().map(spec).toList());
            assertNotNull(videos.get(0).playback(), "要素の再生の鍵を持つ");
        }
    }

    @Test
    void scrollIntoViewOfARowOutsideTheWindowShowsIt() {
        try (StandaloneHost v = open(false, ""); StandaloneHost ref = open(true, "");
             SoftwareRenderBackend live = new SoftwareRenderBackend(W, H, 1f)) {
            long now = 1000;
            v.frame(now, live, true);
            StringBuilder report = new StringBuilder();
            for (String id : List.of("item-1500", "btn-700", "item-3")) {
                for (StandaloneHost h : List.of(v, ref)) ((HtmlElement) h.ui().findNode(id)).scrollIntoView();
                check(v, ref, live, now += 16, "scrollIntoView " + id, report);
                SceneLocation at = v.ui().locate(v.ui().findNode(id));
                assertNotNull(at, id);
                assertNotNull(v.ui().scene().layerByNodeId(v.ui().findNode(id).nodeId()), id + " は窓に入って組んである");
                assertTrue(at.y() >= 0 && at.y() < H, id + " が見える位置: " + at.y());
            }
            assertEquals("", report.toString());
        }
    }

    @Test
    void aStickyChildOfTheFlowIsBuiltWhereverTheWindowIs() {
        String hdr = "<li id=\"hdr\" class=\"hdr\">header</li>";
        try (StandaloneHost v = open(false, hdr); StandaloneHost ref = open(true, hdr);
             SoftwareRenderBackend live = new SoftwareRenderBackend(W, H, 1f)) {
            long now = 1000;
            v.frame(now, live, true);
            StringBuilder report = new StringBuilder();
            for (float y : new float[]{3000, 25000, 600}) {
                scrollTo(v, y);
                scrollTo(ref, y);
                check(v, ref, live, now += 16, "sticky scrollTop=" + y, report);
                assertNotNull(v.ui().scene().layerByNodeId(v.ui().findNode("hdr").nodeId()), "貼り付く見出しの層は窓の外でも組む");
            }
            assertEquals("", report.toString());
        }
    }

    private static void assertNull(Object o, String message) {
        org.junit.jupiter.api.Assertions.assertNull(o, message);
    }
}
