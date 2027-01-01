package io.github.bulixengine.core.l2_document.dom.tree_observers;

import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.NodeList;
import io.github.bulixengine.api.observer.MutationRecord;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeLists;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/** 変化 1 件の記録（DOM Standard §4.3.3）。 */
record HtmlMutationRecord(String type, HtmlNode target, NodeList addedNodes, NodeList removedNodes, @Nullable Node previousSibling, @Nullable Node nextSibling,
                          @Nullable String attributeName, @Nullable String oldValue) implements MutationRecord {

    /** 子の増減。 */
    static HtmlMutationRecord childList(HtmlNode target, List<? extends Node> added, List<? extends Node> removed, @Nullable Node before, @Nullable Node after) {
        return new HtmlMutationRecord("childList", target, new NodeLists.StaticNodeList(added), new NodeLists.StaticNodeList(removed), before, after, null, null);
    }

    /** 属性か文字の値の変化。 */
    static HtmlMutationRecord value(String type, HtmlNode target, @Nullable String attributeName, @Nullable String oldValue) {
        NodeList none = new NodeLists.StaticNodeList(List.of());
        return new HtmlMutationRecord(type, target, none, none, null, null, attributeName, oldValue);
    }

    /** 前の値を除いたもの（前の値を求めていない観測者へ渡す）。 */
    HtmlMutationRecord withoutOldValue() {
        return new HtmlMutationRecord(type, target, addedNodes, removedNodes, previousSibling, nextSibling, attributeName, null);
    }

    @Override public String getType() { return type; }

    @Override public Node getTarget() { return target; }

    @Override public NodeList getAddedNodes() { return addedNodes; }

    @Override public NodeList getRemovedNodes() { return removedNodes; }

    @Nullable @Override public Node getPreviousSibling() { return previousSibling; }

    @Nullable @Override public Node getNextSibling() { return nextSibling; }

    @Nullable @Override public String getAttributeName() { return attributeName; }

    @Nullable @Override public String getOldValue() { return oldValue; }
}
