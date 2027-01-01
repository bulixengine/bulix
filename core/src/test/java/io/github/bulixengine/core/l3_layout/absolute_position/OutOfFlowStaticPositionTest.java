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
 * 流れの外の箱の静的位置と、inset から決まる大きさ（BX-344。計画書 §1.1 の 重さ「高」の不具合）。期待値は CSS 2.2 §10.3.7・§10.6.4 の仮の箱と Chrome の
 * 実測から独立に決めた（包含ブロックの padding の箱の左上が原点）。
 *
 * <p>以前は行の中の直接の流れの外の箱の静的位置が行の左端（float を避けた左端・text-align のずれ）を含まず 0 になり、流れの外の箱が
 * インラインの連なりを割って、文字の後ろの箱が次の行へ落ちた（後ろの文字も次の行になった）。また宣言した {@code height: auto} を内在サイズの
 * 語と取り違えて上下の inset の間に伸ばさず、算出値が {@code height: fit-content} を auto に書き換えていた。</p>
 */
class OutOfFlowStaticPositionTest {
    private static final String HEAD = "<html><head><style>html,body{margin:0}body{font-size:16px;line-height:20px}"
            + ".cb{position:relative;width:100px;height:100px}.ib{display:inline-block;width:30px;height:10px}"
            + ".a{position:absolute;width:10px;height:10px}</style></head><body>";

    private record Placed(String id, String cb, float x, float y, float w, float h) { }

    private static Placed placed(String body) {
        List<Placed> out = new ArrayList<>();
        walk(new SpikeView(HEAD + body + "</body></html>", 320, 320).frame(), out);
        List<Placed> a = out.stream().filter(p -> p.id.equals("a")).toList();
        assertEquals(1, a.size(), "a を置いた回数: " + out);
        return a.get(0);
    }

