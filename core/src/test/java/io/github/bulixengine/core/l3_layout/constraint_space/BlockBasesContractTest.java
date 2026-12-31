package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-326 ②: 制約のブロックの寸法の 2 つの入力（% の高さの基準 {@link ConstraintSpace#percentHeightBase} と、直交フローの根・文書の根の使える
 * ブロックの寸法 {@link ConstraintSpace#availableBlockSize}）を、読む子にだけ載せて意味を混ぜない番人。以前は 1 つの欄が両方を兼ね、
 * グリッドは行を決める前の容器の高さの見積もりを直交する項目にだけ「% の基準」として渡していた（{@code BoxGeometry#usesPercentHeight(BoxNode)}
 * が直交フローの根を含む述語だった）。
 */
class BlockBasesContractTest {
    private static SpikeView view(String body) {
        return new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600);
    }

    /** {@code id} の箱の断片（書字方向の根は親の軸の外の断片。中へ潜らない）。 */
    private static LayoutFragment outer(LayoutFragment f, String id) {
        if (f.box != null && id.equals(f.box.node.getAttribute("id"))) return f;
        LayoutFragment[] hit = {null};
        if (f.flow != null) f.flow.forEach((c, x, y) -> { if (hit[0] == null) hit[0] = outer(c, id); });
        if (hit[0] == null && f.lines != null) {
            for (LineFragment l : f.lines) for (PlacedFragment a : l.atoms()) if (hit[0] == null) hit[0] = outer(a.frag(), id);
        }
        if (hit[0] == null && f.oof != null) for (PlacedFragment p : f.oof) if (hit[0] == null) hit[0] = outer(p.frag(), id);
        return hit[0];
    }

    private static LayoutFragment frag(LayoutFragment root, String id) {
        LayoutFragment f = outer(root, id);
        assertNotNull(f, id);
        return f;
    }

    private static float[] box(LayoutFragment root, String id) {
        float[] b = SpikeView.find(root, id);
        assertNotNull(b, id);
        return b;
    }

    @Test
    void eachBaseOnlyReachesChildrenThatReadIt() {
        LayoutFragment root = view("<div style='height:200px'>"
                + "<div id=a>plain</div>"
                + "<div id=b style='height:50%'></div>"
                + "<div id=c style='writing-mode:vertical-rl'>orthogonal</div>"
                + "<div id=d style='writing-mode:vertical-rl;position:relative;top:10%'>both</div>"
                + "<div id=e style='position:relative;top:10%'>relative</div></div>").frame();
        ConstraintSpace a = frag(root, "a").space, b = frag(root, "b").space, c = frag(root, "c").space;
        ConstraintSpace d = frag(root, "d").space, e = frag(root, "e").space;
        assertTrue(a.blockBasesAre(Float.NaN, Float.NaN), "% も直交もない子にはどちらも載らない: " + a);
        assertTrue(b.blockBasesAre(200, Float.NaN), "% の高さの子には % の基準だけ: " + b);
        assertTrue(c.blockBasesAre(Float.NaN, 200), "直交フローの根には使える寸法だけ: " + c);
        assertTrue(d.blockBasesAre(200, 200), "相対位置の % を持つ直交フローの根には両方: " + d);
        assertTrue(e.blockBasesAre(200, Float.NaN), "相対位置の % の top は % の基準: " + e);
    }

    @Test
    void orthogonalRootLineLengthComesFromTheAvailableBlockSize() {
        String words = "word ".repeat(80);
        LayoutFragment root = view("<div style='height:200px'><div id=c style='writing-mode:vertical-rl'>" + words + "</div></div>").frame();
        assertEquals(200, box(root, "c")[3], 0.02f, "行の長さは包含ブロックの確定した高さ（CSS Writing Modes 4 §7.3）");
        // 包含ブロックの高さが不定なら初期包含ブロック
        LayoutFragment free = view("<div><div id=c style='writing-mode:vertical-rl'>" + words + "</div></div>").frame();
        assertEquals(600, box(free, "c")[3], 0.02f);
    }

    @Test
    void gridSizesRowsWithTheContainerEstimateOnlyForOrthogonalItems() {
        // 行を決める間、% の高さの基準は不定（領域の高さが項目に依る。CSS Grid 2 §6.6）。直交する項目の使える寸法だけは容器の高さで
        // 見積もり（§12.1）、根の行の長さの % もそれで解く（CSS Writing Modes 4 §7.3.1）。決まった行で測り直す
        String grid = "<div style='display:grid;height:200px;width:300px;align-content:start;grid-template-rows:auto auto'>";
        LayoutFragment root = view(grid + "<div id=c style='writing-mode:vertical-rl;height:50%;font:16px/1 monospace'>ab</div>"
                + "<div id=d style='height:10px'></div></div>").frame();
        float row = box(root, "d")[1]; // 2 行目の始まり＝1 行目の高さ
        assertEquals(100, row, 0.02f, "直交する項目の行の長さは容器の高さの見積もりの 50%");
        assertEquals(50, box(root, "c")[3], 0.02f, "決まった行の高さで測り直した 50%");
        LayoutFragment flat = view(grid + "<div id=c style='height:50%;font:16px/1 monospace'>ab</div>"
                + "<div id=d style='height:10px'></div></div>").frame();
        assertEquals(16, box(flat, "d")[1], 0.02f, "% の高さの項目は行を決める間 auto（容器の高さを借りない）");
        assertEquals(8, box(flat, "c")[3], 0.02f);
    }

    @Test
    void documentRootReadsTheInitialContainingBlockAsItsAvailableSize() {
        SpikeView v = new SpikeView("<html style='height:50%'><body style='margin:0'>"
                + "<div id=f style='position:absolute;bottom:0;height:10px;width:10px'></div></body></html>", 800, 600);
        LayoutFragment root = v.frame();
        assertTrue(root.space.blockBasesAre(600, 600), "文書の根の制約: " + root.space);
        assertEquals(590, box(root, "f")[1], 0.02f, "流れの外の箱の包含ブロックは初期包含ブロック");
    }

    @Test
    void parentHeightChangeKeepsChildrenThatDoNotReadItCached() {
        SpikeView v = view("<div id=p style='height:200px'><div id=a>plain</div><div id=b style='height:50%'></div></div>");
        LayoutFragment before = frag(v.frame(), "a");
        ((HtmlElement) v.byId("p")).setAttribute("style", "height:300px");
        LayoutFragment root = v.frame();
        assertSame(before, frag(root, "a"), "親の高さを読まない子は記憶に当たる");
        assertEquals(150, box(root, "b")[3], 0.02f);
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(root));
    }
}
