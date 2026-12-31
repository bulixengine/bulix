package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxRole;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 共通のサイジング核（{@link BoxSizing}）・内在サイズの文脈（{@link MinMaxContext}）・箱の役割（{@link BoxRole}）の BX-320 の振る舞い。
 *
 * <ul>
 *   <li>flex・グリッド・表の容器は、ブロックの容器と同じ式で幅・余白・高さを決める（以前は写しごとに違い、flex・グリッドは
 *       {@code aspect-ratio} を、flex・グリッド・表は rtl の決まりすぎた余白を無視した）。</li>
 *   <li>確定した高さの容器の中の縦書きの根（直交フローの根）は、縮小して合わせる箱（インラインブロック・float・位置指定）でも、ブロックの
 *       箱と同じ行の長さで幅を決める（以前は内在サイズが文脈を持たずビューポートの高さで測り、整形した行の長さと食い違った）。</li>
 * </ul>
 */
class CommonSizingCoreTest {
    private static final float EPS = 0.01f;
    private static final String TEXT = "alpha beta gamma delta epsilon zeta eta theta iota kappa lambda mu nu xi omicron pi rho sigma";

    private static float[] at(LayoutFragment root, String id) {
        float[] r = SpikeView.find(root, id);
        assertNotNull(r, id + " が無い");
        return r;
    }

    // ---- 1. どの容器も同じ式（共通のサイジング核）

    @Test
    void flexGridAndTableContainersDropTheLeftMarginWhenOverConstrainedInRtl() {
        String box = "width:100px;margin-left:10px;margin-right:10px;height:20px";
        SpikeView v = new SpikeView("<style>body{margin:0}</style><div style='direction:rtl;width:300px'>"
                + "<div id=b style='" + box + "'></div><div id=f style='display:flex;" + box + "'></div>"
                + "<div id=g style='display:grid;" + box + "'></div><div id=t style='display:table;" + box + "'></div></div>", 400, 300);
        LayoutFragment f = v.frame();
        assertEquals(190, at(f, "b")[0], EPS, "ブロック: 右の余白を残して右に寄せる（CSS 2.2 §10.3.3）");
        for (String id : new String[]{"f", "g", "t"}) assertEquals(190, at(f, id)[0], EPS, id + " もブロックと同じ");
    }

    @Test
    void flexAndGridContainersHonourAspectRatioLikeBlocks() {
        SpikeView v = new SpikeView("<style>body{margin:0} div{aspect-ratio:2}</style>"
                + "<div id=b style='width:200px'></div><div id=f style='display:flex;width:200px'></div>"
                + "<div id=g style='display:grid;width:200px'></div>"
                + "<div id=bh style='height:50px'></div><div id=fh style='display:flex;height:50px'></div>"
                + "<div id=gh style='display:grid;height:50px'></div>", 400, 600);
        LayoutFragment f = v.frame();
        for (String id : new String[]{"b", "f", "g"}) assertEquals(100, at(f, id)[3], EPS, id + ": 幅から比で移した高さ");
        for (String id : new String[]{"bh", "fh", "gh"}) assertEquals(100, at(f, id)[2], EPS, id + ": 確定した高さから比で移した幅");
    }

    @Test
    void aspectRatioFlexContainerGrowsWithTallerContent() {
        SpikeView v = new SpikeView("<style>body{margin:0}</style><div id=f style='display:flex;width:200px;aspect-ratio:4'>"
                + "<div style='height:120px;width:10px'></div></div>", 400, 600);
        assertEquals(120, at(v.frame(), "f")[3], EPS, "比の高さは下限で、中身がそれより高ければ伸びる（自動の最小サイズ）");
    }

    // ---- 2. 内在サイズの文脈（直交フローの根の使えるブロック寸法）

    /** 縦書きの根を {@code display}（ほか）を替えて高さ 100px の容器に置いた文書。 */
    private static String verticalIn(String rootStyle) {
        return "<style>body{margin:0;font-size:16px}</style><div id=c style='height:100px;position:relative'>"
                + "<div id=v style='writing-mode:vertical-rl;" + rootStyle + "'>" + TEXT + "</div></div>";
    }

    @Test
    void shrinkToFitVerticalRootsUseTheContainingBlocksHeightForTheirLines() {
        float block = at(new SpikeView(verticalIn(""), 600, 400).frame(), "v")[2];
        assertTrue(block > 0, "ブロックの縦書きの根は行の長さ 100px で行を積んだ幅");
        for (String style : new String[]{"display:inline-block", "float:left", "position:absolute"}) {
            float w = at(new SpikeView(verticalIn(style), 600, 400).frame(), "v")[2];
            assertEquals(block, w, EPS, style + ": 縮小して合わせた幅もブロックと同じ行の長さで測る（ビューポートの高さで測らない）");
        }
    }

