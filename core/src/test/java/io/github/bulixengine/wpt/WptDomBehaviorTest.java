package io.github.bulixengine.wpt;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeBuild;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.wpt.WptHarness.WptCase;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static io.github.bulixengine.wpt.WptHarness.assertEqualsWpt;
import static io.github.bulixengine.wpt.WptHarness.assertFalseWpt;
import static io.github.bulixengine.wpt.WptHarness.assertTrueWpt;
import static io.github.bulixengine.wpt.WptHarness.test;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.Viewport;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;

/**
 * WPT の dom/ 領域から採用した testharness.js ケースの移植テスト。
 *
 * <p>各テストケースは {@link WptCase} で WPT の相対パスと固定コミット SHA に紐づき、
 * 仕様どおりの振る舞い（DOM Standard）を JUnit で検証する。
 *
 * <p><b>JUnit への移植であり、WPT の原文を動かした証拠ではない</b>（計画書 §2.5 の BX-361B）: 内部の型（{@code core.l2_document.dom.node_tree}）を
 * 直に使う。公開 API で DOM の動作を固定する契約は {@code api.dom} の {@code *ContractTest}（{@code WebContractTestsUsePublicApiTest} が
 * 内部の型を名指さないことを見る）、原文の実行は BX-361C。
 */
public class WptDomBehaviorTest extends WptBehaviorTest {

    // DOM Standard §4.4 Node 定数
    private static final short ELEMENT_NODE = 1;
    private static final short TEXT_NODE = 3;
    private static final short DOCUMENT_NODE = 9;

