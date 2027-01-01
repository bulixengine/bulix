package io.github.bulixengine.core.l3_layout.absolute_position;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 子の断片の未解決の位置指定を親へ一度だけ渡す契約（決定 DD・BX-332）: 流れの外の箱（{@code absolute}・{@code fixed}）は、間に
 * 原子的インライン（{@code inline-block}・{@code inline-flex}・{@code inline-grid}）・flex・grid・表・段組のどれがあっても、正しい包含ブロックの
 * {@link LayoutFragment#oof} にちょうど 1 度だけ置かれる。
 *
 * <p>以前は行に置いた原子の断片の {@code pending}（中の流れの外の箱の静的位置）を行の持ち主へ渡しておらず、静的な原子の中の流れの外の箱が
 * どの包含ブロックにも置かれず消えていた（経路を作る前の消失で {@code routeMisses} にも表れない）。</p>
 */
class OofThroughAtomTest {
    private static final String HEAD = "<html><head><style>html,body{margin:0}body{font-size:16px;line-height:20px}</style></head><body>";
    private static final String ABS = "width:40px;height:40px;background:#00f;left:10px;top:10px;";

    /** 置いた流れの外の箱 1 つ: 箱の id、置いた包含ブロックの id（文書の根・匿名なら空）、包含ブロックの border-box 基準の位置。 */
    private record Placed(String id, String cb, float x, float y) { }

    private static List<Placed> placed(LayoutFragment root) {
        List<Placed> out = new ArrayList<>();
        walk(root, out);
        return out;
    }

    private static void walk(LayoutFragment f, List<Placed> out) {
        if (f.oof != null) {
            for (PlacedFragment p : f.oof) {
                out.add(new Placed(id(p.frag()), id(f), p.x(), p.y()));
                walk(p.frag(), out);
            }
        }
        if (f.lines != null) for (LineFragment l : f.lines) for (PlacedFragment a : l.atoms()) walk(a.frag(), out);
        if (f.flow != null) for (FlowChunk c : f.flow.chunks) for (LayoutFragment ch : c.frags) walk(ch, out);
    }

    private static String id(LayoutFragment f) {
        if (f.box == null || !(f.box.node instanceof HtmlElement e)) return "";
        String id = e.getAttribute("id");
        return id == null ? "" : id;
    }

    private static List<Placed> layout(String body) {
        return placed(new SpikeView(HEAD + body + "</body></html>", 160, 120).frame());
    }

    private static Placed only(List<Placed> all, String id) {
        List<Placed> hits = all.stream().filter(p -> p.id.equals(id)).toList();
        assertEquals(1, hits.size(), id + " を置いた回数: " + all);
        return hits.get(0);
    }

    // ---- §1.1 の 6 通り（原子 3 種 × absolute / fixed） ----

    @Test
    void anAbsoluteBoxInAStaticInlineBlockReachesTheRelativeAncestor() {
        for (String kind : new String[]{"inline-block", "inline-flex", "inline-grid"}) {
            Placed p = only(layout("<div id=cb style='position:relative;width:80px;height:80px'><div style='display:" + kind
                    + ";width:80px;height:80px'><div id=a style='position:absolute;" + ABS + "'></div></div></div>"), "a");
            assertEquals("cb", p.cb, kind);
            assertEquals(10, p.x, 0.01, kind);
            assertEquals(10, p.y, 0.01, kind);
        }
    }

    @Test
    void aFixedBoxInAStaticInlineBlockReachesTheDocument() {
        for (String kind : new String[]{"inline-block", "inline-flex", "inline-grid"}) {
            List<Placed> all = layout("<div style='width:80px;height:80px'><div style='display:" + kind
                    + ";width:80px;height:80px'><div id=a style='position:fixed;" + ABS + "'></div></div></div>");
            Placed p = only(all, "a");
            assertEquals(10, p.x, 0.01, kind);
            assertEquals(10, p.y, 0.01, kind);
        }
    }

    /** 不透明度は包含ブロックを作らないので、届く先は同じ（効果の受け渡しは BX-313C）。 */
    @Test
    void theOpacityOfTheAtomDoesNotChangeTheContainingBlock() {
        Placed p = only(layout("<div id=cb style='position:relative'><span style='display:inline-block;opacity:.5;width:80px;height:80px'>"
                + "<div id=a style='position:absolute;" + ABS + "'></div></span></div>"), "a");
        assertEquals("cb", p.cb);
    }

    // ---- 静的位置・文書の順・混在 ----

    /** inset が auto の箱は静的位置（原子の中の流れの位置）に置く: 行の中の原子の位置と原子の内容ボックスの位置を一度ずつ足す。 */
    @Test
    void theStaticPositionAddsTheAtomPositionOnce() {
        Placed p = only(layout("<div id=cb style='position:relative;padding:3px'>"
                + "<span style='display:inline-block;width:30px;height:20px'></span>"
                + "<span style='display:inline-block;margin-left:5px;border:2px solid;padding:4px;width:50px;height:50px'>"
                + "<div id=a style='position:absolute;width:10px;height:10px'></div></span></div>"), "a");
        assertEquals("cb", p.cb);
        // 包含ブロックの border-box の左 3（padding）＋ 1 つ目の原子 30 ＋ 左の余白 5 ＋ 枠線 2 ＋ padding 4
        assertEquals(44, p.x, 0.01);
        // 縦は原子の上端（行の中でベースラインに揃えた位置）＋ 枠線 2 ＋ padding 4。行の上端は包含ブロックの padding 3
        float atomTop = p.y - 6;
        assertEquals(true, atomTop >= 3 - 0.01, "原子は行の中: " + p);
    }

    /** 直接の流れの外の子と原子の中の子が混ざっても、文書の順に一度ずつ届く。 */
    @Test
    void directAndNestedOutOfFlowBoxesArriveOnceInDocumentOrder() {
        List<Placed> all = layout("<div id=cb style='position:relative'>x<span id=d1 style='position:absolute'></span>"
                + "<span style='display:inline-block'><span id=n1 style='position:absolute'></span><span id=n2 style='position:absolute'></span></span>"
                + "<span id=d2 style='position:absolute'></span>y<span style='display:inline-flex'><i id=n3 style='position:absolute'></i></span></div>");
        List<String> order = all.stream().filter(p -> p.cb.equals("cb")).map(Placed::id).toList();
        assertEquals(List.of("d1", "n1", "n2", "d2", "n3"), order);
    }

    /** 折り返した 2 行目の原子の中の箱は、2 行目の位置から（行の上端に揃えた原子なので 1 行目の高さは 20）。 */
    @Test
    void anAtomOnTheSecondLineGivesTheSecondLinePosition() {
        Placed p = only(layout("<div id=cb style='position:relative;width:100px'><span style='display:inline-block;vertical-align:top;width:80px;height:20px'></span>"
                + "<span style='display:inline-block;vertical-align:top;width:80px;height:30px'><i id=a style='position:absolute;width:5px;height:5px'></i></span></div>"), "a");
        assertEquals(0, p.x, 0.01);
        assertEquals(20, p.y, 0.01, "2 行目の上端（1 行目の高さ 20）");
    }

    /** 右から左の行でも原子の並べ替えた後の位置。 */
    @Test
    void anAtomInARightToLeftLineGivesTheReorderedPosition() {
        Placed p = only(layout("<div id=cb style='position:relative;width:100px;direction:rtl'>"
                + "<span style='display:inline-block;width:30px;height:20px'></span>"
                + "<span style='display:inline-block;width:20px;height:20px'><i id=a style='position:absolute;width:5px;height:5px'></i></span></div>"), "a");
        // 右から: 1 つ目 70..100、2 つ目 50..70。中の静的位置は 2 つ目の左端（中の行も右から左なので内容の右端寄りでも、箱の左上は原子の範囲）
        assertEquals(true, p.x >= 50 - 0.01 && p.x <= 70 + 0.01, "並べ替えた原子の範囲: " + p);
    }

    /** 相対配置の原子は自分が包含ブロック: 中の absolute は原子が置き、親へは渡さない（二重に置かない）。 */
    @Test
    void aRelativeAtomPlacesItsOwnAbsoluteBox() {
        Placed p = only(layout("<div id=cb style='position:relative'><span id=at style='display:inline-block;position:relative;width:50px;height:50px'>"
                + "<i id=a style='position:absolute;left:1px;top:2px;width:5px;height:5px'></i></span></div>"), "a");
        assertEquals("at", p.cb);
        assertEquals(1, p.x, 0.01);
        assertEquals(2, p.y, 0.01);
    }

    /** 原子が包含ブロックでも、中の fixed は上へ渡す（原子の中の流れの外の箱が上へ渡した分）。 */
    @Test
    void aFixedBoxEscapesARelativeAtom() {
        List<Placed> all = layout("<div style='padding:7px'><span id=at style='display:inline-block;position:relative;width:50px;height:50px'>"
                + "<i id=a style='position:fixed;left:1px;top:2px;width:5px;height:5px'></i></span></div>");
        Placed p = only(all, "a");
        assertEquals(1, p.x, 0.01);
        assertEquals(2, p.y, 0.01);
    }

    /** 入れ子の原子（原子の中の原子）も一度ずつ。 */
    @Test
    void nestedAtomsLiftOnceThroughEachLevel() {
        Placed p = only(layout("<div id=cb style='position:relative'><span style='display:inline-block;padding:3px'>"
                + "<span style='display:inline-block;padding:4px'><i id=a style='position:absolute;width:5px;height:5px'></i></span></span></div>"), "a");
        assertEquals("cb", p.cb);
        assertEquals(7, p.x, 0.01, "padding 3 ＋ 4");
    }

    /** 縦書きの行の原子の中の箱も一度だけ届く。 */
    @Test
    void anAtomInAVerticalLineDeliversOnce() {
        Placed p = only(layout("<div id=cb style='position:relative;writing-mode:vertical-rl;height:100px'>"
                + "<span style='display:inline-block;width:20px;height:30px'></span>"
                + "<span style='display:inline-block;width:20px;height:30px'><i id=a style='position:absolute;width:5px;height:5px'></i></span></div>"), "a");
        assertEquals("cb", p.cb);
    }

    /** {@code text-wrap: balance} で組み直しても一度だけ。 */
    @Test
    void balancingTheLinesKeepsOneDelivery() {
        only(layout("<div id=cb style='position:relative;width:120px;text-wrap:balance'>aaa bbb ccc ddd eee fff ggg hhh "
                + "<span style='display:inline-block;width:10px;height:10px'><i id=a style='position:absolute'></i></span> iii jjj</div>"), "a");
    }

    // ---- 部分更新の後の再利用 ----

    @Test
    void reusingTheAtomAfterAnUnrelatedChangeKeepsOneDelivery() {
        SpikeView v = new SpikeView(HEAD + "<div id=cb style='position:relative'><span style='display:inline-block;width:50px;height:50px'>"
                + "<i id=a style='position:absolute;left:3px;top:4px;width:5px;height:5px'></i></span><b id=t>x</b></div>"
                + "<p id=other>y</p></body></html>", 160, 120);
        v.frame();
        ((HtmlElement) v.byId("other")).setAttribute("style", "color:red");
        Placed p = only(placed(v.frame()), "a");
        assertEquals("cb", p.cb);
        ((HtmlElement) v.byId("t")).setAttribute("style", "padding-left:9px");
        assertEquals(placed(v.scratch()), placed(v.frame()), "増分と全組みが同じ");
    }

    // ---- 他の整形の受け渡しも同じ契約 ----

    @Test
    void everyFormattingContextDeliversTheBoxOnce() {
        String[] wraps = {
                "<div style='display:block'>%s</div>",
                "<div style='display:flex'><div>%s</div></div>",
                "<div style='display:grid'><div>%s</div></div>",
                "<table><tr><td>%s</td></tr></table>",
                "<div style='columns:2;height:60px'><div>%s</div></div>",
                "<div style='display:flex'><span style='display:inline-block'>%s</span></div>",
                "<table><tr><td><span style='display:inline-grid'>%s</span></td></tr></table>",
        };
        for (String w : wraps) {
            String inner = "<i id=a style='position:absolute;left:5px;top:6px;width:5px;height:5px'></i>";
            Placed p = only(layout("<div id=cb style='position:relative;width:150px'>" + w.formatted(inner) + "</div>"), "a");
            assertEquals("cb", p.cb, w);
            assertEquals(5, p.x, 0.01, w);
            assertEquals(6, p.y, 0.01, w);
        }
    }
}
