package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * BX-322 ⓪: インライン水準の箱（インライン要素・{@code inline-block}）の {@code position: relative} のずれ（CSS 2.2 §9.4.3）。流れは変えず、
 * 箱と中身（文字の片・原子・入れ子の箱）を描く位置だけずらす。入れ子の相対位置は足し合わせ、% は包含ブロック（行の持ち主の内容ボックス）の幅・
 * 高さが基準。以前はブロックの子（ChunkBuilder）・flex・グリッド・表だけがずらし、行の中の箱はずれなかった（WPT
 * {@code contain-layout-baseline-004} の参照が描き損ねた）。
 */
class InlineRelativeOffsetTest {
    private static final float EPS = 0.02f;
    private static final String HEAD = "<html><head><style>body{margin:0;font-size:16px;line-height:20px} div{margin:0}</style></head><body>";

    private static LayoutFragment root(String body) {
        return new SpikeView(HEAD + body + "</body></html>", 800, 600).frame();
    }

    private static LineFragment line(LayoutFragment r, String id) {
        LayoutFragment d = InlineTextTest.frag(r, id);
        assertNotNull(d, id);
        return d.lines[0];
    }

    private static LinePiece piece(LineFragment l, String text) {
        for (LinePiece p : l.pieces()) if (p.string().equals(text)) return p;
        throw new AssertionError("片が無い: " + text);
    }

    @Test
    void aRelativeSpanMovesItsBoxAndTextButNotTheFlow() {
        LayoutFragment plain = root("<div id=d>aa <span id=s>bb</span> cc</div>");
        LayoutFragment moved = root("<div id=d>aa <span id=s style='position:relative;left:10px;top:5px'>bb</span> cc</div>");
        float[] s0 = SpikeView.spans(plain, "s").get(0), s1 = SpikeView.spans(moved, "s").get(0);
        assertEquals(s0[0] + 10, s1[0], EPS, "箱は右へ 10");
        assertEquals(s0[1] + 5, s1[1], EPS, "箱は下へ 5");
        assertEquals(s0[2], s1[2], EPS);
        LineFragment l0 = line(plain, "d"), l1 = line(moved, "d");
        assertEquals(piece(l0, "bb").x() + 10, piece(l1, "bb").x(), EPS, "中の文字も右へ");
        assertEquals(piece(l0, "bb").top() + 5, piece(l1, "bb").top(), EPS, "中の文字も下へ");
        assertEquals(piece(l0, "cc").x(), piece(l1, "cc").x(), EPS, "後ろの文字は流れのまま");
        assertEquals(piece(l0, "cc").top(), piece(l1, "cc").top(), EPS);
        assertEquals(l0.width(), l1.width(), EPS, "行の幅は変わらない");
        assertEquals(l0.height(), l1.height(), EPS, "行の高さは変わらない");
    }

    @Test
    void rightAndBottomMoveTheOtherWay() {
        LayoutFragment plain = root("<div id=d><span id=s>bb</span></div>");
        LayoutFragment moved = root("<div id=d><span id=s style='position:relative;right:7px;bottom:3px'>bb</span></div>");
        float[] s0 = SpikeView.spans(plain, "s").get(0), s1 = SpikeView.spans(moved, "s").get(0);
        assertEquals(s0[0] - 7, s1[0], EPS);
        assertEquals(s0[1] - 3, s1[1], EPS);
    }

    @Test
    void nestedRelativeSpansAddUp() {
        LayoutFragment plain = root("<div id=d><span id=o>aa<span id=i>bb</span></span></div>");
        LayoutFragment moved = root("<div id=d><span id=o style='position:relative;left:10px'>aa"
                + "<span id=i style='position:relative;left:4px;top:2px'>bb</span></span></div>");
        assertEquals(SpikeView.spans(plain, "o").get(0)[0] + 10, SpikeView.spans(moved, "o").get(0)[0], EPS);
        float[] i0 = SpikeView.spans(plain, "i").get(0), i1 = SpikeView.spans(moved, "i").get(0);
        assertEquals(i0[0] + 14, i1[0], EPS, "内側は外側のずれに自分のずれを足す");
        assertEquals(i0[1] + 2, i1[1], EPS);
        LineFragment l0 = line(plain, "d"), l1 = line(moved, "d");
        assertEquals(piece(l0, "aa").x() + 10, piece(l1, "aa").x(), EPS);
        assertEquals(piece(l0, "bb").x() + 14, piece(l1, "bb").x(), EPS);
    }

