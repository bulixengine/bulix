package io.github.bulixengine.core.l2_document.dom.html_elements;

import io.github.bulixengine.api.dom.DocumentFragment;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.HTMLCollection;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.TreeOps;
import org.jetbrains.annotations.Nullable;

/**
 * WHATWG DOM Standard の {@link DocumentFragment} インターフェースを実装したクラス。
 */
public class HtmlDocumentFragment extends HtmlNode implements DocumentFragment {

    public HtmlDocumentFragment() {
        super(NodeType.DOCUMENT_FRAGMENT, "#document-fragment");
    }

    @Override protected HtmlNode emptyCopy() { return new HtmlDocumentFragment(); }

    @Override
    public HTMLCollection getChildren() {
        return HtmlCollections.forChildren(this);
    }

    @Nullable
    @Override
    public Element getFirstElementChild() {
        return TreeOps.firstElementChild(this);
    }

    @Nullable
    @Override
    public Element getLastElementChild() {
        return TreeOps.lastElementChild(this);
    }

    @Override
    public int getChildElementCount() {
        return TreeOps.childElementCount(this);
    }

    @Override
    public void prepend(Node... nodes) {
        TreeOps.prepend(this, nodes);
    }

    @Override
    public void append(Node... nodes) {
        TreeOps.append(this, nodes);
    }

    @Override
    public void replaceChildren(Node... nodes) {
        TreeOps.replaceChildren(this, nodes);
    }

    @Nullable
    @Override
    public HtmlElement querySelector(String selectors) {
        return (HtmlElement) super.querySelector(selectors);
    }

    @Nullable
    @Override
    public HtmlElement getElementById(String id) { return (HtmlElement) super.getElementById(id); }
}
