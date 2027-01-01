package io.github.bulixengine.core.l2_document.dom.document_object;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.function.BiConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 既に同じ親の子である節を渡す木の操作（DOM Standard §4.2.3 の replace・pre-insert の「参照が node なら node の次の兄弟」と、§4.2.8 の
 * viable な兄弟）。どの操作も、渡した節が基準の節になっても残りの並びを変えない。
 */
class SiblingMoveTest {
    /** 子 a〜e を持つ親に {@code op} を掛けた後の並び（{@code op} は親と、名前で引いた子の配列を受け取る）。 */
    private static String after(BiConsumer<HtmlElement, HtmlElement[]> op) {
        HtmlElement parent = HtmlElement.create("div");
        HtmlElement[] c = new HtmlElement[5];
        for (int i = 0; i < c.length; i++) {
            c[i] = HtmlElement.create("i");
            c[i].setAttribute("id", String.valueOf((char) ('a' + i)));
            parent.appendChild(c[i]);
        }
        op.accept(parent, c);
        return order(parent);
    }

    private static String order(HtmlNode parent) {
        StringBuilder sb = new StringBuilder();
        for (HtmlNode n : parent.children()) {
            sb.append(n.getAttribute("id"));
            assertEquals(parent, n.getParentNode());
        }
        return sb.toString();
    }

    @Test
    void afterWithTheNextSiblingsKeepsTheOrder() {
        assertEquals("abcde", after((p, c) -> c[0].after(c[1])));
        assertEquals("abcde", after((p, c) -> c[0].after(c[1], c[2])));
        assertEquals("acbde", after((p, c) -> c[0].after(c[2], c[1])));
        assertEquals("bcade", after((p, c) -> c[2].after(c[0])));
        assertEquals("acbde", after((p, c) -> c[0].after(c[0], c[2])), "自分も渡せる");
    }

    @Test
    void beforeWithSiblingsKeepsTheOrder() {
        assertEquals("abcde", after((p, c) -> c[1].before(c[0])));
        assertEquals("abcde", after((p, c) -> c[1].before(c[0], c[1])));
        assertEquals("bacde", after((p, c) -> c[1].before(c[1], c[0])));
        assertEquals("abdce", after((p, c) -> c[2].before(c[3])));
    }

    @Test
    void replaceWithSiblingsPutsThemInThePlaceOfTheNode() {
        assertEquals("bcde", after((p, c) -> c[0].replaceWith(c[1])));
        assertEquals("cbde", after((p, c) -> c[0].replaceWith(c[2], c[1])));
        assertEquals("abcde", after((p, c) -> c[1].replaceWith(c[1], c[2])));
        assertEquals("acde", after((p, c) -> c[1].replaceWith()));
        assertEquals("acbde", after((p, c) -> c[1].replaceWith(c[2], c[1])));
    }

    @Test
    void insertBeforeAndReplaceChildSkipTheMovedNode() {
        assertEquals("abcde", after((p, c) -> p.insertBefore(c[1], c[1])));
        assertEquals("bcde", after((p, c) -> p.replaceChild(c[1], c[0])));
        assertEquals("acde", after((p, c) -> p.replaceChild(c[0], c[1])));
        assertEquals("abcde", after((p, c) -> p.replaceChild(c[1], c[1])));
    }

    @Test
    void prependAndReplaceChildrenAcceptTheirOwnChildren() {
        assertEquals("abcde", after((p, c) -> p.prepend(c[0], c[1])));
        assertEquals("bacde", after((p, c) -> p.prepend(c[1], c[0])));
        assertEquals("cab", after((p, c) -> p.replaceChildren(c[2], c[0], c[1])));
    }

    /** 入れられない節を渡した操作は、今の子を外す前に断る。 */
    @Test
    void aRefusedReplacementLeavesTheChildrenInPlace() {
        HtmlElement parent = HtmlElement.create("div");
        HtmlElement a = HtmlElement.create("i"), b = HtmlElement.create("i");
        a.setAttribute("id", "a");
        b.setAttribute("id", "b");
        parent.appendChild(a);
        parent.appendChild(b);
        List<Node> refused = new ArrayList<>(List.of(parent));
        assertThrows(DOMException.class, () -> parent.replaceChildren(refused.toArray(new Node[0])));
        assertEquals("ab", order(parent));
        assertThrows(DOMException.class, () -> a.replaceWith(parent));
        assertEquals("ab", order(parent));
    }

    /** 文書の子の入れ替えは、先に外れる今の子を数えずに検証する（DOM §4.2.6 replaceChildren の 2。WPT の pre-insertion-validation-hierarchy.js）。 */
    @Test
    void aDocumentsRootCanBeReplaced() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement first = HtmlElement.create("html"), second = HtmlElement.create("html"), third = HtmlElement.create("html");
        doc.appendChild(first);
        doc.replaceChildren(second);
        assertEquals(List.of(second), doc.children());
        HtmlNode fragment = (HtmlNode) doc.createDocumentFragment();
        fragment.appendChild(third);
        doc.replaceChildren(fragment);
        assertEquals(List.of(third), doc.children());
        third.replaceWith(first);
        assertEquals(List.of(first), doc.children());
        assertThrows(DOMException.class, () -> doc.appendChild(second), "2 つ目の根は足せない");
    }

    /** 渡した節の要素は合わせて数える（1 つずつなら入る 2 つの根を、今の根を外す前に断る）。 */
    @Test
    void twoRootsAreRefusedBeforeTheCurrentRootIsRemoved() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement root = HtmlElement.create("html"), a = HtmlElement.create("html"), b = HtmlElement.create("html");
        doc.appendChild(root);
        assertThrows(DOMException.class, () -> doc.replaceChildren(a, b));
        assertEquals(List.of(root), doc.children());
        assertThrows(DOMException.class, () -> root.replaceWith(a, b));
        assertEquals(List.of(root), doc.children());
        HtmlNode fragment = (HtmlNode) doc.createDocumentFragment();
        fragment.appendChild(a);
        fragment.appendChild(b);
        assertThrows(DOMException.class, () -> doc.replaceChildren(fragment));
        assertEquals(List.of(root), doc.children());
        assertEquals(List.of(a, b), fragment.children(), "断られた断片も元のまま");
    }
}
