package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 入らない行は {@code text-align} に依らず始めに揃え、終わりの側へはみ出す（CSS Text 3 §7.1。ltr は右へ、rtl は左へ）。以前は揃えのずれを
 * 0 で止めたので、rtl の行も左端から置かれて右へはみ出した（BX-345 ⑦。WPT css-lists/list-style-type-string-002 の参照・CSS2 の
 * absolute-non-replaced-width-021〜024 ほか）。
 */
class OverflowingLineAlignTest {
    private static final float W = 20f;

    /** 幅 20px の箱の最初の行。 */
    private static LineFragment line(String style, String text) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0;font-size:16px}</style></head><body><div id=t style=\"width:" + W
                + "px;white-space:nowrap;" + style + "\">" + text + "</div></body></html>", 800, 600);
        LayoutFragment f = InlineTextTest.frag(v.frame(), "t");
        assertNotNull(f);
        return f.lines[0];
    }

    @Test
    void anOverflowingRightToLeftLineSticksOutToTheLeft() {
        LineFragment l = line("direction:rtl", "abc def ghi");
        assertTrue(l.width() > W, "行は入らない");
        assertEquals(W, l.x() + l.width(), 0.5f, "右の端（始め）に揃う");
        assertTrue(l.x() < 0, "左へはみ出す");
    }

    @Test
    void anOverflowingLeftToRightLineStartsAtTheLeftWhateverTheAlignment() {
        for (String align : new String[]{"right", "center", "end"}) {
            LineFragment l = line("text-align:" + align, "abc def ghi");
            assertEquals(0f, l.x(), 0.01f, "text-align:" + align + " の入らない行は左の端（始め）");
        }
    }

    @Test
    void anOverflowingCenteredRightToLeftLineStartsAtTheRight() {
        LineFragment l = line("direction:rtl;text-align:center", "abc def ghi");
        assertEquals(W, l.x() + l.width(), 0.5f);
    }

    @Test
    void aLineThatFitsIsStillAligned() {
        LineFragment l = line("text-align:right", "a");
        assertTrue(l.width() < W);
        assertEquals(W, l.x() + l.width(), 0.5f);
        LineFragment c = line("text-align:center", "a");
        assertEquals((W - c.width()) / 2f, c.x(), 0.5f);
    }
}
