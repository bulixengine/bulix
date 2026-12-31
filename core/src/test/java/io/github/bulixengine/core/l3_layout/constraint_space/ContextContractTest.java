package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * BX-326 ③: 書字方向の文脈（{@code WritingRoots.writingRoot}）と匿名の表の箱の文脈を、増分更新と作り直しで一致させる番人。
 * 親の書字方向・表示型を途中で変えても、子孫の根の印・匿名箱の流れが前回の木に引きずられない。
 */
class ContextContractTest {
    private static void assertIncrementalMatchesScratch(String head, String body, String id, String attr, String value) {
        SpikeView v = new SpikeView("<html><head>" + head + "</head><body style='margin:0'>" + body + "</body></html>", 800, 600);
        v.frame();
        ((HtmlElement) v.byId(id)).setAttribute(attr, value);
        List<String> inc = SpikeView.dump(v.frame());
        assertEquals(SpikeView.dump(v.scratch()), inc, "増分の結果が作り直しと一致する（" + id + " " + attr + "=" + value + "）");
    }

    private static void assertSequence(String body, String id, String attr, String... values) {
        SpikeView v = new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600);
        v.frame();
        for (String value : values) {
            ((HtmlElement) v.byId(id)).setAttribute(attr, value);
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(v.frame()), id + " " + attr + "=" + value);
        }
    }

    @Test
    void childWritingModeFollowsParentFlowChange() {
        assertSequence("<div id=p style='writing-mode:vertical-rl;width:300px;height:200px'>"
                + "<div id=c style='writing-mode:vertical-rl;width:50px;height:80px'>x</div></div>",
                "p", "style", "writing-mode:horizontal-tb;width:300px;height:200px",
                "writing-mode:vertical-rl;width:300px;height:200px", "writing-mode:vertical-lr;width:300px;height:200px");
    }

    @Test
    void childOfFlexParentFollowsDisplayChange() {
        assertSequence("<div id=p style='display:flex;writing-mode:vertical-rl;width:300px;height:200px'>"
                + "<div style='writing-mode:horizontal-tb;width:50px'>abc def</div></div>",
                "p", "style", "display:block;writing-mode:vertical-rl;width:300px;height:200px",
                "display:grid;writing-mode:vertical-rl;width:300px;height:200px",
                "display:flex;writing-mode:horizontal-tb;width:300px;height:200px");
    }

    @Test
    void absoluteChildInVerticalParentFollowsParentMode() {
        assertSequence("<div id=p style='position:relative;width:300px;height:200px'>"
                + "<div style='position:absolute;writing-mode:vertical-rl;inset-inline-start:10px;top:5px'>abc</div></div>",
                "p", "style", "position:relative;writing-mode:vertical-rl;width:300px;height:200px",
                "position:relative;writing-mode:horizontal-tb;width:300px;height:200px");
    }

    @Test
    void anonymousTableBoxesFollowTheirTableContext() {
        String body = "<div id=t style='display:table;width:200px'><span>one</span><div style='display:table-cell'>two</div></div>";
        assertSequence(body, "t", "style", "display:table;width:200px;writing-mode:vertical-rl;height:150px",
                "display:table;width:200px;writing-mode:horizontal-tb", "display:inline-table;width:120px");
    }

    @Test
    void anonymousTableBoxesInsideVerticalFlow() {
        assertSequence("<div id=p style='writing-mode:vertical-rl;height:200px'><div style='display:table-row'>"
                + "<div style='display:table-cell'>a</div></div><span>stray</span></div>",
                "p", "style", "writing-mode:horizontal-tb;height:200px", "writing-mode:vertical-lr;height:200px");
    }

    // ---- % の高さの基準（ConstraintSpace#percentHeightBase）の読み手が、流れの違いを越えても同じ意味で読む

    private static float[] box(String body, String id) {
        float[] b = SpikeView.find(new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame(), id);
        org.junit.jupiter.api.Assertions.assertNotNull(b, id);
        return b;
    }

    @Test
    void percentHeightInsideOrthogonalRootResolvesAgainstTheRootsHeight() {
        float[] c = box("<div style='height:200px'><div style='writing-mode:vertical-rl;height:100%'>"
                + "<div id=c style='height:50%;width:10px'></div></div></div>", "c");
        assertEquals(100, c[3], 0.02f);
    }

    @Test
    void percentWidthInVerticalFlowResolvesAgainstTheContainingBlockWidth() {
        float[] c = box("<div style='writing-mode:vertical-rl;width:300px;height:200px'><div id=c style='width:50%;height:10px'></div></div>", "c");
        assertEquals(150, c[2], 0.02f);
    }

    @Test
    void relativeOffsetPercentUsesTheContainingBlockHeight() {
        float[] c = box("<div style='height:200px'><div id=c style='position:relative;top:10%;height:20px'></div></div>", "c");
        assertEquals(20, c[1], 0.02f);
    }

    @Test
    void percentHeightTableInsideDefiniteHeightParent() {
        float[] t = box("<div style='height:200px'><table id=t style='height:50%'><tr><td>a</td></tr></table></div>", "t");
        assertEquals(100, t[3], 0.02f);
    }

    @Test
    void percentHeightGridItemFollowsItsAreaHeight() {
        float[] c = box("<div style='display:grid;grid-template-rows:80px;width:200px'><div id=c style='height:50%'></div></div>", "c");
        assertEquals(40, c[3], 0.02f);
    }

    // ---- 表が行の高さへ伸ばしたセル（TableFlow#stretched）: 制約は整形したときのまま、手を加えた印で鍵を分ける

    private static LayoutFragment fragment(LayoutFragment f, String id) {
        f = WritingModeConverter.content(f);
        if (f.box != null && id.equals(f.box.node.getAttribute("id"))) return f;
        LayoutFragment[] hit = {null};
        if (f.flow != null) f.flow.forEach((c, x, y) -> { if (hit[0] == null) hit[0] = fragment(c, id); });
        if (hit[0] == null && f.lines != null) {
            for (LineFragment l : f.lines) for (PlacedFragment a : l.atoms()) if (hit[0] == null) hit[0] = fragment(a.frag(), id);
        }
        if (hit[0] == null && f.oof != null) for (PlacedFragment p : f.oof) if (hit[0] == null) hit[0] = fragment(p.frag(), id);
        return hit[0];
    }

    @Test
    void stretchedCellKeepsItsLayoutConstraint() {
        String body = "<table style='border-spacing:0'><tr><td id=a style='padding:0;vertical-align:middle'>a</td>"
                + "<td id=b style='padding:0;height:80px'>b</td></tr></table>";
        SpikeView v = new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600);
        LayoutFragment a = fragment(v.frame(), "a");
        org.junit.jupiter.api.Assertions.assertNotNull(a);
        assertEquals(80, a.height, 0.02f, "行の高さへ伸ばした");
        org.junit.jupiter.api.Assertions.assertTrue(Float.isNaN(a.space.fixedHeight), "高さを決めて整形したわけではない: " + a.space);
        org.junit.jupiter.api.Assertions.assertTrue(a.space.adjusted(), "手を加えた断片の印: " + a.space);
        // 伸ばす量が変わっても、伸ばした断片を整形の結果として使い回さない
        assertSequence(body, "b", "style", "padding:0;height:40px", "padding:0;height:120px", "padding:0");
    }

    @Test
    void percentHeightInsideFloatAvoidingBoxUsesParentHeight() {
        float[] c = box("<div style='height:200px'><div style='float:left;width:50px;height:50px'></div>"
                + "<div style='overflow:hidden'><div id=c style='height:25%'></div></div></div>", "c");
        // 中身の高さが定まらない箱の中の % は auto 扱い（0）。親の 200 を借りない
        assertEquals(0, c[3], 0.02f);
    }
}
