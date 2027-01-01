package io.github.bulixengine.core.l4_paint.scene_traversal;

import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.SceneSource;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * シーンのたどり（{@link SceneTraversal}。BX-206B）: 項目の親の錨・保持層の範囲・マスクの項目は層のたどりの入れ子が決める（以前の列の階層
 * {@code FrameStructure} と描画器の準備の列 {@code FrameComposer} を置き換えた）。
 *
 * <ul>
 *   <li>部品と子の箱の錨は自分の箱の錨の下に付く。{@code ::backdrop} は dialog の錨より先に描き、その錨の下に付く。</li>
 *   <li>保持層の候補の中身は、範囲の始まりと終わりの間に中身の節の子孫だけをたどる。描画順で続かない中身は候補にしない。重ねの文脈を
 *   作らないコンテナの流れの段に分かれる中身は、間に描く流れの箱が切り取りに重ならなければ続けて描く（BX-313K）。</li>
 *   <li>中身を 1 つの節にまとめたコンテナはスクロール 0 で組み、今のスクロール量を中身の節の錨の移動で渡す。</li>
 *   <li>列だけのフレームの親は項目の鍵から引く。描いた画素は、同じ状態を新しい描画器で全面に描いた画素と同じ。</li>
 * </ul>
 */
class SceneTraversalTest {
    private static final int W = 400, H = 300;

    /** たどった順の項目・錨と、子をたどる範囲を聞かれた錨のうち中身の節の錨の中身（{@code childCull}。{@link #walk} が絞る）。 */
    private static final class Rec implements SceneTraversal.Visitor {
        final List<TestItem> items = new ArrayList<>();
        final List<WalkAnchor> parents = new ArrayList<>();
        final List<WalkAnchor> anchors = new ArrayList<>();
        List<SceneTraversal.Content> began = new ArrayList<>();
        final List<WalkAnchor> asked = new ArrayList<>();
        List<SceneTraversal.Content> contents = List.of();
        io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene scene;

        @Override
        public void anchor(WalkAnchor a) {
            items.add(io.github.bulixengine.test_support.page_samples.TestItems.value(a.item()));
            parents.add(a.parent());
            anchors.add(a);
        }

        @Override
        public void item(io.github.bulixengine.core.l4_paint.scene_building.draw_ops.OpItem item, WalkAnchor parent, boolean mask) {
            items.add(io.github.bulixengine.test_support.page_samples.TestItems.value(item));
            parents.add(parent);
            anchors.add(null);
        }

        @Override
        public float[] childCull(WalkAnchor a) {
            if (!asked.contains(a)) asked.add(a);
            return null;
        }

        int parent(int i) {
            WalkAnchor p = parents.get(i);
            return p == null ? -1 : anchors.indexOf(p);
        }

        int indexOf(String id) {
            for (int i = 0; i < items.size(); i++) if (id.equals(items.get(i).id())) return i;
            return -1;
        }

        boolean hasAncestor(int i, int ancestor) {
            for (int p = parent(i), guard = 0; p >= 0 && guard < 256; p = parent(p), guard++) if (p == ancestor) return true;
            return false;
        }
    }

    private static StandaloneHost view(String body) {
        StandaloneHost v = new StandaloneHost("<html><body style='margin:0;font:16px/20px monospace'>" + body + "</body></html>", W, H,
                FontResolver.FALLBACK);
        v.frame(1000L, new SoftwareRenderBackend(W, H, 1f), true);
        return v;
    }

    private static Rec walk(EngineView ui) {
        SceneSource s = ui.renderFrame(null, null, 1000L).scene();
        assertNotNull(s, "前提: シーンがある");
        SceneTraversal t = new SceneTraversal(ui.rootW(), ui.rootH(), s.keyframes());
        Rec r = new Rec();
        r.scene = s.scene();
        t.walk(s.scene(), s.properties(), null, r);
        r.contents = t.contents();
        List<SceneTraversal.Content> began = new ArrayList<>(); // 箱の錨にも聞く（BX-313K）: 中身の節の錨に聞いたものだけ
        for (WalkAnchor a : r.asked) for (SceneTraversal.Content c : r.contents) if (c.anchor == a) began.add(c);
        r.began = began;
        return r;
    }

