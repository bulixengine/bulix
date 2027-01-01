package io.github.bulixengine.web.documents_and_elements;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.DocumentFragment;
import io.github.bulixengine.web.HTMLTemplateElement;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * {@code <template>} の不活性な中身（HTML §4.12.3。BX-365D で公開の型 {@link HTMLTemplateElement} を足した）。公開 API だけを使う。
 */
class TemplateContentTest {

    @Test
    void parsedChildrenGoToTheInertContentNotTheElement() {
        try (View v = BulixEngine.html("<html><body><template id=t><li id=row>a</li><li>b</li></template></body></html>")
                .size(200, 100).manualTime().build()) {
            v.frame(0, true);
            Document d = v.window().getDocument();
            HTMLTemplateElement t = assertInstanceOf(HTMLTemplateElement.class, d.getElementById("t"));
            assertEquals(0, t.getChildNodes().getLength(), "解析した子は要素の子にならない");
            DocumentFragment content = t.getContent();
            assertSame(content, t.getContent(), "同じ中身を返す");
            assertEquals(2, content.getChildElementCount());
            assertNull(d.getElementById("row"), "中身は文書の木に入らない");
            assertEquals("a", content.getFirstElementChild().getTextContent());
        }
    }

    @Test
    void createdTemplatesHaveContentAndOtherElementsAreNotTemplates() {
        try (View v = BulixEngine.html("<html><body><div id=d></div></body></html>").size(200, 100).manualTime().build()) {
            v.frame(0, true);
            Document d = v.window().getDocument();
            HTMLTemplateElement t = assertInstanceOf(HTMLTemplateElement.class, d.createElement("template"));
            t.setInnerHTML("<span>x</span>");
            assertEquals(1, t.getContent().getChildElementCount(), "innerHTML は中身へ入る");
            assertEquals(0, t.getChildNodes().getLength());
            assertEquals(false, d.getElementById("d") instanceof HTMLTemplateElement);
        }
    }
}
