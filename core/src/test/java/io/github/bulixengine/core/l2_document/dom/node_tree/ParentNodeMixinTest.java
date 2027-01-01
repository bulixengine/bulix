package io.github.bulixengine.core.l2_document.dom.node_tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlDocumentFragment;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.api.dom.HTMLCollection;
import io.github.bulixengine.api.dom.NodeList;
import io.github.bulixengine.api.dom.Node;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

/**
 * 要素と文書の断片（と文書）の ParentNode の口は 1 つの実装を共有する（BX-357 B1。子の操作は {@link TreeOps}、タグ名・クラス名・セレクタの
 * 検索は {@code HtmlCollections}）。同じ手順を要素と断片の両方に掛けて結果が一致すること、タグ名・クラス名のコレクションは後の変更を映し
 * （ライブ）、{@code querySelectorAll} は検索した時点の一覧のままであることを確かめる。
 */
class ParentNodeMixinTest {

    private static HtmlDocument document() {
        HtmlDocument doc = new HtmlDocument();
        HtmlElement html = (HtmlElement) doc.createElement("html");
        doc.appendChild(html);
        html.appendChild(doc.createElement("body"));
        return doc;
    }

    private static HtmlElement el(HtmlDocument doc, String tag, String id, String cls) {
        HtmlElement e = (HtmlElement) doc.createElement(tag);
        e.setAttribute("id", id);
        if (cls != null) e.setAttribute("class", cls);
        return e;
    }

    private static List<String> ids(HtmlNode parent) {
        List<String> out = new ArrayList<>();
        for (HtmlNode c : parent.children()) out.add(c instanceof HtmlElement e ? e.getAttribute("id") : "#" + c.nodeType);
        return out;
    }

    /** 要素・断片のどちらにも同じ手順を掛け、子の並びと要素の子の口の答えを記録する。 */
    private static List<String> script(HtmlDocument doc, HtmlNode parent) {
        List<String> log = new ArrayList<>();
        assertNull(firstElement(parent));
        parent.appendChild(new HtmlText("t"));
        TreeOps.append(parent, el(doc, "p", "a", null), el(doc, "p", "b", null));
        TreeOps.prepend(parent, el(doc, "span", "x", null), el(doc, "span", "y", null));
        log.add(ids(parent).toString());
        log.add(firstElement(parent) + "," + lastElement(parent) + "," + TreeOps.childElementCount(parent));
        TreeOps.replaceChildren(parent, el(doc, "i", "z", null));
        log.add(ids(parent).toString());
        TreeOps.replaceChildren(parent);
        log.add(ids(parent).toString() + TreeOps.childElementCount(parent));
        return log;
    }

    private static String firstElement(HtmlNode parent) {
        return TreeOps.firstElementChild(parent) instanceof HtmlElement e ? e.getAttribute("id") : null;
    }

    private static String lastElement(HtmlNode parent) {
        return TreeOps.lastElementChild(parent) instanceof HtmlElement e ? e.getAttribute("id") : null;
    }

    @Test
    void elementAndFragmentShareTheChildOperations() {
        HtmlDocument doc = document();
        List<String> onElement = script(doc, (HtmlNode) doc.createElement("div"));
        List<String> onFragment = script(doc, (HtmlNode) doc.createDocumentFragment());
        assertEquals(List.of("[x, y, #TEXT, a, b]", "x,b,4", "[z]", "[]0"), onElement, "prepend は引数の順で先頭へ、テキストは数えない");
        assertEquals(onElement, onFragment, "要素と断片で同じ結果");
    }

    @Test
    void publicMethodsOfElementFragmentAndDocumentAgree() {
        HtmlDocument doc = document();
        HtmlElement div = (HtmlElement) doc.createElement("div");
        HtmlDocumentFragment frag = (HtmlDocumentFragment) doc.createDocumentFragment();
        for (Node parent : List.of(div, frag)) {
            HtmlNode p = (HtmlNode) parent;
            HtmlElement a = el(doc, "p", "a", null), b = el(doc, "p", "b", null);
            if (parent == div) {
                div.append(a);
                div.prepend(b);
            } else {
                frag.append(a);
                frag.prepend(b);
            }
            assertEquals(List.of("b", "a"), ids(p));
            assertSame(b, parent == div ? div.getFirstElementChild() : frag.getFirstElementChild());
            assertSame(a, parent == div ? div.getLastElementChild() : frag.getLastElementChild());
            assertEquals(2, parent == div ? div.getChildElementCount() : frag.getChildElementCount());
            if (parent == div) div.replaceChildren(a); else frag.replaceChildren(a);
            assertEquals(List.of("a"), ids(p));
        }
    }

    @Test
    void tagAndClassCollectionsAreLiveButQuerySelectorAllIsASnapshot() {
        HtmlDocument doc = document();
        HtmlElement body = (HtmlElement) doc.getBody();
        HtmlElement root = el(doc, "section", "root", null);
        body.appendChild(root);
        root.appendChild(el(doc, "p", "p1", "k m"));
        root.appendChild(el(doc, "div", "d1", "k"));

        check(root, n -> n.getElementsByTagName("p"), n -> n.getElementsByClassName(" m  k "), n -> n.querySelectorAll(".k"),
                () -> root.appendChild(el(doc, "p", "p2", "m k")));
        HtmlDocumentFragment frag = (HtmlDocumentFragment) doc.createDocumentFragment();
        frag.appendChild(el(doc, "p", "f1", "k m"));
        frag.appendChild(el(doc, "div", "f2", "k"));
        assertEquals(2, frag.querySelectorAll(".k").getLength());
        assertSame(frag.children().get(1), frag.querySelector("div.k"));

        HTMLCollection docTags = doc.getElementsByTagName("P");
        HTMLCollection empty = doc.getElementsByClassName("   ");
        HTMLCollection all = doc.getElementsByTagName(" * ");
        int allBefore = all.getLength();
        assertEquals(2, docTags.getLength(), "大文字・小文字を区別しない");
        assertEquals(0, empty.getLength(), "空のクラスの指定は空");
        body.appendChild(el(doc, "p", "late", "k m"));
        assertEquals(3, docTags.getLength(), "文書のコレクションもライブ");
        assertEquals(allBefore + 1, all.getLength());
        assertEquals(0, empty.getLength());
        assertEquals("p1", doc.querySelector("p.k").getAttribute("id"), "文書順で最初");
    }

    private static void check(HtmlElement root, Function<HtmlElement, HTMLCollection> byTag, Function<HtmlElement, HTMLCollection> byClass,
                              Function<HtmlElement, NodeList> query, Runnable change) {
        HTMLCollection tags = byTag.apply(root), classes = byClass.apply(root);
        NodeList snapshot = query.apply(root);
        assertEquals(1, tags.getLength());
        assertEquals(1, classes.getLength(), "全てのクラスを持つ要素だけ");
        assertEquals(2, snapshot.getLength());
        change.run();
        assertEquals(2, tags.getLength(), "タグ名のコレクションは後の変更を映す");
        assertEquals(2, classes.getLength(), "クラス名のコレクションは後の変更を映す");
        assertEquals(2, snapshot.getLength(), "querySelectorAll は検索した時点の一覧");
        assertEquals(3, query.apply(root).getLength());
        assertSame(root.getElementsByTagName("div").item(0), root.querySelector("div.k"));
    }
}