    @Test
    @DisplayName("dom/nodes/Node-nodeType.html")
    @WptCase(
            path = "dom/nodes/Node-nodeType.html",
            sha = WptHarness.PINNED_SHA,
            description = "nodeType constant values and mapping for Element, Text, and Root"
    )
    public void testNodeNodeType() {
        test("Element nodeType must be 1", () -> {
            HtmlNode element = HtmlElement.create("div");
            assertEqualsWpt(NodeType.ELEMENT, element.nodeType, "element.nodeType must be ELEMENT");
            short typeNumber = element.nodeType == NodeType.ELEMENT ? ELEMENT_NODE : 0;
            assertEqualsWpt(ELEMENT_NODE, typeNumber, "element.nodeType must match ELEMENT_NODE (1)");
        });

        test("Text nodeType must be 3", () -> {
            HtmlNode textNode = new HtmlText("sample text");
            assertEqualsWpt(NodeType.TEXT, textNode.nodeType, "textNode.nodeType must be TEXT");
            short typeNumber = textNode.nodeType == NodeType.TEXT ? TEXT_NODE : 0;
            assertEqualsWpt(TEXT_NODE, typeNumber, "textNode.nodeType must match TEXT_NODE (3)");
        });

        test("Document root nodeType must be ROOT/DOCUMENT", () -> {
            HtmlNode root = new HtmlNode(NodeType.ROOT, "root");
            assertEqualsWpt(NodeType.ROOT, root.nodeType, "root.nodeType must be ROOT");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-nodeName.html")
    @WptCase(
            path = "dom/nodes/Node-nodeName.html",
            sha = WptHarness.PINNED_SHA,
            description = "nodeName matches tag for element and #text for text node"
    )
    public void testNodeNodeName() {
        test("Element nodeName should match its tagName", () -> {
            HtmlNode el = HtmlElement.create("SPAN");
            assertEqualsWpt("SPAN", el.tag, "Element tag should be preserved");
        });

        test("Text node nodeName should be #text", () -> {
            HtmlNode text = new HtmlText("hello");
            assertEqualsWpt("#text", text.tag, "Text node tag should be #text");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-contains.html")
    @WptCase(
            path = "dom/nodes/Node-contains.html",
            sha = WptHarness.PINNED_SHA,
            description = "Node.contains returns true for self and descendants, false for others"
    )
    public void testNodeContains() {
        HtmlNode parent = HtmlElement.create("div");
        HtmlNode child = HtmlElement.create("span");
        HtmlNode grandChild = new HtmlText("deep text");
        HtmlNode sibling = HtmlElement.create("p");

        parent.appendChild(child);
        child.appendChild(grandChild);

        test("A node should contain itself", () -> {
            assertTrueWpt(nodeContains(parent, parent), "parent contains parent");
            assertTrueWpt(nodeContains(child, child), "child contains child");
            assertTrueWpt(nodeContains(grandChild, grandChild), "grandChild contains grandChild");
        });

        test("A node should contain its direct child", () -> {
            assertTrueWpt(nodeContains(parent, child), "parent contains child");
            assertTrueWpt(nodeContains(child, grandChild), "child contains grandChild");
        });

        test("A node should contain its descendant", () -> {
            assertTrueWpt(nodeContains(parent, grandChild), "parent contains grandChild");
        });

        test("A node should not contain its parent or ancestor", () -> {
            assertFalseWpt(nodeContains(child, parent), "child does not contain parent");
            assertFalseWpt(nodeContains(grandChild, parent), "grandChild does not contain parent");
        });

        test("A node should not contain an unrelated node or null", () -> {
            assertFalseWpt(nodeContains(parent, sibling), "parent does not contain detached sibling");
            assertFalseWpt(nodeContains(parent, null), "parent does not contain null");
        });
    }

    @Test
    @DisplayName("dom/nodes/Element-hasAttribute.html")
    @WptCase(
            path = "dom/nodes/Element-hasAttribute.html",
            sha = WptHarness.PINNED_SHA,
            description = "Element.hasAttribute and getAttribute behavior"
    )
    public void testElementHasAttribute() {
        HtmlNode el = HtmlElement.create("div");

        test("Attributes should not be present initially", () -> {
            assertFalseWpt(el.hasAttribute("title"), "attribute 'title' initially absent");
            assertFalseWpt(el.hasAttribute("data-custom"), "attribute 'data-custom' initially absent");
        });

        test("Setting an attribute reflects in hasAttribute and getAttribute", () -> {
            NodeBuild.putAttribute(el, "title", "tooltip");
            assertTrueWpt(el.hasAttribute("title"), "attribute 'title' present after put");
            assertEqualsWpt("tooltip", el.getAttribute("title"), "attribute value matches");
        });

        test("Empty attribute value is still considered present", () -> {
            NodeBuild.putAttribute(el, "disabled", "");
            assertTrueWpt(el.hasAttribute("disabled"), "empty attribute is present");
            assertEqualsWpt("", el.getAttribute("disabled"), "empty attribute value is empty string");
        });

        test("Removing an attribute reflects in hasAttribute", () -> {
            NodeBuild.deleteAttribute(el, "title");
            assertFalseWpt(el.hasAttribute("title"), "attribute 'title' absent after remove");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-childNodes.html")
    @WptCase(
            path = "dom/nodes/Node-childNodes.html",
            sha = WptHarness.PINNED_SHA,
            description = "Child nodes collection, ordering, insertion, and removal"
    )
    public void testNodeChildNodes() {
        HtmlNode parent = HtmlElement.create("div");

        test("Newly created element has empty childNodes", () -> {
            assertEqualsWpt(0, parent.children().size(), "initial children count is 0");
        });

        HtmlNode first = HtmlElement.create("header");
        HtmlNode second = HtmlElement.create("main");
        HtmlNode third = HtmlElement.create("footer");

        test("appendChild adds nodes in order", () -> {
            parent.appendChild(first);
            parent.appendChild(second);
            parent.appendChild(third);

            assertEqualsWpt(3, parent.children().size(), "children count is 3");
            assertEqualsWpt(first, parent.children().get(0), "first child");
            assertEqualsWpt(second, parent.children().get(1), "second child");
            assertEqualsWpt(third, parent.children().get(2), "third child");
            assertEqualsWpt(parent, first.parent(), "child parent link established");
        });

        test("removeChild removes node and unlinks parent", () -> {
            parent.removeChild(second);
            assertEqualsWpt(2, parent.children().size(), "children count is now 2");
            assertEqualsWpt(first, parent.children().get(0), "first child remains");
            assertEqualsWpt(third, parent.children().get(1), "third child shifted to index 1");
            assertEqualsWpt(null, second.parent(), "removed child parent link cleared");
        });

        test("prependChild inserts node at the beginning", () -> {
            HtmlNode pre = HtmlElement.create("nav");
            parent.prependChild(pre);
            assertEqualsWpt(3, parent.children().size(), "children count is 3 after prepend");
            assertEqualsWpt(pre, parent.children().get(0), "prepended node is at index 0");
            assertEqualsWpt(first, parent.children().get(1), "previous index 0 shifted to 1");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-appendChild.html")
    @WptCase(
            path = "dom/nodes/Node-appendChild.html",
            sha = WptHarness.PINNED_SHA,
            description = "appendChild hierarchy validation, exceptions, and DocumentFragment expansion"
    )
    public void testNodeAppendChild() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement parent = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement child = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("span");

        test("appendChild throws HierarchyRequestError when inserting node into itself", () -> {
            WptHarness.assertThrowsDom("HierarchyRequestError", () -> parent.appendChild(parent),
                    "Inserting self must throw HierarchyRequestError");
        });

        test("appendChild throws HierarchyRequestError when inserting ancestor into descendant", () -> {
            parent.appendChild(child);
            WptHarness.assertThrowsDom("HierarchyRequestError", () -> child.appendChild(parent),
                    "Inserting ancestor must throw HierarchyRequestError");
        });

        test("appendChild on Document allows only one element", () -> {
            io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument doc = new io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument();
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement html = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("html");
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement secondHtml = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("html");

            doc.appendChild(html);
            assertEqualsWpt(html, doc.getDocumentElement(), "First element becomes documentElement");

            WptHarness.assertThrowsDom("HierarchyRequestError", () -> doc.appendChild(secondHtml),
                    "Inserting second element to Document must throw HierarchyRequestError");
            WptHarness.assertThrowsDom("HierarchyRequestError", () -> doc.appendChild(new HtmlText("text")),
                    "Inserting text node directly to Document must throw HierarchyRequestError");
        });

        test("appendChild with DocumentFragment unpacks all children", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlDocumentFragment frag = new io.github.bulixengine.core.l2_document.dom.html_elements.HtmlDocumentFragment();
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement f1 = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("b");
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement f2 = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("i");
            frag.appendChild(f1);
            frag.appendChild(f2);

            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement container = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("p");
            container.appendChild(frag);

            assertEqualsWpt(2, container.getChildNodes().getLength(), "Fragment children unpacked into container");
            assertEqualsWpt(f1, container.getFirstChild(), "First unpacked child");
            assertEqualsWpt(f2, container.getLastChild(), "Second unpacked child");
            assertEqualsWpt(container, f1.getParentNode(), "Parent of unpacked child updated");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-insertBefore.html")
    @WptCase(
            path = "dom/nodes/Node-insertBefore.html",
            sha = WptHarness.PINNED_SHA,
            description = "insertBefore reference child validation and positioning"
    )
    public void testNodeInsertBefore() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement parent = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement existing = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("span");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement unrelated = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("p");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement inserted = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("b");

        parent.appendChild(existing);

        test("insertBefore throws NotFoundError if refChild is not a child of parent", () -> {
            WptHarness.assertThrowsDom("NotFoundError", () -> parent.insertBefore(inserted, unrelated),
                    "RefChild not in parent must throw NotFoundError");
        });

        test("insertBefore with null refChild behaves like appendChild", () -> {
            parent.insertBefore(inserted, null);
            assertEqualsWpt(inserted, parent.getLastChild(), "Inserted at end when refChild is null");
        });

        test("insertBefore correctly places node before reference child", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement head = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("h1");
            parent.insertBefore(head, existing);
            assertEqualsWpt(head, parent.getFirstChild(), "Head inserted before existing");
            assertEqualsWpt(existing, head.getNextSibling(), "Head next sibling is existing");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-removeChild.html")
    @WptCase(
            path = "dom/nodes/Node-removeChild.html",
            sha = WptHarness.PINNED_SHA,
            description = "removeChild unlinking and NotFoundError"
    )
    public void testNodeRemoveChild() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement parent = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement child = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("span");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement stranger = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("b");

        parent.appendChild(child);

        test("removeChild throws NotFoundError when target is not a child", () -> {
            WptHarness.assertThrowsDom("NotFoundError", () -> parent.removeChild(stranger),
                    "Stranger not a child must throw NotFoundError");
        });

        test("removeChild unlinks parent and sibling links", () -> {
            io.github.bulixengine.api.dom.Node removed = parent.removeChild(child);
            assertEqualsWpt(child, removed, "Returned node is the removed child");
            assertEqualsWpt(null, child.getParentNode(), "Child parent unlinked");
            assertEqualsWpt(0, parent.getChildNodes().getLength(), "Parent childNodes empty");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-replaceChild.html")
    @WptCase(
            path = "dom/nodes/Node-replaceChild.html",
            sha = WptHarness.PINNED_SHA,
            description = "replaceChild node replacement and hierarchy validation"
    )
    public void testNodeReplaceChild() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement parent = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement oldChild = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("span");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement newChild = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("p");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement stranger = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("b");

        parent.appendChild(oldChild);

        test("replaceChild throws NotFoundError when oldChild is not a child", () -> {
            WptHarness.assertThrowsDom("NotFoundError", () -> parent.replaceChild(newChild, stranger),
                    "Stranger oldChild must throw NotFoundError");
        });

        test("replaceChild replaces oldChild with newChild", () -> {
            io.github.bulixengine.api.dom.Node replaced = parent.replaceChild(newChild, oldChild);
            assertEqualsWpt(oldChild, replaced, "Returned node is oldChild");
            assertEqualsWpt(null, oldChild.getParentNode(), "OldChild unlinked");
            assertEqualsWpt(newChild, parent.getFirstChild(), "NewChild in parent");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-compareDocumentPosition.html")
    @WptCase(
            path = "dom/nodes/Node-compareDocumentPosition.html",
            sha = WptHarness.PINNED_SHA,
            description = "compareDocumentPosition bitmask flags"
    )
    public void testNodeCompareDocumentPosition() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement root = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement a = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("a");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement b = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("b");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement c = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("c");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement disconnected = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("x");

        root.appendChild(a);
        a.appendChild(b);
        root.appendChild(c);

        test("Same node returns 0", () -> {
            assertEqualsWpt((short) 0, a.compareDocumentPosition(a), "Self compare is 0");
        });

        test("Disconnected nodes have DISCONNECTED flag", () -> {
            short pos = a.compareDocumentPosition(disconnected);
            assertTrueWpt((pos & io.github.bulixengine.api.dom.Node.DOCUMENT_POSITION_DISCONNECTED) != 0,
                    "Must have DOCUMENT_POSITION_DISCONNECTED flag");
        });

        test("Ancestor contains descendant", () -> {
            short rootToB = root.compareDocumentPosition(b);
            assertTrueWpt((rootToB & io.github.bulixengine.api.dom.Node.DOCUMENT_POSITION_CONTAINED_BY) != 0,
                    "Root contained by B direction is CONTAINED_BY | FOLLOWING");
            assertTrueWpt((rootToB & io.github.bulixengine.api.dom.Node.DOCUMENT_POSITION_FOLLOWING) != 0,
                    "B follows root");

            short bToRoot = b.compareDocumentPosition(root);
            assertTrueWpt((bToRoot & io.github.bulixengine.api.dom.Node.DOCUMENT_POSITION_CONTAINS) != 0,
                    "B contains root direction is CONTAINS | PRECEDING");
            assertTrueWpt((bToRoot & io.github.bulixengine.api.dom.Node.DOCUMENT_POSITION_PRECEDING) != 0,
                    "Root precedes B");
        });

        test("Sibling order", () -> {
            short aToC = a.compareDocumentPosition(c);
            assertTrueWpt((aToC & io.github.bulixengine.api.dom.Node.DOCUMENT_POSITION_FOLLOWING) != 0, "C follows A");
            short cToA = c.compareDocumentPosition(a);
            assertTrueWpt((cToA & io.github.bulixengine.api.dom.Node.DOCUMENT_POSITION_PRECEDING) != 0, "A precedes C");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-cloneNode.html")
    @WptCase(
            path = "dom/nodes/Node-cloneNode.html",
            sha = WptHarness.PINNED_SHA,
            description = "cloneNode shallow vs deep duplication and attribute/content copy"
    )
    public void testNodeCloneNode() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement parent = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        parent.setAttribute("id", "main");
        parent.setAttribute("data-test", "val");

        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement child = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("span");
        child.setTextContent("inner");
        parent.appendChild(child);

        test("Shallow clone copies attributes but not children", () -> {
            io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode shallow = parent.cloneNode(false);
            assertEqualsWpt("div", shallow.tag, "Tag preserved");
            assertEqualsWpt("main", shallow.getId(), "Id attribute preserved");
            assertEqualsWpt("val", shallow.getAttribute("data-test"), "Data attribute preserved");
            assertEqualsWpt(0, shallow.getChildNodes().getLength(), "No children in shallow clone");
            assertEqualsWpt(null, shallow.getParentNode(), "Clone has no parent");
        });

        test("Deep clone copies children recursively", () -> {
            io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode deep = parent.cloneNode(true);
            assertEqualsWpt(1, deep.getChildNodes().getLength(), "Child cloned in deep clone");
            io.github.bulixengine.api.dom.Node clonedChild = deep.getFirstChild();
            assertTrueWpt(clonedChild != child, "Child is a new object instance");
            assertEqualsWpt("inner", clonedChild.getTextContent(), "Child text content preserved");
            assertEqualsWpt(deep, clonedChild.getParentNode(), "Cloned child points to cloned parent");
        });
    }

    @Test
    @DisplayName("dom/nodes/Node-textContent.html")
    @WptCase(
            path = "dom/nodes/Node-textContent.html",
            sha = WptHarness.PINNED_SHA,
            description = "textContent getter and setter on Elements, Text, and Comments"
    )
    public void testNodeTextContent() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement div = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement p = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("p");
        HtmlText t1 = new HtmlText("Hello ");
        HtmlText t2 = new HtmlText("World");
        io.github.bulixengine.core.l2_document.dom.node_tree.HtmlComment comment = new io.github.bulixengine.core.l2_document.dom.node_tree.HtmlComment("a comment");

        div.appendChild(p);
        p.appendChild(t1);
        p.appendChild(comment);
        p.appendChild(t2);

        test("textContent concatenates descendant text and ignores comments", () -> {
            assertEqualsWpt("Hello World", div.getTextContent(), "Concatenated text without comment");
            assertEqualsWpt("a comment", comment.getTextContent(), "Comment textContent is its data");
        });

        test("textContent setter replaces all children with single Text node", () -> {
            div.setTextContent("New Content");
            assertEqualsWpt(1, div.getChildNodes().getLength(), "Replaced with single text node");
            assertTrueWpt(div.getFirstChild() instanceof io.github.bulixengine.api.dom.Text, "Child is a Text node");
            assertEqualsWpt("New Content", div.getTextContent(), "New content reflected");
        });
    }

    @Test
    @DisplayName("dom/nodes/ChildNode-remove.html")
    @WptCase(
            path = "dom/nodes/ChildNode-remove.html",
            sha = WptHarness.PINNED_SHA,
            description = "ChildNode methods: remove, before, after, replaceWith"
    )
    public void testChildNode() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement parent = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("ul");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement item1 = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("li");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement item2 = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("li");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement item3 = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("li");

        parent.appendChild(item1);
        parent.appendChild(item2);
        parent.appendChild(item3);

        test("remove() unlinks child from parent", () -> {
            item2.remove();
            assertEqualsWpt(2, parent.getChildNodes().getLength(), "Length after remove");
            assertEqualsWpt(item1, parent.getFirstChild(), "First remains item1");
            assertEqualsWpt(item3, parent.getLastChild(), "Last is now item3");
            assertEqualsWpt(null, item2.getParentNode(), "Removed item has null parent");
        });

        test("before() inserts node before this node", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement itemNew = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("li");
            item3.before(itemNew);
            assertEqualsWpt(3, parent.getChildNodes().getLength(), "Length after before()");
            assertEqualsWpt(itemNew, item3.getPreviousSibling(), "itemNew is previous sibling of item3");
        });

        test("after() inserts node after this node", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement itemAfter = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("li");
            item1.after(itemAfter);
            assertEqualsWpt(itemAfter, item1.getNextSibling(), "itemAfter is next sibling of item1");
        });

        test("replaceWith() replaces this node with target nodes", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement itemRepl = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("li");
            item1.replaceWith(itemRepl);
            assertEqualsWpt(itemRepl, parent.getFirstChild(), "itemRepl replaced item1");
            assertEqualsWpt(null, item1.getParentNode(), "item1 is unlinked");
        });
    }

    @Test
    @DisplayName("dom/nodes/ParentNode-append.html")
    @WptCase(
            path = "dom/nodes/ParentNode-append.html",
            sha = WptHarness.PINNED_SHA,
            description = "ParentNode methods: append, prepend, replaceChildren, children collection"
    )
    public void testParentNode() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement container = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement el1 = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("p");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement el2 = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("span");

        test("append() adds multiple nodes at end", () -> {
            container.append(el1, el2);
            assertEqualsWpt(2, container.getChildElementCount(), "Two element children");
            assertEqualsWpt(el1, container.getFirstElementChild(), "First element child");
            assertEqualsWpt(el2, container.getLastElementChild(), "Last element child");
        });

        test("prepend() adds nodes at beginning", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement el0 = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("h1");
            container.prepend(el0);
            assertEqualsWpt(3, container.getChildElementCount(), "Three element children");
            assertEqualsWpt(el0, container.getFirstElementChild(), "el0 is now first element child");
        });

        test("children HTMLCollection is live", () -> {
            io.github.bulixengine.api.dom.HTMLCollection children = container.getChildren();
            assertEqualsWpt(3, children.getLength(), "Initial live collection count");
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement extra = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("footer");
            container.appendChild(extra);
            assertEqualsWpt(4, children.getLength(), "Live collection reflects appended element");
        });

        test("replaceChildren() replaces all children", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement only = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("main");
            container.replaceChildren(only);
            assertEqualsWpt(1, container.getChildElementCount(), "One element child after replaceChildren");
            assertEqualsWpt(only, container.getFirstElementChild(), "Only child is 'only'");
        });
    }

    @Test
    @DisplayName("dom/nodes/Element-classList.html")
    @WptCase(
            path = "dom/nodes/Element-classList.html",
            sha = WptHarness.PINNED_SHA,
            description = "DOMTokenList operations and whitespace validation"
    )
    public void testElementClassList() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement el = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.api.dom.DOMTokenList list = el.getClassList();

        test("classList reflects class attribute", () -> {
            el.setAttribute("class", "alpha beta");
            assertEqualsWpt(2, list.getLength(), "Initial tokens count is 2");
            assertTrueWpt(list.contains("alpha"), "Contains alpha");
            assertTrueWpt(list.contains("beta"), "Contains beta");
        });

        test("add() updates attribute and ignores duplicates", () -> {
            list.add("gamma");
            assertEqualsWpt("alpha beta gamma", el.getAttribute("class"), "Attribute updated with gamma");
            list.add("alpha");
            assertEqualsWpt(3, list.getLength(), "Duplicates ignored");
        });

        test("remove() removes token", () -> {
            list.remove("beta");
            assertEqualsWpt("alpha gamma", el.getAttribute("class"), "Beta removed");
            assertFalseWpt(list.contains("beta"), "Does not contain beta");
        });

        test("toggle() adds if absent, removes if present", () -> {
            boolean added = list.toggle("delta");
            assertTrueWpt(added, "Toggle returns true on add");
            assertTrueWpt(list.contains("delta"), "Delta present");

            boolean removed = list.toggle("delta");
            assertFalseWpt(removed, "Toggle returns false on remove");
            assertFalseWpt(list.contains("delta"), "Delta absent");
        });

        test("replace() replaces token", () -> {
            boolean ok = list.replace("alpha", "omega");
            assertTrueWpt(ok, "Replace succeeds");
            assertFalseWpt(list.contains("alpha"), "Alpha removed");
            assertTrueWpt(list.contains("omega"), "Omega added");
        });

        test("Token with whitespace throws InvalidCharacterError", () -> {
            WptHarness.assertThrowsDom("InvalidCharacterError", () -> list.add("bad token"),
                    "Whitespace in token must throw InvalidCharacterError");
        });
    }

    @Test
    @DisplayName("dom/nodes/Element-style.html")
    @WptCase(
            path = "dom/nodes/Element-style.html",
            sha = WptHarness.PINNED_SHA,
            description = "CSSStyleDeclaration bidirectional sync with style attribute"
    )
    public void testElementStyle() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement el = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.api.cssom.CSSStyleDeclaration style = el.getStyle();

        test("style reflects initial attribute", () -> {
            el.setAttribute("style", "color: red; font-size: 14px;");
            assertEqualsWpt("red", style.getPropertyValue("color"), "color is red");
            assertEqualsWpt("14px", style.getPropertyValue("font-size"), "font-size is 14px");
        });

        test("setProperty() updates property and syncs to attribute", () -> {
            style.setProperty("margin", "10px");
            assertTrueWpt(el.getAttribute("style").contains("margin: 10px"), "margin added to style attribute");
            assertEqualsWpt("10px", style.getPropertyValue("margin"), "margin retrieved from style");
        });

        test("removeProperty() removes from style and attribute", () -> {
            style.removeProperty("color");
            assertEqualsWpt("", style.getPropertyValue("color"), "color removed");
            assertFalseWpt(el.getAttribute("style").contains("color:"), "color gone from attribute");
        });

        test("setCssText() parses declarations", () -> {
            style.setCssText("display: flex; opacity: 0.8;");
            assertEqualsWpt("flex", style.getPropertyValue("display"), "display is flex");
            assertEqualsWpt("0.8", style.getPropertyValue("opacity"), "opacity is 0.8");
        });
    }

    @Test
    @DisplayName("dom/nodes/Element-matches.html")
    @WptCase(
            path = "dom/nodes/Element-matches.html",
            sha = WptHarness.PINNED_SHA,
            description = "Element.matches, closest, and querySelector"
    )
    public void testElementMatches() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement container = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        container.setAttribute("class", "card active");
        container.setAttribute("id", "c1");

        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement btn = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("button");
        btn.setAttribute("class", "btn primary");
        container.appendChild(btn);

        test("matches() checks against selector", () -> {
            assertTrueWpt(container.matches("div.card"), "container matches div.card");
            assertTrueWpt(container.matches("#c1"), "container matches #c1");
            assertTrueWpt(btn.matches("div > button.primary"), "btn matches child selector");
            assertFalseWpt(btn.matches(".missing"), "btn does not match missing class");
        });

        test("closest() walks up tree", () -> {
            assertEqualsWpt(container, btn.closest(".card"), "closest card is container");
            assertEqualsWpt(btn, btn.closest("button"), "closest button from btn is btn itself");
            assertEqualsWpt(null, btn.closest(".unrelated"), "closest unrelated is null");
        });

        test("querySelector finds descendant", () -> {
            assertEqualsWpt(btn, container.querySelector("button.primary"), "querySelector finds btn");
        });
    }

    @Test
    @DisplayName("dom/nodes/Document-getElementById.html")
    @WptCase(
            path = "dom/nodes/Document-getElementById.html",
            sha = WptHarness.PINNED_SHA,
            description = "Document.getElementById O(1) index, dynamic insertion/removal, and ID attribute mutation"
    )
    public void testDocumentGetElementById() {
        io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument doc = new io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument();
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement html = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("html");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement body = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("body");
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement target = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("section");
        target.setAttribute("id", "special");

        doc.appendChild(html);
        html.appendChild(body);

        test("Element not found before insertion", () -> {
            assertEqualsWpt(null, doc.getElementById("special"), "Special not in doc yet");
        });

        test("Element registered in idMap upon insertion into Document", () -> {
            body.appendChild(target);
            assertEqualsWpt(target, doc.getElementById("special"), "Special found by id after append");
        });

        test("Changing id attribute updates idMap", () -> {
            target.setId("renamed");
            assertEqualsWpt(null, doc.getElementById("special"), "Old id unregistered");
            assertEqualsWpt(target, doc.getElementById("renamed"), "New id registered");
        });

        test("Removing element unregisters from idMap", () -> {
            target.remove();
            assertEqualsWpt(null, doc.getElementById("renamed"), "Removed element unregistered");
        });
    }

    @Test
    @DisplayName("dom/nodes/MutationObserver-childList.html")
    @WptCase(
            path = "dom/nodes/MutationObserver-childList.html",
            sha = WptHarness.PINNED_SHA,
            description = "MutationObserver childList, attributes, characterData, and subtree observation"
    )
    public void testMutationObserver() {
        io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement root = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
        io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument doc = new io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument();
        NodeBuild.bindDocument(root, doc);
        java.util.List<io.github.bulixengine.api.observer.MutationRecord> received = new java.util.ArrayList<>();

        io.github.bulixengine.api.observer.MutationObserver observer = doc.getDefaultView().newMutationObserver(
                (records, obs) -> received.addAll(records)
        );

        observer.observe(root, io.github.bulixengine.api.observer.MutationObserverInit.builder()
                .childList(true)
                .attributes(true)
                .attributeOldValue(true)
                .characterData(true)
                .subtree(true)
                .build());

        test("childList mutations recorded on append and remove", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement item = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("p");
            root.appendChild(item);

            java.util.List<io.github.bulixengine.api.observer.MutationRecord> records = observer.takeRecords();
            assertEqualsWpt(1, records.size(), "One mutation record for append");
            assertEqualsWpt("childList", records.get(0).getType(), "Type is childList");
            assertEqualsWpt(1, records.get(0).getAddedNodes().getLength(), "One added node");
            assertEqualsWpt(item, records.get(0).getAddedNodes().item(0), "Added node is item");

            root.removeChild(item);
            java.util.List<io.github.bulixengine.api.observer.MutationRecord> removeRecords = observer.takeRecords();
            assertEqualsWpt(1, removeRecords.size(), "One mutation record for remove");
            assertEqualsWpt(1, removeRecords.get(0).getRemovedNodes().getLength(), "One removed node");
        });

        test("attributes mutation records old value", () -> {
            root.setAttribute("title", "initial");
            root.setAttribute("title", "updated");

            java.util.List<io.github.bulixengine.api.observer.MutationRecord> attrRecords = observer.takeRecords();
            assertEqualsWpt(2, attrRecords.size(), "Two attribute records");
            assertEqualsWpt("attributes", attrRecords.get(1).getType(), "Type is attributes");
            assertEqualsWpt("title", attrRecords.get(1).getAttributeName(), "Attribute is title");
            assertEqualsWpt("initial", attrRecords.get(1).getOldValue(), "Old value preserved");
        });

        test("characterData mutation recorded on text modification", () -> {
            HtmlText text = new HtmlText("start");
            root.appendChild(text);
            observer.takeRecords(); // clear childList

            text.setData("changed");
            java.util.List<io.github.bulixengine.api.observer.MutationRecord> charRecords = observer.takeRecords();
            assertEqualsWpt(1, charRecords.size(), "One characterData record");
            assertEqualsWpt("characterData", charRecords.get(0).getType(), "Type is characterData");
        });

        test("disconnect stops observation", () -> {
            observer.disconnect();
            root.appendChild(io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("span"));
            java.util.List<io.github.bulixengine.api.observer.MutationRecord> postDisconnect = observer.takeRecords();
            assertEqualsWpt(0, postDisconnect.size(), "No records after disconnect");
        });
    }

    @Test
    @DisplayName("dom/events/EventTarget-addEventListener.html")
    @WptCase(
            path = "dom/events/EventTarget-addEventListener.html",
            sha = WptHarness.PINNED_SHA,
            description = "Verifies EventTarget addEventListener, deduplication, and removal lifecycle"
    )
    public void testEventTargetAddEventListener() {
        test("addEventListener and removeEventListener basic lifecycle", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement target = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
            java.util.concurrent.atomic.AtomicInteger count = new java.util.concurrent.atomic.AtomicInteger(0);
            io.github.bulixengine.api.event.EventListener listener = ev -> count.incrementAndGet();

            target.addEventListener("custom", listener);
            target.dispatchEvent(new io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent("custom", false, false));
            assertEqualsWpt(1, count.get(), "Listener called on dispatch");

            target.removeEventListener("custom", listener);
            target.dispatchEvent(new io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent("custom", false, false));
            assertEqualsWpt(1, count.get(), "Listener not called after removal");
        });

        test("duplicate listeners with same type, callback and capture are ignored", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement target = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
            java.util.concurrent.atomic.AtomicInteger count = new java.util.concurrent.atomic.AtomicInteger(0);
            io.github.bulixengine.api.event.EventListener listener = ev -> count.incrementAndGet();

            target.addEventListener("click", listener);
            target.addEventListener("click", listener); // duplicate

            target.dispatchEvent(new io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent("click", true, true));
            assertEqualsWpt(1, count.get(), "Duplicate listener only fires once");
        });
    }

    @Test
    @DisplayName("dom/events/Event-dispatch-order.html")
    @WptCase(
            path = "dom/events/Event-dispatch-order.html",
            sha = WptHarness.PINNED_SHA,
            description = "Verifies 3-phase event dispatch order: capture, target, and bubble"
    )
    public void testEventDispatchOrder() {
        test("3-phase dispatch: CAPTURING -> AT_TARGET -> BUBBLING", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement parent = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("div");
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement child = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("span");
            parent.appendChild(child);

            java.util.List<String> phases = new java.util.ArrayList<>();
            parent.addEventListener("test", ev -> phases.add("parent:capture"),
                    io.github.bulixengine.api.event.AddEventListenerOptions.builder().capture(true).build());
            parent.addEventListener("test", ev -> phases.add("parent:bubble"),
                    io.github.bulixengine.api.event.AddEventListenerOptions.builder().capture(false).build());
            child.addEventListener("test", ev -> phases.add("child:target"));

            child.dispatchEvent(new io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent("test", true, true));

            assertEqualsWpt(java.util.List.of("parent:capture", "child:target", "parent:bubble"), phases,
                    "Phases executed in correct standard order");
        });
    }

    @Test
    @DisplayName("dom/events/Event-stopImmediatePropagation.html")
    @WptCase(
            path = "dom/events/Event-stopImmediatePropagation.html",
            sha = WptHarness.PINNED_SHA,
            description = "Verifies stopImmediatePropagation halts subsequent listeners on current target"
    )
    public void testEventStopImmediatePropagation() {
        test("stopImmediatePropagation prevents further listener invocations on same target", () -> {
            io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement target = io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement.create("button");
            java.util.List<String> called = new java.util.ArrayList<>();

            target.addEventListener("click", ev -> {
                called.add("first");
                ev.stopImmediatePropagation();
            });
            target.addEventListener("click", ev -> called.add("second"));

            target.dispatchEvent(new io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent("click", true, true));

            assertEqualsWpt(java.util.List.of("first"), called, "Only first listener executed");
        });
    }

    /** DOM Standard の Node.contains(other) アルゴリズム */
    private static boolean nodeContains(HtmlNode node, HtmlNode other) {
        if (node == null || other == null) return false;
        for (HtmlNode cur = other; cur != null; cur = cur.parent()) {
            if (cur == node) return true;
        }
        return false;
    }
}
