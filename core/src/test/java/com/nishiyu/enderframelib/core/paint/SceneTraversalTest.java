package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.common.StandaloneView;
import com.nishiyu.enderframelib.common.TestItems;
import com.nishiyu.enderframelib.common.UiView;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.paint.model.DisplayItem;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ScrollContentInfo;
import com.nishiyu.enderframelib.core.paint.software.SoftwareRenderBackend;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * シーンのたどり（{@link SceneTraversal}。M3b-4.24b）: 項目の親の錨・保持層の範囲・マスクの項目は層のたどりの入れ子が決める（以前の列の階層
 * {@code FrameStructure} と描画器の準備の列 {@code FrameComposer} を置き換えた）。
 *
 * <ul>
 *   <li>部品と子の箱の錨は自分の箱の錨の下に付く。{@code ::backdrop} は dialog の錨より先に描き、その錨の下に付く。</li>
 *   <li>保持層の候補の中身は、範囲の始まりと終わりの間に中身の節の子孫だけをたどる。描画順で続かない中身は候補にしない。</li>
 *   <li>中身を 1 つの節にまとめたコンテナはスクロール 0 で組み、今のスクロール量を中身の節の錨の移動で渡す。</li>
 *   <li>列だけのフレームの親は項目の鍵から引く。描いた画素は、同じ状態を新しい描画器で全面に描いた画素と同じ。</li>
 * </ul>
 */
class SceneTraversalTest {
    private static final int W = 400, H = 300;

    /** たどった順の項目・錨と、保持層の候補の範囲（{@code plan} が RECORD のとき）。 */
    private static final class Rec implements SceneTraversal.Visitor {
        final List<DisplayItem> items = new ArrayList<>();
        final List<WalkAnchor> parents = new ArrayList<>();
        final List<WalkAnchor> anchors = new ArrayList<>();
        final List<int[]> ranges = new ArrayList<>();
        final List<SceneTraversal.Content> began = new ArrayList<>();
        final RetainPlan plan;
        List<ScrollContentInfo> contents = List.of();

        Rec(RetainPlan plan) { this.plan = plan; }

        @Override
        public void anchor(WalkAnchor a) {
            items.add(com.nishiyu.enderframelib.common.TestItems.value(a.item()));
            parents.add(a.parent());
            anchors.add(a);
        }

        @Override
        public void item(com.nishiyu.enderframelib.core.paint.model.PaintItem item, WalkAnchor parent, boolean mask) {
            items.add(com.nishiyu.enderframelib.common.TestItems.value(item));
            parents.add(parent);
            anchors.add(null);
        }

        @Override
        public RetainPlan beginContent(SceneTraversal.Content c) {
            began.add(c);
            if (plan == RetainPlan.RECORD) ranges.add(new int[]{items.size(), -1});
            return plan;
        }

