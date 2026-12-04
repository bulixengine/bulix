package com.nishiyu.enderframelib.common;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.api.dom.StyleRule;
import com.nishiyu.enderframelib.core.dom.node.HtmlDocument;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * M3f-2（計画書 §1.16 の 2）: Java から採用した規則（{@link HtmlDocument#adoptStyleRules}）は不変の値（採用した CSS）として持ち、文書は
 * シートを作ったときの値と {@code ==} で比べてシートを作り直す（以前は採用の版の数を比べていた）。
 */
class AdoptedRulesSheetTest {

    private static List<StyleRule> red(String selector) {
        return List.of(new StyleRule(selector, List.of(new StyleRule.Declaration("color", "red"))));
    }

    @Test
    void adoptingRulesMakesTheSheetStaleUntilItIsRebuilt() {
        Document doc = DocumentLoader.parseDocument("<p class=x>x</p>", null, 400, 300);
        HtmlDocument hd = (HtmlDocument) doc.root;
        assertFalse(doc.adoptedRulesChanged(), "採用が無ければシートは新しい");

        hd.adoptStyleRules("x-style", red(".x"));
        assertTrue(doc.adoptedRulesChanged(), "採用したらシートが古い");
        var before = doc.sheet.rules();
        doc.rebuildSheet(400, 300, 1f);
        assertFalse(doc.adoptedRulesChanged(), "作り直したら新しい");
        assertNotSame(before, doc.sheet.rules());
        assertTrue(doc.sheet.rules().stream().anyMatch(r -> r.selector.equals(".x")), "採用した規則がシートに入る");

        hd.adoptStyleRules("x-style", red(".x"));
        assertFalse(doc.adoptedRulesChanged(), "同じ持ち主の同じ規則は採用し直さない");
        hd.adoptStyleRules("y-style", red(".y"));
        assertTrue(doc.adoptedRulesChanged(), "別の持ち主の規則は新しい採用");
    }
}
