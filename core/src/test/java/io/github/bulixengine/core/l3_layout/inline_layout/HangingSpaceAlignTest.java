package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineTextTest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/**
 * 行末にぶら下がる空白は揃えの幅に数えない（CSS Text 3 §4.1.3 の段階 II・§7.1。BX-345）: {@code pre-wrap} の折り返した行の末の空白は
 * 無条件にぶら下がり、強制の改行の前の空白は入らない分だけぶら下がる（条件つき）。以前は折り返した行も空白ごと揃え、右寄せ・中央の
 * 行が空白の幅だけ内へずれた（WPT css-text/white-space の pre-wrap-align-* ほか）。
 */
class HangingSpaceAlignTest {
    private static final float W = 300;

    private static LayoutFragment layout(String style, String text) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0;font-size:16px}</style></head><body><div id=t style=\"width:" + W
                + "px;white-space:pre-wrap;" + style + "\">" + text + "</div></body></html>", 800, 600);
        LayoutFragment f = InlineTextTest.frag(v.frame(), "t");
        assertNotNull(f);
        return f;
    }

    private static float adv(String s) {
        return FontFace.FALLBACK.advance(s, FontStyle.DEFAULT.withSize(16));
    }

    /** 行の最初の片の左端（容器の内容の左から）。 */
    private static float left(LineFragment l) {
        return l.x() + l.pieces()[0].x();
    }

    /** 1 行目に「a…a 」、2 行目に「bbb」が入る文字（1 行目の a の数は幅いっぱい）。 */
    private static String wrapped() {
        StringBuilder a = new StringBuilder();
        while (adv(a + "aa") <= W) a.append('a');
        return a + "   bbb";
    }

    private static String head(String text) {
        return text.substring(0, text.indexOf(' '));
    }

    @Test
    void softWrappedTrailingSpacesHangForRightAlignment() {
        String text = wrapped();
        LayoutFragment f = layout("text-align:right", text);
        assertEquals(2, f.lines.length);
        assertEquals(W - adv(head(text)), left(f.lines[0]), 0.5f, "折り返した行の末の空白はぶら下がり、語の右端を容器の右へ");
        assertEquals(W - adv("bbb"), left(f.lines[1]), 0.5f);
    }

    @Test
    void softWrappedTrailingSpacesHangForCentering() {
        String text = wrapped();
        LayoutFragment f = layout("text-align:center", text);
        assertEquals((W - adv(head(text))) / 2, left(f.lines[0]), 0.5f, "中央も空白を除いた幅で");
    }

    @Test
    void spacesBeforeAForcedBreakHangOnlyWhenTheyDoNotFit() {
        LayoutFragment f = layout("text-align:right", "abc   \ndef");
        assertEquals(W - adv("abc   "), left(f.lines[0]), 0.5f, "強制の改行の前で入る空白は揃えに数える（条件つきのぶら下がり）");
    }

    @Test
    void breakSpacesDoNotHang() {
        String text = wrapped();
        LayoutFragment f = layout("text-align:right;white-space:break-spaces", text);
        LineFragment l = f.lines[0];
        LinePiece last = l.pieces()[l.pieces().length - 1];
        assertEquals(W, l.x() + last.x() + last.width(), 0.5f, "break-spaces の空白はぶら下がらず行に入る");
    }
}
