package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * 枠線を重ねる表の帯の辺（{@link TableBorderBand}。BX-355）: 1 行の変更で選び直すのは、その帯と、端の行が変わった隣の帯だけ。鍵の値のどれが変わっても
 * 選び直す。絵が作り直しと同じになることは {@code CollapsedBorderReuseTest} が見る。
 */
class TableBorderBandTest {
    private static final int ROWS = 200; // 箱の塊（32 行）が 7 つ

    private static SpikeView table() {
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:0;font:12px monospace} table{border-collapse:collapse} td{border:1px solid #888;padding:1px}"
                + " .on{color:#f00} .thick{border:5px solid #00f}</style></head><body><table id=t><colgroup id=cg><col id=co><col></colgroup><tbody id=tb>");
        for (int i = 0; i < ROWS; i++) sb.append("<tr id=r").append(i).append("><td id=c").append(i).append(">row</td><td>x</td></tr>");
        return new SpikeView(sb.append("</tbody></table></body></html>").toString(), 600, 400);
    }

    private static LayoutFragment find(LayoutFragment f, String id) {
        if (f.box != null && f.box.node instanceof HtmlElement e && id.equals(e.getAttribute("id"))) return f;
        if (f.flow == null) return null;
        LayoutFragment[] hit = new LayoutFragment[1];
        f.flow.forEach((c, x, y) -> { if (hit[0] == null) hit[0] = find(c, id); });
        return hit[0];
    }

    private static TableBorderBand[] bands(LayoutFragment root) {
        LayoutFragment t = find(root, "t");
        if (!(t.flow.chunks[0].facts instanceof TableBorderPaint)) t = t.flow.chunks[0].frags[0]; // 縦書きの根は、親の軸へ写した断片が包む（OrthogonalFlow）
        return ((TableBorderPaint) t.flow.chunks[0].facts).bands;
    }

    /** {@code change} で選び直した帯の番号。 */
    private static List<Integer> rebuilt(Consumer<SpikeView> change) {
        return rebuilt("", change);
    }

    private static List<Integer> rebuilt(String tableStyle, Consumer<SpikeView> change) {
        SpikeView v = table();
        ((HtmlElement) v.byId("t")).setAttribute("style", tableStyle);
        TableBorderBand[] before = bands(v.frame());
        change.accept(v);
        TableBorderBand[] after = bands(v.frame());
        assertEquals(before.length, after.length, "帯の数");
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < after.length; i++) if (before[i] != after[i]) out.add(i);
        return out;
    }

    private static Consumer<SpikeView> style(String id, String style) {
        return v -> ((HtmlElement) v.byId(id)).setAttribute("style", style);
    }

    @Test
    void aRowChangeResolvesOnlyItsBandAndTheTouchingNeighbors() {
        assertEquals(List.of(), rebuilt(v -> { }), "変更なし");
        assertEquals(List.of(3), rebuilt(v -> v.byId("c100").setTextContent("other")), "帯の中のセルの文字");
        assertEquals(List.of(3), rebuilt(style("c100", "border:5px solid #00f;height:40px")), "帯の中のセルの枠線");
        assertEquals(List.of(2, 3), rebuilt(style("r96", "border:5px solid #00f;height:40px")), "帯の最初の行の枠線は、上の帯の下の端も決める");
        assertEquals(List.of(2, 3), rebuilt("writing-mode:vertical-rl;direction:rtl", style("r96", "border:5px solid #00f")), "縦書きの表も同じ");
        assertEquals(List.of(3, 4), rebuilt(style("r127", "border:5px solid #00f;height:40px")), "帯の最後の行の枠線は、下の帯の上の端も決める");
    }

    @Test
    void tableWideValuesResolveEveryBand() {
        List<Integer> all = List.of(0, 1, 2, 3, 4, 5, 6);
        for (String id : List.of("t", "tb", "co", "cg")) assertEquals(all, rebuilt(style(id, "border:5px solid #00f")), id);
        assertEquals(all, rebuilt(style("t", "direction:rtl")), "direction");
        assertEquals(all, rebuilt(style("t", "writing-mode:vertical-rl")), "組む軸");
        assertEquals(all, rebuilt(v -> v.byId("r100").appendChild(HtmlElement.create("td"))), "列の数");
    }

    /** 同じスタイルを共有する列グループの境が動いただけでも、表の全体の値は別の物になる。 */
    @Test
    void theFrameSeesTheColumnGroupBoundary() {
        SpikeView v = new SpikeView("<html><head><style>table{border-collapse:collapse} colgroup{border:2px solid}</style></head><body><table id=t>"
                + "<colgroup id=a><col><col></colgroup><colgroup id=b><col></colgroup><tr><td>1</td><td>2</td><td>3</td></tr></table></body></html>", 300, 200);
        TableBorderBand before = bands(v.frame())[0];
        assertSame(before.frame, bands(v.frame())[0].frame);
        HtmlElement a = (HtmlElement) v.byId("a"), b = (HtmlElement) v.byId("b");
        b.insertBefore(a.children().getLast(), b.children().getFirst());
        TableBorderBand after = bands(v.frame())[0];
        assertNotSame(before.frame, after.frame);
        assertEquals(0f, after.width(after.v(0, 2)), "中の線は 2 本目から 1 本目へ移る");
        assertEquals(2f, after.width(after.v(0, 1)));
    }
}