    @Test
    void aRelativeInlineBlockMovesItsAtom() {
        String box = "display:inline-block;width:30px;height:10px";
        float[] a0 = SpikeView.find(root("<div id=d>aa<span id=b style='" + box + "'></span>cc</div>"), "b");
        LayoutFragment moved = root("<div id=d>aa<span id=b style='" + box + ";position:relative;left:6px;top:-4px'></span>cc</div>");
        float[] a1 = SpikeView.find(moved, "b");
        assertNotNull(a0);
        assertNotNull(a1);
        assertEquals(a0[0] + 6, a1[0], EPS);
        assertEquals(a0[1] - 4, a1[1], EPS);
        LayoutFragment plain = root("<div id=d>aa<span id=b style='" + box + "'></span>cc</div>");
        assertEquals(piece(line(plain, "d"), "cc").x(), piece(line(moved, "d"), "cc").x(), EPS, "後ろの文字は流れのまま");
    }

    /**
     * 相対位置のインラインの中のブロックと float も同じだけずれ、流れは変えない（CSS 2.1 §9.2.1.1。BX-345 ⑮。以前はインラインの文字だけが
     * ずれた。WPT CSS2/linebox の inline-box-002）。
     */
    @Test
    void aBlockAndAFloatInsideARelativeInlineMoveWithIt() {
        String in = "aa<div id=b style='height:10px'></div><span id=f style='float:left;width:5px;height:5px'></span>bb</span><div id=after>c</div>";
        LayoutFragment r0 = root("<span>" + in), r1 = root("<span style='position:relative;left:9px;top:30px'>" + in);
        for (String id : List.of("b", "f")) {
            float[] a0 = SpikeView.find(r0, id), a1 = SpikeView.find(r1, id);
            assertNotNull(a0, id);
            assertNotNull(a1, id);
            assertEquals(a0[0] + 9, a1[0], EPS, id);
            assertEquals(a0[1] + 30, a1[1], EPS, id);
        }
        assertEquals(SpikeView.find(r0, "after")[1], SpikeView.find(r1, "after")[1], EPS, "流れは変えない");
    }

    @Test
    void anInlineBlockInsideARelativeSpanMovesWithIt() {
        String box = "display:inline-block;width:30px;height:10px";
        float[] a0 = SpikeView.find(root("<div id=d><span>aa<span id=b style='" + box + "'></span></span></div>"), "b");
        float[] a1 = SpikeView.find(root("<div id=d><span style='position:relative;left:9px;top:3px'>aa<span id=b style='" + box
                + "'></span></span></div>"), "b");
        assertEquals(a0[0] + 9, a1[0], EPS);
        assertEquals(a0[1] + 3, a1[1], EPS);
    }

    @Test
    void percentOffsetsResolveAgainstTheContainingBlock() {
        // 包含ブロックは行の持ち主の内容ボックス（幅 400）: left: 10% は 40
        LayoutFragment plain = root("<div id=d style='width:400px'><span id=s>bb</span></div>");
        LayoutFragment moved = root("<div id=d style='width:400px'><span id=s style='position:relative;left:10%'>bb</span></div>");
        assertEquals(SpikeView.spans(plain, "s").get(0)[0] + 40, SpikeView.spans(moved, "s").get(0)[0], EPS);
    }

    @Test
    void aSpanAcrossLinesMovesEveryLinePiece() {
        String css = "<div id=d style='width:60px'>";
        LayoutFragment plain = root(css + "<span id=s>aaa bbb ccc ddd</span></div>");
        LayoutFragment moved = root(css + "<span id=s style='position:relative;left:3px;top:1px'>aaa bbb ccc ddd</span></div>");
        List<float[]> s0 = SpikeView.spans(plain, "s"), s1 = SpikeView.spans(moved, "s");
        assertEquals(s0.size(), s1.size());
        for (int i = 0; i < s0.size(); i++) {
            assertEquals(s0.get(i)[0] + 3, s1.get(i)[0], EPS, "行 " + i);
            assertEquals(s0.get(i)[1] + 1, s1.get(i)[1], EPS, "行 " + i);
        }
        assertEquals(3, line(moved, "d").pieces()[0].x(), EPS, "最初の行の文字も右へ");
    }

    @Test
    void changingTheOffsetIncrementallyMatchesAFreshLayout() {
        SpikeView v = new SpikeView(HEAD + "<div id=d>aa <span id=s style='position:relative'>bb<span id=b style='display:inline-block;"
                + "width:20px;height:8px'></span></span> cc</div></body></html>", 800, 600);
        v.frame();
        v.byId("s").setAttribute("style", "position:relative;left:12px;top:6px");
        LayoutFragment inc = v.frame();
        LayoutFragment full = v.scratch();
        assertEquals(SpikeView.dump(full), SpikeView.dump(inc));
        assertEquals(SpikeView.spans(full, "s").get(0)[0], SpikeView.spans(inc, "s").get(0)[0], EPS);
        float[] b = SpikeView.find(inc, "b"), bf = SpikeView.find(full, "b");
        assertEquals(bf[0], b[0], EPS);
        assertEquals(bf[1], b[1], EPS);
    }
}
