package io.github.bulixengine.web.documents_and_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.DocumentFragment;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.EventInit;
import io.github.bulixengine.web.HTMLCollection;
import io.github.bulixengine.web.MutationObserver;
import io.github.bulixengine.web.MutationObserverInit;
import io.github.bulixengine.web.MutationRecord;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.NodeList;
import io.github.bulixengine.web.Text;
import io.github.bulixengine.web.Window;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 木の同一性・構造と、失敗した変更の例外と副作用（計画書 §2.5 の BX-361B「同一性・構造」「例外と副作用」）。公開 API だけを使う
 * （{@code ContractTestsUsePublicApiOnlyTest} が見張る）。期待値は WHATWG DOM §4.2.3（変更のアルゴリズム）・§4.2.10（集まり）。
 */
class DomTreeContractTest {

    private static View view(String body) {
        return BulixEngine.html("<html><body>" + body + "</body></html>").size(200, 100).manualTime().build();
    }

    /** 計画書 §2.5 の BX-361B の例: 生きた {@code children} と、取った時点の構成を保つ {@code querySelectorAll}。 */
    @Test
    void liveChildrenAndStaticQueryResults() {
        try (View view = view("<ul id='list'></ul>")) {
            Document document = view.window().getDocument();
            Element list = document.getElementById("list");
            HTMLCollection children = list.getChildren();
            NodeList childNodes = list.getChildNodes();
            NodeList matches = list.querySelectorAll("li");
            HTMLCollection byTag = list.getElementsByTagName("li");
            Element item = document.createElement("li");
            item.setTextContent("保存");
            list.append(item);
            assertSame(item, list.querySelector("li"), "検索は同じ節を返す");
            assertSame(item, children.item(0));
            assertEquals(1, children.getLength(), "children は生きている");
            assertEquals(1, childNodes.getLength(), "childNodes は生きている");
            assertEquals(1, byTag.getLength(), "getElementsByTagName は生きている");
            assertEquals(0, matches.getLength(), "querySelectorAll は取った時点の構成を保つ");
            assertEquals(1, list.querySelectorAll("li").getLength(), "取り直せば今の構成");
            item.remove();
            assertEquals(0, children.getLength());
            assertEquals(0, childNodes.getLength());
            assertEquals(0, byTag.getLength());
            assertNull(item.getParentNode());
            assertFalse(item.isConnected());
        }
    }

    /** 移動は同じ節を動かし（前の親から外れる）、複製は別の節を作る。id の照会・検索は動かした同じ節を返す。 */
    @Test
    void movingKeepsIdentityAndCloningMakesANewNode() {
        try (View view = view("<div id='a'><span id='s' class='k'>t</span></div><div id='b'></div>")) {
            Document document = view.window().getDocument();
            Element a = document.getElementById("a"), b = document.getElementById("b"), s = document.getElementById("s");
            assertSame(s, b.appendChild(s), "appendChild は渡した節を返す");
            assertSame(b, s.getParentNode());
            assertEquals(0, a.getChildElementCount(), "前の親から外れる");
            assertSame(s, document.getElementById("s"), "動かしても同じ節");
            assertSame(s, document.querySelector(".k"));
            assertSame(s, b.getFirstElementChild());

            Node clone = s.cloneNode(true);
            assertNotSame(s, clone, "複製は別の節");
            assertTrue(clone instanceof Element);
            Element c = (Element) clone;
            assertNull(c.getParentNode(), "複製は親を持たない");
            assertFalse(c.isConnected());
            assertSame(document, c.getOwnerDocument());
            assertEquals(s.getOuterHTML(), c.getOuterHTML(), "深い複製は属性と子を写す");
            assertNotSame(s.getFirstChild(), c.getFirstChild(), "子も別の節");
            assertEquals(0, ((Element) s.cloneNode(false)).getChildNodes().getLength(), "浅い複製は子を写さない");
            a.appendChild(c);
            assertSame(c, document.getElementById("s"), "同じ id では木の順で最初の節（a の中の複製が b の中の元より前）");
            assertSame(c, a.querySelector("#s"));
            assertSame(s, b.querySelector("#s"));
        }
    }

    /**
     * 文書の複製の子孫は複製した文書に属する（DOM §4.4 clone a node: 文書の複製はそれ自身を子孫の文書にする）。別の文書へ挿入した節は
     * その文書に属する（DOM §4.2.3 insert の adopt）。
     */
    @Test
    void clonedAndInsertedNodesBelongToTheirNewDocument() {
        try (View a = view("<div id='x'><b id='y'>y</b></div>"); View b = view("<div id='target'></div>")) {
            Document docA = a.window().getDocument(), docB = b.window().getDocument();
            Document copy = (Document) docA.cloneNode(true);
            Element y = copy.getElementById("y");
            assertNotSame(docA.getElementById("y"), y);
            assertSame(copy, y.getOwnerDocument(), "文書の複製の子孫は複製に属する");
            assertSame(copy, ((Element) y.cloneNode(true)).getOwnerDocument(), "その子孫の複製も");

            Element fromA = docA.createElement("i");
            Element clonedFromA = (Element) docA.getElementById("x").cloneNode(true);
            Element target = docB.getElementById("target");
            target.append(fromA, clonedFromA);
            assertSame(docB, fromA.getOwnerDocument(), "別の文書へ挿入した節はその文書に属する");
            assertSame(docB, clonedFromA.getOwnerDocument());
            assertSame(docB, clonedFromA.getFirstChild().getOwnerDocument());
            List<String> log = new ArrayList<>();
            b.window().addEventListener("ping", e -> log.add("window-b"));
            fromA.dispatchEvent(b.window().newEvent("ping", new EventInit().setBubbles(true)));
            assertEquals(List.of("window-b"), log, "挿入した文書の Window まで泡立つ");
        }
    }

