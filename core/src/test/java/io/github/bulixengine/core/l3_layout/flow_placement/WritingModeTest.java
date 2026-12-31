package io.github.bulixengine.core.l3_layout.flow_placement;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-307: 縦書きを論理の座標で組む（{@code OrthogonalFlow} が書字方向の根の前後を受け持ち、{@link WritingModeConverter} が物理へ写す。旧 BX-179 の
 * 回転して包む箱・軸を入れ替えたスタイルは無い）。期待値は物理の座標（{@link SpikeView#find} が出口と同じ写しで積む）で、手で求めた数。
 */
class WritingModeTest {
    private static final float EPS = 0.02f;
    private static final String BOX = "<div id=c style='width:20px;height:30px'></div>";

    private static LayoutFragment root(String body) {
        return new SpikeView("<html><body style='margin:0'>" + body + "</body></html>", 800, 600).frame();
    }

    private static float[] at(LayoutFragment r, String id) {
        float[] b = SpikeView.find(r, id);
        assertNotNull(b, id);
        return b;
    }

    private static void rect(float[] expected, float[] actual) {
        assertArrayEquals(expected, actual, EPS);
    }

    /**
     * {@code vertical-rl}: 根の幅（auto）はブロックの寸法（子の物理の幅 20）、高さは行の長さ 100。子の {@code width}・{@code height} は物理の
     * まま（20 × 30）で、ブロックの始め（右）から置く。
     */
    @Test
    void verticalRlRootSizesFromTheBlockExtentAndKeepsPhysicalSizes() {
        LayoutFragment r = root("<div id=r style='writing-mode:vertical-rl;height:100px'>" + BOX + "</div>");
        rect(new float[]{0, 0, 20, 100}, at(r, "r"));
        rect(new float[]{0, 0, 20, 30}, at(r, "c"));
    }

    /** {@code vertical-lr} は左から積み、{@code sideways-lr} は行の左が下（子は下端から）。 */
    @Test
    void verticalLrStacksFromTheLeftAndSidewaysLrStartsAtTheBottom() {
        String two = "<div id=c style='width:20px;height:30px'></div><div id=d style='width:10px;height:30px'></div>";
        LayoutFragment lr = root("<div id=r style='writing-mode:vertical-lr;height:100px'>" + two + "</div>");
        rect(new float[]{0, 0, 30, 100}, at(lr, "r"));
        rect(new float[]{0, 0, 20, 30}, at(lr, "c"));
        rect(new float[]{20, 0, 10, 30}, at(lr, "d"));
        LayoutFragment rl = root("<div id=r style='writing-mode:vertical-rl;height:100px'>" + two + "</div>");
        rect(new float[]{10, 0, 20, 30}, at(rl, "c"));
        rect(new float[]{0, 0, 10, 30}, at(rl, "d"));
        LayoutFragment slr = root("<div id=r style='writing-mode:sideways-lr;height:100px'>" + BOX + "</div>");
        rect(new float[]{0, 70, 20, 30}, at(slr, "c"));
    }

    /**
     * 行の長さ: 指定の高さが無ければ使える寸法（包含ブロックの確定した高さから余白を除いた値、それも無ければビューポートの高さ）へ
     * 縮小して合わせる（fit-content。§7.3）: 中身が短ければ中身の長さ、長ければ使える寸法で折り返す。根の幅が指定されていればブロックの
     * 寸法はその幅で、子はその右端から。
     */
    @Test
    void inlineSizeComesFromTheContainerOrTheViewportAndADefiniteWidthFixesTheBlockSize() {
        assertEquals(30, at(root("<div style='height:80px'><div id=r style='writing-mode:vertical-rl;margin:5px 0'>" + BOX + "</div></div>"), "r")[3], EPS);
        String atom = "<span style='display:inline-block;width:5px;height:50px'></span> ";
        assertEquals(70, at(root("<div style='height:80px'><div id=r style='writing-mode:vertical-rl;margin:5px 0'>" + atom.repeat(2)
                + "</div></div>"), "r")[3], EPS);
        assertEquals(30, at(root("<div id=r style='writing-mode:vertical-rl'>" + BOX + "</div>"), "r")[3], EPS);
        assertEquals(600, at(root("<div id=r style='writing-mode:vertical-rl'>" + atom.repeat(20) + "</div>"), "r")[3], EPS);
        LayoutFragment w = root("<div id=r style='writing-mode:vertical-rl;height:100px;width:50px'>" + BOX + "</div>");
        rect(new float[]{0, 0, 50, 100}, at(w, "r"));
        rect(new float[]{30, 0, 20, 30}, at(w, "c"));
    }

    /**
     * 根の中の位置指定の子はオフセットを物理の辺で読み（{@code top:5px; left:7px}）、その子孫は継いだ {@code vertical-rl} で組む（孫はブロックの
     * 始め＝右から）。旧経路は根の直下の位置指定の部分木を横書きに戻していた。
     */
    @Test
    void absolutelyPositionedChildReadsPhysicalInsetsAndKeepsTheWritingMode() {
        LayoutFragment r = root("<div id=r style='writing-mode:vertical-rl;height:100px;position:relative'>" + BOX
                + "<div id=a style='position:absolute;top:5px;left:7px;width:20px;height:30px'><div id=g style='width:4px;height:9px'></div></div></div>");
        rect(new float[]{7, 5, 20, 30}, at(r, "a"));
        rect(new float[]{23, 5, 4, 9}, at(r, "g"));
    }

    /**
     * 縦書きの中の {@code horizontal-tb}（横書きへ戻す根）: 根は自分の書字方向で組み（40 × 10）、外の縦書きの根の幅はその物理の幅 40。子は
     * 横書きのまま左上から。
     */
    @Test
    void horizontalReturnRootKeepsItsPhysicalSize() {
        LayoutFragment r = root("<div id=r style='writing-mode:vertical-rl;height:100px'><div id=h style='writing-mode:horizontal-tb;width:40px;height:10px'>"
                + "<div id=g style='width:15px;height:5px'></div></div></div>");
        rect(new float[]{0, 0, 40, 100}, at(r, "r"));
        rect(new float[]{0, 0, 40, 10}, at(r, "h"));
        rect(new float[]{0, 0, 15, 5}, at(r, "g"));
    }

    /** 横書きの flex の項目になった縦書きの根の内在の幅は、ブロックの寸法（子の物理の幅 20）。 */
    @Test
    void verticalRootIntrinsicWidthIsItsBlockExtent() {
        LayoutFragment r = root("<div style='display:flex'><div id=r style='writing-mode:vertical-rl;height:100px'>" + BOX + "</div>"
                + "<div id=n style='width:10px;height:10px'></div></div>");
        assertEquals(20, at(r, "r")[2], EPS);
        assertEquals(20, at(r, "n")[0], EPS);
    }

    /** 物理の余白・padding・枠線は物理の辺のまま効く（論理の辺へ読み替えて組み、出口で物理へ戻す）。 */
    @Test
    void physicalEdgesStayOnTheirPhysicalSides() {
        LayoutFragment r = root("<div id=r style='writing-mode:vertical-rl;width:100px;height:100px'>"
                + "<div id=c style='width:20px;height:30px;margin-top:3px;margin-right:5px;padding-right:7px;border-top:2px solid'></div></div>");
        // 物理の右の余白 5 で右端から 5 離れ、上の余白 3 で上から 3 下がる。物理の大きさ: 幅 20 + padding 7、高さ 30 + 枠 2
        rect(new float[]{100 - 5 - 27, 3, 27, 32}, at(r, "c"));
    }

    /**
     * 増分の結果は全再計算と一致する: 子の書字方向を変えて書字方向の根が現れ・消えても、根の書字方向を変えても同じ。無関係な変化では根の箱は
     * 前回と同じ参照。
     */
    @Test
    void writingModeChangesMatchAFullRelayout() {
        SpikeView v = new SpikeView("<html><body style='margin:0'><div id=r style='writing-mode:vertical-rl;height:100px'>"
                + "<div id=a style='width:20px'><div id=g style='width:4px;height:9px'></div></div></div><p id=p>x</p></body></html>", 800, 600);
        LayoutFragment first = v.frame();
        rect(new float[]{16, 0, 4, 9}, at(first, "g"));
        BoxNode r0 = rootBox(v);
        ((HtmlElement) v.byId("p")).updateTextContent("y");
        v.frame();
        assertSame(r0, rootBox(v), "無関係な変化で根の箱を作り直さない");
        ((HtmlElement) v.byId("a")).setAttribute("style", "writing-mode:horizontal-tb;width:20px");
        LayoutFragment inc = v.frame();
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        assertNotEquals(0, find(v.compiler.root(), "a").orthogonal, "横書きへ戻した子は書字方向の根");
        rect(new float[]{0, 0, 4, 9}, at(inc, "g"));
        ((HtmlElement) v.byId("r")).setAttribute("style", "writing-mode:vertical-lr;height:100px");
        inc = v.frame();
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        ((HtmlElement) v.byId("r")).setAttribute("style", "height:100px");
        inc = v.frame();
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        assertEquals(0, rootBox(v).orthogonal, "横書きの文書の中の横書きは根でない");
        rect(new float[]{0, 0, 4, 9}, at(inc, "g"));
    }

    /** 写しの往復: 4 つの写し方で、論理 → 物理 → 論理が元に戻る（容器 200 × 120）。 */
    @Test
    void converterRoundTrips() {
        for (int wm : new int[]{WritingModes.HORIZONTAL, WritingModes.VERTICAL_RL, WritingModes.VERTICAL_LR, WritingModes.SIDEWAYS_RL,
                WritingModes.SIDEWAYS_LR}) {
            float[] p = WritingModeConverter.rect(wm, 10, 20, 30, 40, 200, 120);
            assertEquals(10, WritingModeConverter.logicalX(wm, p[0], p[1], p[2], p[3], 200, 120), EPS, "x " + wm);
            assertEquals(20, WritingModeConverter.logicalY(wm, p[0], p[1], p[2], p[3], 200, 120), EPS, "y " + wm);
            float pw = WritingModeConverter.width(wm, 200, 120), ph = WritingModeConverter.height(wm, 200, 120);
            assertTrue(p[0] >= 0 && p[0] + p[2] <= pw + EPS && p[1] >= 0 && p[1] + p[3] <= ph + EPS, "容器の内側 " + wm);
        }
        rect(new float[]{120 - 20 - 40, 10, 40, 30}, WritingModeConverter.rect(WritingModes.VERTICAL_RL, 10, 20, 30, 40, 200, 120));
        rect(new float[]{20, 200 - 10 - 30, 40, 30}, WritingModeConverter.rect(WritingModes.SIDEWAYS_LR, 10, 20, 30, 40, 200, 120));
    }

    private static BoxNode rootBox(SpikeView v) {
        return find(v.compiler.root(), "r");
    }

    private static BoxNode find(BoxNode b, String id) {
        if (b.node != null && b.pseudo == BoxNode.Pseudo.NONE && id.equals(b.node.getAttribute("id"))) return b;
        for (int i = 0; i < b.children.size(); i++) {
            BoxNode r = find(b.children.get(i), id);
            if (r != null) return r;
        }
        return null;
    }
}
