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
 * 保った空白の行の端（CSS Text 3 §4.1.3・§5。BX-345 ⑬）:
 * <ul>
 *   <li>文字の頭の保った空白の後ろも折り返しの機会（UAX #14 の LB18 {@code SP ÷}。LB2 が止めるのは文字の頭そのものだけ）。以前は
 *       字の分類が空白をさかのぼって文字の頭に着くと「割らない」を返し、{@code pre-wrap} の {@code "   X"} が 1 語になって行からはみ出した。</li>
 *   <li>{@code pre-wrap} の行末にぶら下がるのは U+0020 だけでなく、その他の空白区切り（U+3000 ほか）も。以前は U+3000 の後ろで割って次の行へ送った。</li>
 *   <li>強制の改行と流れの終わりの前の {@code pre-wrap} の空白は条件つきでぶら下がるだけなので、max-content に数える。以前は除いた。</li>
 *   <li>rtl の段落の行末の空白は行の左（終わりの側）にぶら下がる。以前は揃えの幅から除いたのに片を左の端から置き、中身が空白の幅だけ右へずれた。</li>
 * </ul>
 */
class PreservedSpaceEdgeTest {
    private static final FontStyle FS = FontStyle.DEFAULT.withSize(16);

    private static LayoutFragment layout(String body, String id) {
        SpikeView v = new SpikeView("<html><head><style>body{margin:0;font-size:16px}</style></head><body>" + body + "</body></html>",
                800, 600);
        LayoutFragment f = InlineTextTest.frag(v.frame(), id);
        assertNotNull(f, id);
        return f;
    }

    private static float adv(String s) {
        return FontFace.FALLBACK.advance(s, FS);
    }

    private static String text(LineFragment l) {
        StringBuilder sb = new StringBuilder();
        for (LinePiece p : l.pieces()) sb.append(p.string());
        return sb.toString();
    }

    @Test
    void leadingPreservedSpacesAreFollowedByABreakOpportunity() {
        float w = adv("XX");
        LayoutFragment f = layout("<div id=t style=\"width:" + w + "px;white-space:pre-wrap\">   X</div>", "t");
        assertEquals(2, f.lines.length, "文字の頭の空白の後ろで割る（空白は 1 行目の末にぶら下がる）");
        assertEquals("   ", text(f.lines[0]));
        assertEquals("X", text(f.lines[1]));
    }

    @Test
    void leadingSpacesOfALaterTextNodeAlsoBreak() {
        float w = adv("XXXX");
        LayoutFragment f = layout("<div id=t style=\"width:" + w + "px;white-space:pre-wrap\">XX X<span> X</span></div>", "t");
        assertEquals(2, f.lines.length);
        assertEquals("XX X ", text(f.lines[0]), "span の頭の空白は 1 行目にぶら下がり、その後ろで割る");
        assertEquals("X", text(f.lines[1]));
    }

    @Test
    void ideographicSpacesHangAtTheEndOfAPreWrapLine() {
        float w = adv("\u3042\u3042") + adv("\u3042") / 2;
        LayoutFragment f = layout("<div id=t style=\"width:" + w + "px;white-space:pre-wrap\">\u3042\u3042\u3000\u3000 \u3000\u3042\u3042</div>", "t");
        StringBuilder all = new StringBuilder();
        for (LineFragment l : f.lines) all.append('[').append(text(l)).append(']');
        assertEquals(2, f.lines.length, "U+3000 も行末にぶら下がる " + all);
        assertEquals("\u3042\u3042\u3000\u3000 \u3000", text(f.lines[0]));
        assertEquals("\u3042\u3042", text(f.lines[1]));
    }