    private static void walk(LayoutFragment f, List<Placed> out) {
        if (f.oof != null) {
            for (PlacedFragment p : f.oof) {
                out.add(new Placed(id(p.frag()), id(f), p.x(), p.y(), p.frag().width, p.frag().height));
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

    private static void at(Placed p, float x, float y) {
        assertEquals("cb", p.cb, p.toString());
        assertEquals(x, p.x, 0.01, "x " + p);
        assertEquals(y, p.y, 0.01, "y " + p);
    }

    // ---- 行の中の静的位置（§1.1 の 重さ「高」の不具合） ----

    /** 中身の無い行の箱は空の行の揃えの位置（text-align: center なら真ん中）。 */
    @Test
    void anEmptyCenteredLinePutsTheBoxInTheMiddle() {
        at(placed("<div id=cb class=cb style='text-align:center'><span id=a class=a></span></div>"), 50, 0);
    }

    /** 左の float の横の行は float を避けた左端から。 */
    @Test
    void theLineStartsAfterALeftFloat() {
        at(placed("<div id=cb class=cb><div style='float:left;width:30px;height:30px'></div><span id=a class=a></span></div>"), 30, 0);
    }

    /** 元がインラインの箱は中身の直後で、同じ行（以前はブロックとして次の行へ落ちた）。 */
    @Test
    void anInlineBoxAfterContentStaysOnTheSameLine() {
        at(placed("<div id=cb class=cb><span class=ib></span><span id=a class=a></span></div>"), 30, 0);
        at(placed("<div id=cb class=cb style='text-align:right'><span class=ib></span><span id=a class=a></span></div>"), 100, 0);
    }

    /** 流れの外の箱は行を割らない: 前後の原子は 1 つの行に並ぶ。 */
    @Test
    void anOutOfFlowBoxDoesNotSplitTheLine() {
        LayoutFragment root = new SpikeView(HEAD + "<div id=cb class=cb><span class=ib></span><div id=a class=a></div>"
                + "<span class=ib></span></div></body></html>", 320, 320).frame();
        LayoutFragment cb = find(root, "cb");
        assertEquals(1, cb.lines.length, "行は 1 つ");
        assertEquals(2, cb.lines[0].atoms().length);
    }

    /** 元がブロックの箱は中身の後ろなら次の行の頭（内容ボックスの左。行の高さは支柱の 20px）。 */
    @Test
    void aBlockBoxAfterContentGoesToTheNextLineStart() {
        at(placed("<div id=cb class=cb style='text-align:center'><span class=ib></span><div id=a class=a></div></div>"), 0, 20);
    }

    /** 元がブロックの箱は float を避けない（仮の箱はブロックの流れの箱）。 */
    @Test
    void aBlockBoxIgnoresFloats() {
        at(placed("<div id=cb class=cb><div style='float:left;width:30px;height:30px'></div> <div id=a class=a></div></div>"), 0, 0);
    }

    /** direction: rtl では点が箱の右の辺: 空の行の始め（右端）に右の辺を合わせる。 */
    @Test
    void rightToLeftAnchorsTheRightEdge() {
        at(placed("<div id=cb class=cb style='direction:rtl'><span id=a class=a></span></div>"), 90, 0);
        // text-align: left の rtl の行は左端が点（箱は点の左へはみ出る。WPT inline-level-absolute-in-block-level-context-009）
        at(placed("<div id=cb class=cb style='direction:rtl;text-align:left'><span id=a class=a></span></div>"), -10, 0);
    }

    /** ブロックの子の間の元がインラインの箱も、空の行の揃えの位置。 */
    @Test
    void anInlineBoxBetweenBlocksIsAligned() {
        at(placed("<div id=cb class=cb style='text-align:center'><div style='height:20px'></div><span id=a class=a></span>"
                + "<div style='height:20px'></div></div>"), 50, 20);
    }

    /** 最初の流れの箱より前の箱は内容ボックスの上端（枠線で親と相殺しない子の上の余白の分は下がらない。WPT absolute-replaced-width-001）。 */
    @Test
    void aBoxBeforeTheFirstChildSitsAboveItsMargin() {
        at(placed("<div id=cb class=cb style='border-top:5px solid'><span id=a class=a></span><div style='margin-top:15px;height:10px'></div></div>"),
                0, 5);
    }

    // ---- inset から決まる大きさ・過剰制約 ----

    /** 宣言した height: auto も上下の inset の間いっぱい（以前は内容の高さ 0）。 */
    @Test
    void aDeclaredAutoHeightStretchesBetweenTheInsets() {
        Placed p = placed("<div id=cb class=cb><div id=a style='position:absolute;top:20px;bottom:30px;height:auto;width:10px'></div></div>");
        assertEquals(50, p.h, 0.01);
    }

    /** 内在サイズの高さは算出値に残り、inset の間に伸びない（以前は算出値で auto に書き換えて伸びた）。 */
    @Test
    void anIntrinsicHeightDoesNotStretch() {
        Placed p = placed("<div id=cb class=cb><div id=a style='position:absolute;inset:0;height:fit-content;width:10px'>"
                + "<div style='height:30px'></div></div></div>");
        assertEquals(30, p.h, 0.01);
    }

    /** 過剰制約の左右は direction: rtl なら left を捨てる（CSS 2.2 §10.3.7）。 */
    @Test
    void overConstrainedInsetsDropLeftInRightToLeft() {
        Placed p = placed("<div id=cb class=cb style='direction:rtl'><div id=a style='position:absolute;left:10px;right:20px;width:30px;height:10px'></div></div>");
        assertEquals(50, p.x, 0.01);
    }

    private static LayoutFragment find(LayoutFragment f, String id) {
        if (id.equals(id(f))) return f;
        List<LayoutFragment> kids = new ArrayList<>();
        if (f.flow != null) for (FlowChunk c : f.flow.chunks) kids.addAll(List.of(c.frags));
        for (LayoutFragment k : kids) {
            LayoutFragment r = find(k, id);
            if (r != null) return r;
        }
        return null;
    }
}