    @Test
    void partsAndChildAnchorsHangUnderTheirBoxAnchor() {
        try (StandaloneHost v = view("<div id=a style='transform:rotate(5deg);background:#eee;padding:4px'>"
                + "<div id=b style='background:#f00;width:20px;height:20px'></div></div>")) {
            Rec r = walk(v.ui());
            int a = r.indexOf("a"), aBg = r.indexOf("a_bg"), b = r.indexOf("b"), bBg = r.indexOf("b_bg");
            assertTrue(a >= 0 && aBg >= 0 && b >= 0 && bBg >= 0, "錨と背景の項目がある");
            assertEquals(ElementType.NODE, r.items.get(a).type());
            assertEquals(a, r.parent(aBg), "部品の親は自分の箱の錨");
            assertEquals(a, r.parent(b), "子の箱の錨の親は、自分の錨を出す親の箱の錨");
            assertEquals(b, r.parent(bBg));
        }
    }

    @Test
    void backdropHangsUnderTheDialogAnchorDrawnAfterIt() {
        try (StandaloneHost v = view("<style>dialog::backdrop{background:rgba(255,0,0,0.5)}</style><dialog id=d>x</dialog>")) {
            ((HtmlElement) v.root().getNodeById("d")).showModal();
            v.frame(1016L, new SoftwareRenderBackend(W, H, 1f), true);
            Rec r = walk(v.ui());
            int backdrop = r.indexOf("d_backdrop"), dialog = r.indexOf("d");
            assertTrue(backdrop >= 0 && dialog > backdrop, "::backdrop は dialog の錨より先に描く");
            assertEquals(dialog, r.parent(backdrop), "先に組んだ dialog の錨を親にし、描く位置では同じ錨を渡す");
        }
    }

    @Test
    void contentDescendantsAreContiguousAfterTheContentNode() {
        try (StandaloneHost v = view("<div id=s style='overflow:auto;height:60px;width:150px;opacity:.9'>"
                + "<p>one</p><p>two</p><p>three</p><p>four</p><p>five</p></div><div id=after style='height:10px;background:#00f'></div>")) {
            Rec r = walk(v.ui());
            assertEquals(1, r.began.size(), "中身を 1 つの節にまとめた重なりの文脈のコンテナ: 中身の子をたどる範囲を聞く");
            int node = r.indexOf("s" + SceneWalker.SCROLL_CONTENT_SUFFIX);
            assertEquals(r.indexOf("s"), r.parent(node), "中身の節の親はコンテナの錨");
            assertTrue(r.began.get(0).anchor == r.anchors.get(node), "聞くのは中身の節の錨を渡した後");
            int first = -1, last = -1;
            for (int i = 0; i < r.items.size(); i++) {
                if (!r.hasAncestor(i, node)) continue;
                if (first < 0) first = i;
                last = i;
            }
            for (int i = first; i <= last; i++) assertTrue(r.hasAncestor(i, node), "中身の子孫は描く順で続く: " + r.items.get(i).id());
            assertTrue(last - first > 5, "子孫の項目がある");
            assertTrue(io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering.together(layerOf(r, v, "s")), "中身の層の候補になる");
        }
    }