    @Test
    void ideographicSpacesAcrossCollapsibleSpacesHangInNormalAndPreLine() {
        float w = adv("\u3042\u3042") + adv("\u3042") / 2;
        for (String ws : new String[] {"normal", "pre-line"}) {
            LayoutFragment f = layout("<div id=t style=\"width:" + w + "px;white-space:" + ws + "\">\u3042\u3042<span>\u3000\u3000 \u3000 \u3000</span>\u3042\u3042</div>", "t");
            StringBuilder all = new StringBuilder();
            for (LineFragment l : f.lines) all.append('[').append(text(l)).append(']');
            assertEquals(2, f.lines.length, ws + ": 畳む空白を挟んだ U+3000 も一緒にぶら下がる " + all);
            assertEquals("\u3042\u3042", text(f.lines[1]));
        }
    }

    @Test
    void breakSpacesBreaksAfterEachIdeographicSpace() {
        float w = adv("\u3042") * 3;
        LayoutFragment f = layout("<div id=t style=\"width:" + w + "px;white-space:break-spaces\">\u3042\u3042\u3000\u3000\u3000\u3000\u3042\u3042</div>", "t");
        StringBuilder all = new StringBuilder();
        for (LineFragment l : f.lines) all.append('[').append(text(l)).append(']');
        assertEquals("[\u3042\u3042\u3000][\u3000\u3000\u3000][\u3042\u3042]", all.toString(), "U+3000 も保った空白と同じく後ろで割り、ぶら下がらない");
    }

    @Test
    void breakSpacesWrapsBeforeATabThatFollowsATab() {
        LayoutFragment f = layout("<div id=t style=\"width:" + adv("X") + "px;white-space:break-spaces\">X\t\t\tX</div>", "t");
        assertEquals(4, f.lines.length, "最初のタブは X の後ろ（機会が無い）に残り、続くタブは 1 つずつ次の行へ");
    }

    @Test
    void preWrapSpacesBeforeTheEndCountInMaxContent() {
        LayoutFragment f = layout("<div style=\"white-space:pre-wrap\"><span id=t style=\"display:inline-block\">X  </span></div>", "t");
        assertEquals(adv("X  "), f.width, 0.02f, "流れの終わりの前の空白は条件つきでぶら下がるだけで、max-content に入る");
        LayoutFragment g = layout("<div style=\"white-space:pre-wrap\"><span id=t style=\"display:inline-block\">X  \nY</span></div>", "t");
        assertEquals(adv("X  "), g.width, 0.02f, "強制の改行の前の空白も");
    }

    @Test
    void collapsibleOtherSpacesStillDoNotCountInMaxContent() {
        LayoutFragment f = layout("<div><span id=t style=\"display:inline-block\">X\u3000</span></div>", "t");
        assertEquals(adv("X"), f.width, 0.02f, "畳む型の行末のその他の空白は無条件にぶら下がる");
    }

    @Test
    void rtlTrailingSpacesHangOnTheLeft() {
        String a = "a".repeat(6);
        float w = adv(a) + adv("a") / 2;
        String body = "<div id=t dir=rtl style=\"width:" + w + "px;white-space:pre-wrap;unicode-bidi:bidi-override;text-align:%s\">"
                + a + "   bbb</div>";
        LayoutFragment left = layout(String.format(body, "left"), "t");
        LineFragment l = left.lines[0];
        float minX = Float.MAX_VALUE, maxX = -Float.MAX_VALUE;
        for (LinePiece p : l.pieces()) {
            minX = Math.min(minX, l.x() + p.x());
            maxX = Math.max(maxX, l.x() + p.x() + p.width());
        }
        assertEquals(adv(a), maxX, 0.5f, "左寄せ: 字の右端は語の幅（空白は左の外へぶら下がる）");
        assertEquals(-adv("   "), minX, 0.5f);
        LayoutFragment right = layout(String.format(body, "right"), "t");
        LineFragment r = right.lines[0];
        float rMax = -Float.MAX_VALUE;
        for (LinePiece p : r.pieces()) rMax = Math.max(rMax, r.x() + p.x() + p.width());
        assertEquals(w, rMax, 0.5f, "右寄せ: 字の右端は容器の右端（以前は空白の幅だけ右へはみ出した）");
    }
}