        @Override
        public boolean endContent(SceneTraversal.Content c) {
            ranges.get(ranges.size() - 1)[1] = items.size();
            return true;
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

    private static StandaloneView view(String body) {
        StandaloneView v = new StandaloneView("<html><body style='margin:0;font:16px/20px monospace'>" + body + "</body></html>", W, H,
                FontResolver.FALLBACK);
        v.frame(1000L, new SoftwareRenderBackend(W, H, 1f), true);
        return v;
    }

    private static Rec walk(UiView ui, RetainPlan plan) {
        SceneSource s = ui.renderFrame(List.of(), null, 1000L).scene();
        assertNotNull(s, "前提: シーンがある");
        SceneTraversal t = new SceneTraversal(ui.rootW(), ui.rootH(), s.keyframes());
        Rec r = new Rec(plan);
        t.walk(s.scene(), s.dynamic(), null, r);
        r.contents = t.contents();
        return r;
    }

    @Test
    void partsAndChildAnchorsHangUnderTheirBoxAnchor() {
        try (StandaloneView v = view("<div id=a style='transform:rotate(5deg);background:#eee;padding:4px'>"
                + "<div id=b style='background:#f00;width:20px;height:20px'></div></div>")) {
            Rec r = walk(v.ui(), RetainPlan.NONE);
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
        try (StandaloneView v = view("<style>dialog::backdrop{background:rgba(255,0,0,0.5)}</style><dialog id=d>x</dialog>")) {
            ((HtmlElement) v.root().getNodeById("d")).showModal();
            v.frame(1016L, new SoftwareRenderBackend(W, H, 1f), true);
            Rec r = walk(v.ui(), RetainPlan.NONE);
            int backdrop = r.indexOf("d_backdrop"), dialog = r.indexOf("d");
            assertTrue(backdrop >= 0 && dialog > backdrop, "::backdrop は dialog の錨より先に描く");
            assertEquals(dialog, r.parent(backdrop), "先に組んだ dialog の錨を親にし、描く位置では同じ錨を渡す");
        }
    }

    @Test
    void retainRangeIsExactlyTheContentDescendants() {
        try (StandaloneView v = view("<div id=s style='overflow:auto;height:60px;width:150px;opacity:.9'>"
                + "<p>one</p><p>two</p><p>three</p><p>four</p><p>five</p></div><div id=after style='height:10px;background:#00f'></div>")) {
            Rec r = walk(v.ui(), RetainPlan.RECORD);
            assertEquals(1, r.ranges.size(), "中身を 1 つの節にまとめた重なりの文脈のコンテナ");
            int node = r.indexOf("s" + SceneWalker.SCROLL_CONTENT_SUFFIX);
            assertEquals(r.indexOf("s"), r.parent(node), "中身の節の親はコンテナの錨");
            int[] range = r.ranges.get(0);
            for (int i = 0; i < r.items.size(); i++) {
                boolean inside = i >= range[0] && i < range[1];
                assertEquals(inside, r.hasAncestor(i, node), "範囲は中身の節の子孫だけ: " + r.items.get(i).id());
            }
            assertTrue(range[1] - range[0] > 5, "子孫の項目がある");
        }
    }

    @Test
    void contentPaintedOutOfOrderIsNotRetained() {
        // 重なりの文脈を作らないコンテナの中身の文字は祖先のインラインの段で描かれ、後ろの兄弟の背景が間に入る（重ねると順が変わる）
        try (StandaloneView v = view("<div id=s style='overflow:auto;height:40px;width:150px'>"
                + "<p style='background:#eee'>one</p><p style='background:#ddd'>two</p><p>three</p><p>four</p></div>"
                + "<div style='height:10px;background:#00f'></div>")) {
            Rec r = walk(v.ui(), RetainPlan.RECORD);
            assertEquals(1, r.contents.size(), "前提: 中身を 1 つの節にまとめた");
            assertEquals(0, r.began.size(), "子孫が描画順で連続しないので保持層の候補にしない");
        }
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
        try (StandaloneView v = new StandaloneView(scrollDoc(), 200, 160, FontResolver.FALLBACK)) {
            UiView ui = v.ui();
            Rec a = walk(ui, RetainPlan.NONE);
            assertEquals(1, a.contents.size(), "中身を 1 つの節にまとめたスクロールコンテナ");
            String id = a.contents.get(0).contentId();
            assertTrue(a.anchors.get(a.indexOf(id)).dy == 0f, "スクロール 0 なら動かない");

            ui.handleScrollLocally(40, 40, 0, -3); // コンテナの上でスクロールする
            ui.flushInvalidation();
            Rec b = walk(ui, RetainPlan.NONE);
            WalkAnchor node = b.anchors.get(b.indexOf(id));
            assertTrue(node.moved && node.dy < 0f, "中身の節をスクロール量だけ上へ動かす: " + node.dy);
            assertEquals(a.items, b.items, "中身はスクロール 0 の位置で組む（項目は変わらない）");
        }
    }

    @Test
    void scrolledFramesMatchAFreshBackend() {
        try (StandaloneView v = new StandaloneView(scrollDoc(), 200, 160, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(200, 160, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            v.ui().handleScrollLocally(40, 40, 0, -3); // コンテナ
            v.frame(t += 16, b, true);
            v.ui().handleScrollLocally(180, 150, 0, -4); // 文書
            v.frame(t += 16, b, true);
            try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(200, 160, 1f, b.sessionId())) {
                fresh.render(v.ui().renderFrame(List.of(), null, t));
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
        for (ScrollContentInfo c : r.contents) ids.add(c.node().getId());
        return ids;
    }

    @Test
    void onlyContainersThatActuallyScrollMergeTheirContent() {
        // M3b-4.25b（決定 Y）: 切り抜くだけの overflow: hidden・範囲の無いコンテナは、中身を 1 つの節にまとめず、保持層の候補にもしない
        try (StandaloneView v = new StandaloneView(clipDoc(), W, H, FontResolver.FALLBACK)) {
            v.frame(1000L, new SoftwareRenderBackend(W, H, 1f), true);
            Rec r = walk(v.ui(), RetainPlan.NONE);
            assertEquals(List.of("auto"), mergedIds(r), "まとめるのは利用者がスクロールでき、範囲のあるコンテナだけ");
            assertEquals(1, r.began.size(), "保持層の候補も同じ 1 つ");
            assertEquals(-1, r.indexOf("hid" + SceneWalker.SCROLL_CONTENT_SUFFIX), "切り抜くだけのコンテナは中身の節を出さない");

            // スクリプトで動かした overflow: hidden は実際にスクロールしている: まとめ、中身はスクロール 0 で組んで中身の節を動かす
            ((HtmlElement) v.root().getElementById("hid")).setScrollTop(30f);
            v.ui().flushInvalidation();
            Rec s = walk(v.ui(), RetainPlan.NONE);
            assertEquals(List.of("hid", "auto"), mergedIds(s), "動かした hidden はまとめる");
            WalkAnchor node = s.anchors.get(s.indexOf("hid" + SceneWalker.SCROLL_CONTENT_SUFFIX));
            assertTrue(node.moved && node.dy == -30f, "中身の節をスクロール量だけ動かす: " + node.dy);

            ((HtmlElement) v.root().getElementById("hid")).setScrollTop(0f);
            v.ui().flushInvalidation();
            assertEquals(List.of("auto"), mergedIds(walk(v.ui(), RetainPlan.NONE)), "0 へ戻したら切り抜くだけに戻る");
        }
    }

    @Test
    void clipOnlyContainersDrawTheSamePixelsAcrossScrollStates() {
        // まとめるかの決めがフレームごとに変わっても（hidden を 0 → 30 → 0 と動かす）、差分で描いた画素は新しい描画器の全面と同じ
        try (StandaloneView v = new StandaloneView(clipDoc(), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            long t = 1000;
            v.frame(t, b, true);
            HtmlElement hid = (HtmlElement) v.root().getElementById("hid");
            for (float y : new float[]{30f, 45f, 0f}) {
                hid.setScrollTop(y);
                v.ui().handleScrollLocally(300, 30, 0, -1); // auto のコンテナも動かす
                v.frame(t += 16, b, true);
                try (SoftwareRenderBackend fresh = new SoftwareRenderBackend(W, H, 1f, b.sessionId())) {
                    fresh.render(v.ui().renderFrame(List.of(), null, t));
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
        try (StandaloneView v = new StandaloneView(html, W, H, FontResolver.FALLBACK)) {
            v.frame(1000L, new SoftwareRenderBackend(W, H, 1f), true);
            Rec r = walk(v.ui(), RetainPlan.NONE);
            assertEquals(List.of("scroller"), mergedIds(r), "カードと説明文の切り抜きはまとめない");
            assertEquals(1, r.began.size(), "保持層の候補はスクロールするコンテナだけ");
        }
    }

    @Test
    void listOnlyFramesDeriveParentsFromItemKeys() {
        try (StandaloneView v = view("<div id=a style='background:#eee'><div id=b style='background:#f00;height:5px'></div></div>")) {
            List<DisplayItem> items = TestItems.of(v.ui());
            Rec r = new Rec(RetainPlan.NONE);
            ListFrames.walk(items, true, r);
            assertEquals(items.size(), r.items.size());
            assertEquals(r.indexOf("a"), r.parent(r.indexOf("b")));
            assertEquals(0, r.began.size(), "列だけのフレームは保持層の候補を持たない");
        }
    }
}