    /** 断片を挿入すると中身が動き、断片は空になる（DOM §4.2.3 insert）。 */
    @Test
    void insertingAFragmentMovesItsChildren() {
        try (View view = view("<ol id='o'><li id='last'>z</li></ol>")) {
            Document document = view.window().getDocument();
            Element o = document.getElementById("o"), last = document.getElementById("last");
            DocumentFragment f = document.createDocumentFragment();
            Element x = document.createElement("li"), y = document.createElement("li");
            f.append(x, y);
            assertSame(f, o.insertBefore(f, last));
            assertEquals(0, f.getChildNodes().getLength(), "断片は空になる");
            assertSame(x, o.getChildren().item(0));
            assertSame(y, o.getChildren().item(1));
            assertSame(last, o.getChildren().item(2));
            assertSame(o, x.getParentNode());
        }
    }

    /** 失敗した変更は {@link DOMException} の名前で知らせ、木を変えず、変更の通知も出さない（DOM §4.2.3 ensure pre-insert validity）。 */
    @Test
    void failedMutationsThrowTheNamedExceptionAndChangeNothing() {
        try (View view = view("<div id='p'><span id='c'>c</span></div><div id='q'><i id='m'>m</i></div>")) {
            Window window = view.window();
            Document document = window.getDocument();
            Element p = document.getElementById("p"), c = document.getElementById("c"), q = document.getElementById("q"), m = document.getElementById("m");
            List<MutationRecord> records = new ArrayList<>();
            MutationObserver observer = window.newMutationObserver((list, obs) -> records.addAll(list));
            observer.observe(document.getBody(), MutationObserverInit.builder().childList(true).subtree(true).build());
            String before = document.getBody().getOuterHTML();

            assertDomError("HierarchyRequestError", () -> p.appendChild(p), "自分自身");
            assertDomError("HierarchyRequestError", () -> c.appendChild(p), "祖先を子孫へ");
            assertDomError("HierarchyRequestError", () -> p.insertBefore(document.getBody(), c), "祖先を子孫へ（insertBefore）");
            assertDomError("HierarchyRequestError", () -> p.appendChild(document), "文書は子にならない");
            assertDomError("NotFoundError", () -> p.removeChild(m), "子でない節の削除");
            assertDomError("NotFoundError", () -> p.insertBefore(m, document.createElement("b")), "子でない参照の節");
            assertDomError("NotFoundError", () -> p.replaceChild(document.createElement("b"), m), "子でない節の置き換え");
            assertDomError("HierarchyRequestError", () -> p.replaceChild(p, c), "自分自身で置き換え");

            assertSame(q, m.getParentNode(), "検査に落ちた挿入は、挿入する節を前の親から外さない");
            assertEquals(before, document.getBody().getOuterHTML(), "木は変わらない");
            view.frame(16, false); // 次の機会に渡す（例外の前後で通知の件数が変わらないこと）
            assertEquals(List.of(), records, "失敗した変更は通知を出さない");

            p.appendChild(m); // 対照: 成功した移動は 2 件（前の親から外す・挿入する）
            view.frame(32, false);
            assertEquals(2, records.size(), "成功した移動の通知");
            assertSame(m, records.get(0).getRemovedNodes().item(0));
            assertSame(m, records.get(1).getAddedNodes().item(0));
            observer.disconnect();
        }
    }

    /** 文字の操作は同じ Text の中身を変え、{@code splitText} は後ろを新しい Text にして次の兄弟へ置く（DOM §4.10・§4.11）。 */
    @Test
    void characterDataOperationsKeepTheSameTextNode() {
        try (View view = view("<p id='p'>abcdef</p>")) {
            Document document = view.window().getDocument();
            Element p = document.getElementById("p");
            Text t = (Text) p.getFirstChild();
            t.appendData("g");
            t.deleteData(0, 1);
            t.insertData(0, "X");
            t.replaceData(1, 2, "-");
            assertSame(t, p.getFirstChild(), "同じ節のまま中身が変わる");
            assertEquals("X-defg", p.getTextContent());
            assertDomError("IndexSizeError", () -> t.deleteData(99, 1), "長さを越える位置");
            assertEquals("X-defg", t.getData(), "例外の後も中身は変わらない");
            Text tail = t.splitText(2);
            assertNotSame(t, tail);
            assertSame(t, p.getFirstChild(), "前半は元の節");
            assertSame(tail, t.getNextSibling(), "後半は次の兄弟");
            assertEquals("X-", t.getData());
            assertEquals("defg", tail.getData());
            assertEquals("X-defg", tail.getWholeText());
        }
    }

    static void assertDomError(String name, Runnable op, String what) {
        DOMException e = assertThrows(DOMException.class, op::run, what);
        assertEquals(name, e.getName(), what);
    }
}