    @Test
    void flowContentOfABlockScrollerIsPaintedTogetherWhenNothingInBetweenOverlapsIt() {
        // 重なりの文脈を作らないコンテナの中身の文字は祖先のインラインの段で描かれ、後ろの兄弟の背景がその前に描かれる。兄弟が切り取りに
        // 重ならなければ、中身をブロックの段で続けて描いても絵は同じなので、続けて描いて中身の層の候補にする（BX-313K。Chrome が重ならない間の
        // 塊をまたいでスクロールの中身を 1 つの層にまとめるのと同じ）
        try (StandaloneHost v = view("<div id=s style='overflow:auto;height:40px;width:150px'>"
                + "<p style='background:#eee'>one</p><p style='background:#ddd'>two</p><p>three</p><p>four</p></div>"
                + "<div id=after style='height:10px;background:#00f'></div>")) {
            Rec r = walk(v.ui());
            assertEquals(1, r.contents.size(), "前提: 中身を 1 つの節にまとめた");
            var l = layerOf(r, v, "s");
            assertTrue(!io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering.together(l)
                    && io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering.eligible(l), "前提: 中身は流れの段に分かれる");
            assertEquals(List.of(l), io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering.together(r.scene.root, List.of(l)),
                    "間に描く兄弟が切り取りに重ならないので候補にする");
            int node = r.indexOf("s" + SceneWalker.SCROLL_CONTENT_SUFFIX);
            int[] span = contentSpan(r, node);
            for (int i = span[0]; i <= span[1]; i++) assertTrue(r.hasAncestor(i, node), "中身の子孫は描く順で続く: " + r.items.get(i).id());
            assertTrue(r.items.get(span[1]).id().contains("_text") || span[1] - span[0] > 8, "文字（インラインの段）も中身に続けて描く");
            assertTrue(r.indexOf("after") > span[1], "後ろの兄弟は中身の後");
        }
    }

    @Test
    void flowContentOverlappedByAnotherFlowBoxIsNotPaintedTogether() {
        // 後ろの兄弟が負の余白でコンテナの切り取りに入る（その背景は中身の箱の背景の後・中身の文字の前に描く）。続けて描くと順が変わるので、
        // 描く順のまま描き、候補にしない。float が切り取りに入る場合も同じ（float の段は中身のブロックの段とインラインの段の間）
        String[] intruders = {
                "<div id=after style='margin-top:-20px;height:30px;background:rgba(0,0,255,.5)'></div>",
                "<div style='height:0'><div id=after style='float:left;width:60px;height:30px;margin-top:-30px;background:rgba(0,0,255,.5)'></div></div>",
        };
        for (String intruder : intruders) {
            try (StandaloneHost v = view("<div id=s style='overflow:auto;height:40px;width:150px'>"
                    + "<p style='background:#eee'>one</p><p style='background:#ddd'>two</p><p>three</p><p>four</p></div>" + intruder)) {
                Rec r = walk(v.ui());
                assertEquals(1, r.contents.size(), "前提: 中身を 1 つの節にまとめた");
                var l = layerOf(r, v, "s");
                assertTrue(io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollLayering.together(r.scene.root, List.of(l)).isEmpty(),
                        "切り取りに重なる流れの箱が間に描かれるので候補にしない: " + intruder);
                int node = r.indexOf("s" + SceneWalker.SCROLL_CONTENT_SUFFIX), after = r.indexOf("after");
                int[] span = contentSpan(r, node);
                assertTrue(after > span[0] && after < span[1], "割り込む箱は中身の段の間に描く（描く順のまま）: " + intruder);
            }
        }
    }

    /** 中身の節 {@code node} の子孫の項目の最初と最後の位置。 */
    private static int[] contentSpan(Rec r, int node) {
        int first = -1, last = -1;
        for (int i = 0; i < r.items.size(); i++) {
            if (!r.hasAncestor(i, node)) continue;
            if (first < 0) first = i;
            last = i;
        }
        assertTrue(first >= 0 && last > first, "中身の項目がある");
        return new int[]{first, last};
    }

    private static io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer layerOf(Rec r, StandaloneHost v, String id) {
        var l = r.scene.layerByNodeId(v.root().getNodeById(id).nodeId());
        assertNotNull(l, "前提: 層がある");
        return l;
    }

