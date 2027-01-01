package io.github.bulixengine.web.styles;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.CSSRule;
import io.github.bulixengine.web.CSSRuleList;
import io.github.bulixengine.web.CSSStyleRule;
import io.github.bulixengine.web.CSSStyleSheet;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Window;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 構築されたシート（CSSOM §6.1 {@code new CSSStyleSheet()}・{@code insertRule}・{@code deleteRule}・{@code replaceSync}・{@code disabled}）と
 * {@code document.adoptedStyleSheets}（採用の順・共有の更新・作った文書だけが採用できる）の動作（BX-361A）。
 */
class ConstructedStyleSheetTest {

    private static final String PAGE = "<html><body style='margin:0'><div id='box' class='a b'>x</div></body></html>";

    private static View view() {
        return BulixEngine.html(PAGE).size(200, 100).build();
    }

    private static String color(Window w) {
        return w.getComputedStyle(w.getDocument().getElementById("box")).getPropertyValue("color");
    }

    @Test
    void insertDeleteAndReplaceEditTheRuleList() {
        try (View s = view()) {
            CSSStyleSheet sheet = s.window().newCSSStyleSheet();
            assertEquals(0, sheet.getCssRules().getLength());
            assertEquals(0, sheet.insertRule(".a { color: red; }", 0));
            assertEquals(0, sheet.insertRule(".b { color: blue; }"), "index を省くと先頭");
            assertEquals(2, sheet.insertRule(".c { width: 1px; }", 2));
            CSSRuleList rules = sheet.getCssRules();
            assertEquals(3, rules.getLength());
            CSSStyleRule first = assertInstanceOf(CSSStyleRule.class, rules.item(0));
            assertEquals(".b", first.getSelectorText());
            assertEquals("blue", first.getStyle().getPropertyValue("color"));
            assertEquals(CSSRule.STYLE_RULE, first.getType());
            assertSame(sheet, first.getParentStyleSheet());
            assertNull(rules.item(3));

            DOMException range = assertThrows(DOMException.class, () -> sheet.insertRule(".d { color: red; }", 4));
            assertEquals("IndexSizeError", range.getName());
            assertEquals("SyntaxError", assertThrows(DOMException.class, () -> sheet.insertRule("", 0)).getName(), "規則が無い");
            assertEquals("SyntaxError", assertThrows(DOMException.class, () -> sheet.insertRule(".x { color: red; } .y { color: red; }", 0)).getName(),
                    "規則が 2 つ");
            assertEquals("SyntaxError", assertThrows(DOMException.class, () -> sheet.insertRule("@import url(x.css);", 0)).getName(),
                    "構築されたシートに @import は入れられない");
            assertEquals("NoModificationAllowedError",
                    assertThrows(DOMException.class, () -> first.getStyle().setProperty("color", "green")).getName(),
                    "規則の宣言は読むだけ（差異: 書き換えは規則の入れ替えで行う）");

            sheet.deleteRule(0);
            assertEquals(".a", ((CSSStyleRule) sheet.getCssRules().item(0)).getSelectorText());
            assertNull(first.getParentStyleSheet(), "外した規則はシートから離れる");
            assertEquals("IndexSizeError", assertThrows(DOMException.class, () -> sheet.deleteRule(5)).getName());

            sheet.replaceSync(".x { color: red; } @import url(y.css); .y { color: blue; }");
            assertEquals(2, sheet.getCssRules().getLength(), "replaceSync は @import を捨てる");
        }
    }

    @Test
    void adoptedSheetsApplyInOrderAndFollowSharedUpdates() {
        try (View s = view()) {
            Window w = s.window();
            Document doc = w.getDocument();
            CSSStyleSheet red = w.newCSSStyleSheet();
            red.replaceSync(".a { color: rgb(255, 0, 0); }");
            CSSStyleSheet blue = w.newCSSStyleSheet();
            blue.replaceSync(".b { color: rgb(0, 0, 255); }");
            assertEquals("rgb(0, 0, 0)", color(w));

            doc.setAdoptedStyleSheets(List.of(red, blue));
            assertEquals("rgb(0, 0, 255)", color(w), "後に採用したシートが勝つ（同じ詳細度）");
            doc.setAdoptedStyleSheets(List.of(blue, red));
            assertEquals("rgb(255, 0, 0)", color(w), "順を入れ替えると勝ち負けも替わる");

            red.replaceSync(".a { color: rgb(0, 128, 0); }");
            assertEquals("rgb(0, 128, 0)", color(w), "採用中のシートの変更はすぐ効く（共有の更新）");
            red.setDisabled(true);
            assertEquals("rgb(0, 0, 255)", color(w), "無効にしたシートは効かない");
            red.setDisabled(false);

            List<CSSStyleSheet> got = doc.getAdoptedStyleSheets();
            assertEquals(List.of(blue, red), got);
            assertThrows(UnsupportedOperationException.class, () -> got.add(blue), "読んだ一覧は写し（差異: ObservableArray ではない）");
            List<CSSStyleSheet> next = new ArrayList<>(got);
            next.remove(red);
            doc.setAdoptedStyleSheets(next);
            assertEquals("rgb(0, 0, 255)", color(w), "外したシートは効かない");
        }
    }

    @Test
    void onlyTheConstructorDocumentMayAdoptASheet() {
        try (View a = view(); View b = view()) {
            CSSStyleSheet foreign = a.window().newCSSStyleSheet();
            Document other = b.window().getDocument();
            DOMException e = assertThrows(DOMException.class, () -> other.setAdoptedStyleSheets(List.of(foreign)));
            assertEquals("NotAllowedError", e.getName());
            assertTrue(other.getAdoptedStyleSheets().isEmpty(), "断ったら一覧は変えない");
            assertFalse(foreign.isDisabled());
        }
    }
}