    @Test
    void changingTheContainersHeightResizesTheShrinkToFitVerticalRootLikeAFreshLayout() {
        SpikeView v = new SpikeView(verticalIn("display:inline-block"), 600, 400);
        float before = at(v.frame(), "v")[2];
        ((HtmlElement) v.byId("c")).setAttribute("style", "height:200px;position:relative");
        LayoutFragment inc = v.frame();
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc), "内在サイズの記憶は文脈（容器の高さ）を鍵に引く");
        assertTrue(at(inc, "v")[2] < before, "行が長くなった分だけ列が減って狭くなる");
    }

    @Test
    void theKeyIsDecidedByTheBoxsOwnDeclarationsNotBySubtreeFacts() {
        String vertical = "<span style='display:inline-block;writing-mode:vertical-rl'>x</span>";
        SpikeView v = new SpikeView("<div id=h>" + TEXT + "</div><div id=o>" + vertical + "</div><div id=p style='height:50%'>" + vertical
                + "</div><div id=q style='height:50%'>" + TEXT + "</div>", 400, 300);
        v.frame();
        BoxNode h = find(v.boxRoot(), "h"), o = find(v.boxRoot(), "o"), p = find(v.boxRoot(), "p"), q = find(v.boxRoot(), "q");
        MinMaxContext ctx = MinMaxContext.of(100, 50);
        assertSame(MinMaxContext.NONE, ctx.forBox(h, 0), "高さが auto の箱は文脈を捨てて記憶を共有する");
        // BX-326 ②: 直交フローの根を含む部分木でも、子へ渡す文脈は自分の確定した高さだけで決まる（MinMaxContext#forChildren）。使える
        // ブロック寸法を読むのは自分の高さが % のときだけ
        assertSame(MinMaxContext.NONE, ctx.forBox(o, 0), "高さが auto の箱は文脈を読まない");
        assertEquals(MinMaxContext.of(100), ctx.forBox(p, 0), "高さが % の箱は使えるブロック寸法を鍵に持つ（確定したブロック寸法は捨てる）");
        // BX-330 ③: 部分木に直交フローの根があるかの印（子から親へ伝える述語）で鍵を粗くしない。決めるのは箱自身の宣言だけ
        assertEquals(MinMaxContext.of(100), ctx.forBox(q, 0), "横書きだけの部分木でも、高さが % の箱は自分の宣言で鍵を決める");
        assertSame(MinMaxContext.NONE, MinMaxContext.of(Float.NaN, Float.NaN));
    }

    @Test
    void percentHeightsInsideADefiniteHeightResolveForIntrinsicSizes() {
        // BX-330 ③ の前は、部分木に直交フローの根が無い箱は子へ文脈を渡さず（forChildren が NONE）、確定した高さの縮小して合わせる箱の
        // 中の % の高さの置換要素が比で幅を移さなかった（WPT css-sizing/intrinsic-percent-replaced-001 ほか 8 本）
        SpikeView v = new SpikeView("<style>body{margin:0} canvas{height:100%;display:block}</style>"
                + "<div id=f style='float:left;height:100px'><canvas id=c width=10 height=10></canvas></div>"
                + "<div style='display:flex;flex-direction:column'><div id=i style='width:max-content;height:80px'><div></div>"
                + "<canvas width=40 height=40></canvas></div></div>", 400, 300);
        LayoutFragment f = v.frame();
        assertEquals(100, at(f, "f")[2], EPS, "float の幅は canvas の % の高さを比で移した幅");
        assertEquals(80, at(f, "i")[2], EPS, "max-content の flex の項目も同じ");
        ((HtmlElement) v.byId("f")).setAttribute("style", "float:left;height:60px");
        LayoutFragment inc = v.frame();
        assertEquals(60, at(inc, "f")[2], EPS, "容器の高さが変われば内在サイズの記憶は外れる");
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc), "増分は最初から組んだ形と同じ");
    }

    // ---- 3. 箱の役割（レイアウトは DOM の木を読まない）

    @Test
    void boxesCarryTheirDomRoleAndGeneratedBoxesHaveNone() {
        SpikeView v = new SpikeView("<style>legend::before{content:'x';display:block}</style>"
                + "<fieldset id=fs><legend id=lg>L</legend>a<br>b<wbr>c</fieldset>", 400, 300);
        v.frame();
        assertEquals(BoxRole.DOCUMENT, v.boxRoot().role);
        List<BoxNode> all = new ArrayList<>();
        collect(v.boxRoot(), all);
        BoxNode html = null;
        for (BoxNode b : all) if ("html".equals(b.node.tag) && !b.generated()) html = b;
        assertNotNull(html);
        assertEquals(BoxRole.ROOT, html.role);
        assertEquals(ElementRole.FIELDSET, find(v.boxRoot(), "fs").def.role());
        BoxNode lg = find(v.boxRoot(), "lg");
        assertEquals(ElementRole.LEGEND, lg.def.role());
        assertEquals(BoxRole.NONE, lg.pseudoChild(BoxNode.Pseudo.BEFORE).role, "疑似要素の箱は持ち主の役割を継がない");
        assertEquals(ElementRole.NONE, lg.pseudoChild(BoxNode.Pseudo.BEFORE).def.role(), "疑似要素の箱は持ち主の定義を継がない");
        int br = 0, wbr = 0;
        for (BoxNode b : all) {
            if (b.def.role() == ElementRole.BR) br++;
            if (b.def.role() == ElementRole.WBR) wbr++;
            if (b.kind == io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind.TEXT) {
                assertEquals(BoxRole.NONE, b.role);
                assertEquals(ElementRole.TEXT, b.def.role());
            }
        }
        assertEquals(1, br);
        assertEquals(1, wbr);
    }

    private static BoxNode find(BoxNode root, String id) {
        List<BoxNode> all = new ArrayList<>();
        collect(root, all);
        for (BoxNode b : all) if (!b.generated() && b.node != null && id.equals(b.node.getAttribute("id"))) return b;
        throw new AssertionError(id + " の箱が無い");
    }

    private static void collect(BoxNode b, List<BoxNode> out) {
        out.add(b);
        for (int i = 0, n = b.flow.size(); i < n; i++) collect(b.flow.get(i), out);
    }
}