    private static String scrollDoc() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 30; i++) rows.append("<div style='height:20px;background:#").append(i % 2 == 0 ? "48c" : "c84").append("'>r").append(i).append("</div>");
        StringBuilder tall = new StringBuilder();
        for (int i = 0; i < 20; i++) tall.append("<p style='margin:0;height:20px'>p").append(i).append("</p>");
        return "<style>body{margin:0}#box{position:absolute;left:10px;top:10px;width:120px;height:100px;overflow-y:auto}#h{background:#eee}#h:hover{background:#f00}</style>"
                + "<div id='box'>" + rows + "</div><div style='height:120px'></div><div id='h'>hover</div>" + tall;
    }

    @Test
    void scrollingAOneNodeContainerMovesOnlyItsContentNode() {
        try (StandaloneHost v = new StandaloneHost(scrollDoc(), 200, 160, FontResolver.FALLBACK)) {
            EngineView ui = v.ui();
            Rec a = walk(ui);
            // 窓より長い文書はビューポートの中身の節も持つ（BX-356 ④。描く順で先）。ここで見るのは #box の中身
            assertEquals(2, a.contents.size(), "中身を 1 つの節にまとめたスクロールコンテナ（ビューポートと #box）");
            assertNull(a.contents.get(0).node().parent(), "前提: 先の中身はビューポート");
            String id = a.contents.get(1).id();
            assertTrue(a.anchors.get(a.indexOf(id)).dy == 0f, "スクロール 0 なら動かない");

            v.input().scrolling().wheel(40, 40, 0, -3); // コンテナの上でスクロールする
            ui.flushInvalidation();
            Rec b = walk(ui);
            WalkAnchor node = b.anchors.get(b.indexOf(id));
            assertTrue(node.moved && node.dy < 0f, "中身の節をスクロール量だけ上へ動かす: " + node.dy);
            assertEquals(a.items, b.items, "中身はスクロール 0 の位置で組む（項目は変わらない）");
        }
    }

    @Test
    void scrolledFramesMatchAFreshBackend() {
        try (StandaloneHost v = new StandaloneHost(scrollDoc(), 200, 160, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(200, 160, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            v.input().scrolling().wheel(40, 40, 0, -3); // コンテナ
            v.frame(t += 16, b, true);
            v.input().scrolling().wheel(180, 150, 0, -4); // 文書
            v.frame(t += 16, b, true);
            try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(200, 160, 1f)) {
                fresh.render(v.ui().renderFrame(null, null, t));
                assertTrue(java.util.Arrays.equals(fresh.pixmap().pixels(), b.pixmap().pixels()), "差分で描いた画素 = 新しい描画器の全面");
            }
        }
    }

    /** 切り抜くだけのコンテナ 3 つ（範囲の無い hidden・範囲のある hidden・範囲の無い auto）と、実際にスクロールする auto 1 つ。 */
    private static String clipDoc() {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 8; i++) rows.append("<div style='height:20px;background:#").append(i % 2 == 0 ? "48c" : "c84").append("'>r").append(i).append("</div>");
        return "<style>body{margin:0}.c{width:90px;height:60px;float:left;margin:4px;opacity:.95}</style>"
                + "<div id=fit class=c style='overflow:hidden'><div style='height:20px;background:#0a0'>a</div></div>"
                + "<div id=hid class=c style='overflow:hidden'>" + rows + "</div>"
                + "<div id=idle class=c style='overflow:auto'><div style='height:20px;background:#a0a'>b</div></div>"
                + "<div id=auto class=c style='overflow:auto'>" + rows + "</div>";
    }

    private static List<String> mergedIds(Rec r) {
        List<String> ids = new ArrayList<>();
        for (SceneTraversal.Content c : r.contents) ids.add(c.node().getId());
        return ids;
    }

    @Test
    void onlyContainersThatActuallyScrollMergeTheirContent() {
        // BX-235B（決定 Y）: 切り抜くだけの overflow: hidden・範囲の無いコンテナは、中身を 1 つの節にまとめず、保持層の候補にもしない
        try (StandaloneHost v = new StandaloneHost(clipDoc(), W, H, FontResolver.FALLBACK)) {
            v.frame(1000L, new SoftwareRenderBackend(W, H, 1f), true);
            Rec r = walk(v.ui());
            assertEquals(List.of("auto"), mergedIds(r), "まとめるのは利用者がスクロールでき、範囲のあるコンテナだけ");
            assertEquals(1, r.began.size(), "保持層の候補も同じ 1 つ");
            assertEquals(-1, r.indexOf("hid" + SceneWalker.SCROLL_CONTENT_SUFFIX), "切り抜くだけのコンテナは中身の節を出さない");

            // スクリプトで動かした overflow: hidden は実際にスクロールしている: まとめ、中身はスクロール 0 で組んで中身の節を動かす
            ((HtmlElement) v.root().getElementById("hid")).setScrollTop(30f);
            v.ui().flushInvalidation();
            Rec s = walk(v.ui());
            assertEquals(List.of("hid", "auto"), mergedIds(s), "動かした hidden はまとめる");
            WalkAnchor node = s.anchors.get(s.indexOf("hid" + SceneWalker.SCROLL_CONTENT_SUFFIX));
            assertTrue(node.moved && node.dy == -30f, "中身の節をスクロール量だけ動かす: " + node.dy);

            ((HtmlElement) v.root().getElementById("hid")).setScrollTop(0f);
            v.ui().flushInvalidation();
            assertEquals(List.of("auto"), mergedIds(walk(v.ui())), "0 へ戻したら切り抜くだけに戻る");
        }
    }

    @Test
    void clipOnlyContainersDrawTheSamePixelsAcrossScrollStates() {
        // まとめるかの決めがフレームごとに変わっても（hidden を 0 → 30 → 0 と動かす）、差分で描いた画素は新しい描画器の全面と同じ
        try (StandaloneHost v = new StandaloneHost(clipDoc(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            HtmlElement hid = (HtmlElement) v.root().getElementById("hid");
            for (float y : new float[]{30f, 45f, 0f}) {
                hid.setScrollTop(y);
                v.input().scrolling().wheel(300, 30, 0, -1); // auto のコンテナも動かす
                v.frame(t += 16, b, true);
                try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f)) {
                    fresh.render(v.ui().renderFrame(null, null, t));
                    assertTrue(java.util.Arrays.equals(fresh.pixmap().pixels(), b.pixmap().pixels()), "hidden の scrollTop=" + y + " の画素 = 新しい描画器の全面");
                }
            }
        }
    }

    @Test
    void cardGridMergesOnlyTheScroller() {
        // card-grid-3000 の形（どのカードも overflow: hidden と transition）: 中身をまとめる・保持層の候補はスクロールするコンテナ 1 つだけ
        StringBuilder cards = new StringBuilder();
        for (int i = 0; i < 24; i++) {
            cards.append("<div class=card><div class=thumb></div><div class=desc>Item ").append(i)
                    .append(": a sturdy tool crafted for long expeditions, with enough text to wrap across several lines.</div></div>");
        }
        String html = "<style>body{margin:0}#scroller{height:200px;overflow-y:auto;overflow-x:hidden;opacity:.95}#list{display:flex;flex-wrap:wrap;gap:8px}"
                + ".card{width:120px;background:#fff;border-radius:6px;overflow:hidden;transition:transform .15s}.thumb{height:30px;background:#cde}"
                + ".desc{font-size:12px;line-height:1.4;height:30px;overflow:hidden}</style><div id=scroller><div id=list>" + cards + "</div></div>";
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK)) {
            v.frame(1000L, new SoftwareRenderBackend(W, H, 1f), true);
            Rec r = walk(v.ui());
            assertEquals(List.of("scroller"), mergedIds(r), "カードと説明文の切り抜きはまとめない");
            assertEquals(1, r.began.size(), "保持層の候補はスクロールするコンテナだけ");
        }
    }
}
