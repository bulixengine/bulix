package io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

/**
 * BX-325 ⑤（計画書 §1.4 ⑥）: HTML の表現の属性（presentational hints。HTML §15.3・§15.4）は、作者の規則より前の詳細度 0 の宣言として
 * カスケードに入る。{@code hidden} は UA の規則で、作者の CSS が上書きできる。
 *
 * <p>再現: 以前は表現の属性の層が無く、WPT の参照の {@code <img width=60 height=60>} や表の {@code cellpadding}・{@code border} が
 * 効かずに参照が崩れた。{@code hidden} はカスケードの後に {@code display: none} を強制し、作者の {@code display} を壊していた。</p>
 */
class PresentationalHintsTest {

    private static View open(String css, String body) {
        View s = BulixEngine.html("<html><head><style>body{margin:0}" + css + "</style></head><body>" + body + "</body></html>")
                .size(400, 300).manualTime().build();
        s.frame(0, true);
        return s;
    }

    private static String computed(View s, String id, String property) {
        return s.window().getComputedStyle(s.window().getDocument().getElementById(id)).getPropertyValue(property);
    }

    private static double width(View s, String id) {
        return s.window().getDocument().getElementById(id).getBoundingClientRect().getWidth();
    }

    @Test
    void imageDimensionAttributesMapToWidthHeightAndAspectRatio() {
        try (View s = open("", "<img id=a width=60 height=40><img id=b width=\"50%\"><img id=c width=60 height=40 style=\"height:80px\">")) {
            assertEquals("60px", computed(s, "a", "width"));
            assertEquals("40px", computed(s, "a", "height"));
            assertEquals("auto 60 / 40", computed(s, "a", "aspect-ratio"));
            assertEquals(60, width(s, "a"), 0.01);
            assertEquals("200px", computed(s, "b", "width"), "割合の寸法（解決値は使用値）");
            assertEquals("auto", computed(s, "b", "aspect-ratio"), "割合の寸法は比を作らない");
            assertEquals("80px", computed(s, "c", "height"), "style 属性が勝つ");
        }
    }

    @Test
    void authorRulesWinOverHintsEvenWithZeroSpecificity() {
        try (View s = open(":where(img){width:10px}", "<img id=a width=60 height=40>")) {
            assertEquals("10px", computed(s, "a", "width"), "作者の詳細度 0 の規則も表現の属性より後");
            assertEquals("40px", computed(s, "a", "height"));
        }
    }

    @Test
    void tableAttributesReachTheCellsAndFollowChanges() {
        try (View s = open("", "<table id=t cellpadding=5 cellspacing=3 border=2 width=200 bgcolor=red>"
                + "<tr><td id=c align=right valign=top nowrap>x</td></tr></table>")) {
            assertEquals("5px", computed(s, "c", "padding-top"));
            assertEquals("1px", computed(s, "c", "border-top-width"));
            assertEquals("inset", computed(s, "c", "border-top-style"));
            assertEquals("right", computed(s, "c", "text-align"));
            assertEquals("top", computed(s, "c", "vertical-align"));
            assertEquals("nowrap", computed(s, "c", "white-space"));
            assertEquals("2px", computed(s, "t", "border-top-width"));
            assertEquals("outset", computed(s, "t", "border-top-style"));
            assertEquals("3px", computed(s, "t", "border-spacing"));
            assertEquals("rgb(255, 0, 0)", computed(s, "t", "background-color"));
            assertEquals(200, width(s, "t"), 0.01);
            // 祖先の表の属性を書き換えればセルも解き直す
            s.window().getDocument().getElementById("t").setAttribute("cellpadding", "9");
            s.window().getDocument().getElementById("t").setAttribute("border", "0");
            s.frame(16, true);
            assertEquals("9px", computed(s, "c", "padding-top"));
            assertEquals("none", computed(s, "c", "border-top-style"));
        }
    }

    @Test
    void fontAndHrAndListAttributes() {
        try (View s = open("", "<font id=f color=chucknorris size=+2 face=\"Times New Roman, serif\">x</font>"
                + "<hr id=h width=100 align=left noshade size=5><ol id=o type=A><li>a</ol><div id=d align=center>c</div>")) {
            assertEquals("rgb(192, 0, 0)", computed(s, "f", "color"));
            assertEquals("x-large", PresentationalHints.legacyFontSize("+2"));
            assertEquals("\"Times New Roman\", serif", computed(s, "f", "font-family"));
            assertEquals("100px", computed(s, "h", "width"));
            assertEquals("0px", computed(s, "h", "margin-left"));
            assertEquals("solid", computed(s, "h", "border-top-style"));
            assertEquals("3px", computed(s, "h", "height"));
            assertEquals("upper-alpha", computed(s, "o", "list-style-type"));
            assertEquals("center", computed(s, "d", "text-align"));
        }
    }

    /** 再現: {@code hidden} の要素に作者が {@code display} を書いても {@code none} のままだった。 */
    @Test
    void hiddenIsAUserAgentRuleTheAuthorCanOverride() {
        try (View s = open("#b{display:block}", "<div id=a hidden>a</div><div id=b hidden>b</div><div id=c hidden=until-found>c</div>")) {
            assertEquals("none", computed(s, "a", "display"));
            assertEquals("block", computed(s, "b", "display"));
            assertEquals("block", computed(s, "c", "display"));
            assertEquals("hidden", computed(s, "c", "content-visibility"));
        }
    }

    @Test
    void attributeValueParsingFollowsHtml() {
        assertArrayEquals(new double[]{60, 0}, PresentationalHints.parseDimension("  60px"));
        assertArrayEquals(new double[]{12.5, 1}, PresentationalHints.parseDimension("12.5%"));
        assertArrayEquals(new double[]{7, 0}, PresentationalHints.parseDimension("7."));
        assertNull(PresentationalHints.parseDimension("-5"));
        assertNull(PresentationalHints.parseDimension("x"));
        assertEquals(12, PresentationalHints.parseNonNegative(" +12abc"));
        assertEquals(-1, PresentationalHints.parseNonNegative("-1"));
        assertEquals("#c00000", PresentationalHints.legacyColor("chucknorris"));
        assertEquals("#ff0000", PresentationalHints.legacyColor(" Red "));
        assertEquals("#aabbcc", PresentationalHints.legacyColor("#abc"));
        assertEquals("#0a0b0c", PresentationalHints.legacyColor("0a0b0c"));
        assertNull(PresentationalHints.legacyColor("transparent"));
        assertNull(PresentationalHints.legacyColor(""));
        assertEquals("xxx-large", PresentationalHints.legacyFontSize("9"));
        assertEquals("x-small", PresentationalHints.legacyFontSize("-5"));
        assertNull(PresentationalHints.legacyFontSize("x"));
    }
}
