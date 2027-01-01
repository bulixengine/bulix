package io.github.bulixengine.core.l5_host.document_loading;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-285（計画書 §1.16 の 2）・BX-361A: 文書が採用したシート（{@code adoptedStyleSheets}）の CSS は不変の値として持ち、文書はシートを作ったときの値と
 * {@code ==} で比べてシートを作り直す。採用したシートの中身を変えても、採用の一覧を替えても古くなり、同じ中身なら古くならない。
 */
class AdoptedRulesSheetTest {

    @Test
    void adoptingSheetsMakesTheStyleSheetStaleUntilItIsRebuilt() {
        Document doc = DocumentLoader.parseDocument("<p class=x>x</p>", null, 400, 300);
        HtmlDocument hd = (HtmlDocument) doc.root;
        assertFalse(doc.sheetSourcesChanged(), "採用が無ければシートは新しい");

        CSSStyleSheet sheet = hd.window().newCSSStyleSheet();
        sheet.replaceSync(".x { color: red; }");
        assertFalse(doc.sheetSourcesChanged(), "採用していないシートの中身は文書に効かない");
        hd.setAdoptedStyleSheets(List.of(sheet));
        assertTrue(doc.sheetSourcesChanged(), "採用したらシートが古い");
        var before = doc.sheet.rules();
        assertTrue(doc.refreshSheetSources(400, 300, 1f));
        assertFalse(doc.sheetSourcesChanged(), "作り直したら新しい");
        assertNotSame(before, doc.sheet.rules());
        assertTrue(doc.sheet.rules().stream().anyMatch(r -> r.selector.equals(".x")), "採用した規則がシートに入る");

        hd.setAdoptedStyleSheets(List.of(sheet));
        assertFalse(doc.sheetSourcesChanged(), "同じ中身の採用し直しは古くしない");
        sheet.insertRule(".y { color: blue; }", 1);
        assertTrue(doc.sheetSourcesChanged(), "採用したシートの中身を変えると古い");
        assertTrue(doc.refreshSheetSources(400, 300, 1f));
        sheet.setDisabled(true);
        assertTrue(doc.sheetSourcesChanged(), "無効にしたシートは外れる");
        assertTrue(doc.refreshSheetSources(400, 300, 1f));
        assertFalse(doc.sheet.rules().stream().anyMatch(r -> r.selector.equals(".x")), "無効にしたシートの規則は効かない");
    }
}
