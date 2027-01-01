package io.github.bulixengine.core.l2_document.css.selector_matching;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.core.l2_document.dom.InteractionState;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 解いたセレクタの記憶の置き場（BX-330 ③）: {@code querySelector}・{@code matches} が解いたセレクタは文書ごとの {@link SelectorQueryCache} が
 * 覚え、プロセスに 1 つの static の表（旧 {@code SelectorEngine#SELECTOR_CACHE}）は持たない。記憶は上限で止まり、記憶の有無で答えは変わらない。
 */
class SelectorQueryCacheTest {

    private static HtmlDocument doc(String html) {
        HtmlNode n = HtmlParser.parseDocument("<html><body>" + html + "</body></html>");
        return assertInstanceOf(HtmlDocument.class, n);
    }

    private static InteractionState state(HtmlDocument d) {
        return assertInstanceOf(InteractionState.class, d.interactionState());
    }

    @Test
    @DisplayName("文書は解いたセレクタを覚えて同じ値を返し、別の文書とは記憶を共有しない")
    void theDocumentRemembersParsedSelectorsUpToTheLimit() {
        HtmlDocument a = doc("<div><p class=k id=x></p><p class=k></p></div>");
        HtmlDocument b = doc("<p class=k></p>");
        List<Selector> first = state(a).selectors("p.k");
        assertSame(first, state(a).selectors("p.k"), "同じ文書の 2 度目は覚えた値");
        assertNotSame(first, state(b).selectors("p.k"), "別の文書は自分で解く（プロセスで共有しない）");
        assertEquals(2, a.querySelectorAll("p.k").getLength());
        assertEquals("x", a.querySelector("p.k").getAttribute("id"));
        assertEquals(1, b.querySelectorAll("p.k").getLength());
        assertThrows(DOMException.class, () -> a.querySelector("p["), "解けないセレクタは覚えても SyntaxError");
        assertThrows(DOMException.class, () -> a.querySelector("p["), "2 度目も SyntaxError");
    }

    @Test
    @DisplayName("記憶は上限 LIMIT で空にし、空にした後も答えは解き直した値と同じ")
    void theMemoryIsBoundedAndAnswersDoNotDependOnIt() {
        SelectorQueryCache c = new SelectorQueryCache();
        List<Selector> kept = c.get("div > p");
        for (int i = 0; i < SelectorQueryCache.LIMIT * 3; i++) {
            c.get(".c" + i);
            assertTrue(c.size() <= SelectorQueryCache.LIMIT, "上限を超えた: " + c.size());
        }
        assertNull(c.get("p["), "無効なリストは null");
        List<Selector> again = c.get("div > p");
        List<Selector> fresh = SelectorEngine.parse("div > p");
        assertEquals(fresh.size(), again.size());
        assertEquals(fresh.get(0).text(), again.get(0).text(), "記憶の有無で答えは変わらない");
        assertEquals(fresh.get(0).specificity(), again.get(0).specificity());
        assertNotSame(kept, again, "空にした後は解き直す");
    }

    @Test
    @DisplayName("セレクタの解析はプロセスに 1 つの記憶の表を持たない（§3.2 の凍結した例外を消した）")
    void noProcessWideSelectorMemory() {
        for (Class<?> c : new Class<?>[]{SelectorMatcher.class, SelectorEngine.class, SelectorQueryCache.class, SelectorParser.class}) {
            for (Field f : c.getDeclaredFields()) {
                if (!Modifier.isStatic(f.getModifiers())) continue;
                assertFalse(Map.class.isAssignableFrom(f.getType()), c.getSimpleName() + "#" + f.getName() + " は static の表");
            }
        }
    }
}
