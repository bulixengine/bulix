package io.github.bulixengine.core.l3_layout.constraint_space;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-399A 手順 3: 箱の使った縁（余白・枠線・パディング）は整形が 1 度だけ解き、シーンは断片と行の箱の分の値を物理の辺に写すだけ
 * （スタイルから解き直さないことは {@code LayoutPaintGuardTest#paintReadsUsedEdgesFromFragments} が見張る）。
 */
class UsedEdgesTest {
    private static final UsedEdges E = new UsedEdges(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);

    @Test
    void boxesWithoutEdgesShareOneValue() {
        assertSame(Edges.ZERO, Edges.of(0, 0, 0, 0));
        assertSame(UsedEdges.NONE, UsedEdges.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0));
        assertNotSame(UsedEdges.NONE, UsedEdges.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1));
        assertSame(UsedEdges.NONE, WritingModeConverter.physical(WritingModes.VERTICAL_RL, UsedEdges.NONE));
        List<TestBoxes.Box> all = new ArrayList<>();
        collect(TestBoxes.layout("<div><p style='margin:0'>a<b>b</b></p><div style='padding:3px'>c</div></div>", 400, 300), all);
        for (TestBoxes.Box b : all) {
            if (b.bT() + b.bL() + b.pT() + b.pL() + b.mT() + b.mL() == 0) assertSame(UsedEdges.NONE, b.layer.edges(), b.tag + " の縁は分け合う値");
        }
        assertTrue(all.stream().anyMatch(b -> b.pL() == 3f), "縁を持つ箱も見ている");
    }

    @Test
    void aCutSideHasNoEdges() {
        UsedEdges e = E;
        assertSame(e, e.slice(new BreakToken(false, false)), "切り出していない断片はそのまま");
        UsedEdges first = e.slice(new BreakToken(false, true)), middle = e.slice(new BreakToken(true, true)), last = e.slice(new BreakToken(true, false));
        assertEquals(new UsedEdges(1, 2, 0, 4, 5, 6, 0, 8, 9, 10, 0, 12), first, "次へ続く辺は切り口");
        assertEquals(new UsedEdges(0, 2, 0, 4, 0, 6, 0, 8, 0, 10, 0, 12), middle);
        assertEquals(new UsedEdges(0, 2, 3, 4, 0, 6, 7, 8, 0, 10, 11, 12), last, "前から続く辺は切り口");
    }

    /** どの整形でも、シーンの縁は断片の縁そのもの（横書き）か、それを物理の辺に写したもの（縦書き）。 */
    @Test
    void theSceneCopiesTheEdgesOfTheFragment() {
        String x = "margin:1px 2px 3px 4px;padding:5% 6px 7px 8px;border:solid;border-width:1px 2px 3px 4px";
        String page = "<div style='" + x + "'>a<span style='" + x + "'>b</span></div>"
                + "<table style='border-collapse:collapse;border:5px solid'><caption style='" + x + "'>k</caption><tr><td style='" + x + "'>t</td></tr></table>"
                + "<div style='columns:2;height:40px;column-fill:auto'><div style='" + x + ";height:60px'>c</div></div>"
                + "<div style='display:flex'><i style='" + x + "'>f</i></div><div style='writing-mode:vertical-rl;" + x + "'><p style='" + x + "'>v</p></div>";
        List<TestBoxes.Box> all = new ArrayList<>();
        collect(TestBoxes.layout("<body>" + page, 400, 300), all);
        int frags = 0, vertical = 0, cells = 0, slices = 0, spans = 0;
        for (TestBoxes.Box b : all) {
            LayoutFragment f = b.layer.source().frag;
            if (f == null) {
                if ("span".equals(b.tag)) {
                    spans++;
                    assertEquals(4f, b.mL(), "行の箱の分の余白");
                    assertTrue(b.pT() > 0, "行の箱の分の % のパディング");
                }
                continue;
            }
            frags++;
            LayoutFragment own = WritingModeConverter.content(f);
            int wm = f.space.writingMode;
            if (own == f) assertEquals(WritingModeConverter.physical(wm, f.edges), b.layer.edges(), b.tag);
            if (WritingModes.isVertical(wm)) vertical++;
            if (f.space.usedBorders() != null) {
                cells++;
                assertEquals(f.space.usedBorders(), new Edges(f.edges.bT(), f.edges.bR(), f.edges.bB(), f.edges.bL()), "枠線を重ねる表のセルの枠線は、重ねて決めた幅");
            }
            if (b.columnSlice() && b.bL() > 0) slices++;
        }
        assertTrue(frags > 10 && vertical > 0 && cells > 0 && slices == 2 && spans == 1,
                "見本が全ての種類を持つ: 断片 " + frags + "・縦書き " + vertical + "・セル " + cells + "・切り口 " + slices + "・行の箱 " + spans);
    }

    /** 行に出ない箱（{@code <br>}・中身がブロックだけのインラインの前後）は使った縁を持たないと答え、枠線の分の大きさを名乗らない。 */
    @Test
    void anInlineBoxOutsideEveryLineHasNoUsedEdges() {
        List<TestBoxes.Box> all = new ArrayList<>();
        collect(TestBoxes.layout("<p>a<br style='border:2px solid;padding:3px'>b<span style='padding:3px'>c</span></p>", 400, 300), all);
        TestBoxes.Box br = all.stream().filter(b -> "br".equals(b.tag)).findFirst().orElseThrow();
        assertFalse(br.layer.hasUsedEdges());
        assertSame(UsedEdges.NONE, br.layer.edges());
        assertTrue(all.stream().filter(b -> "span".equals(b.tag)).findFirst().orElseThrow().layer.hasUsedEdges());
    }

    /** 使った縁を持たない箱の {@code getComputedStyle} は、0 でなくスタイルの算出値を返す。 */
    @Test
    void computedMarginsOfABoxOutsideEveryLineComeFromTheStyle() {
        try (View v = BulixEngine.html("<p>a<br id=b style='margin:1px 2px 3px 4px;padding:5px'>b</p>").size(400, 300).manualTime().build()) {
            v.frame(0, true);
            var style = v.window().getComputedStyle(v.window().getDocument().getElementById("b"));
            assertEquals("1px 2px 3px 4px", style.getPropertyValue("margin"));
            assertEquals("5px", style.getPropertyValue("padding-left"));
        }
    }

    private static void collect(TestBoxes.Box b, List<TestBoxes.Box> out) {
        out.add(b);
        for (TestBoxes.Box c : b.paintChildren()) collect(c, out);
    }
}
