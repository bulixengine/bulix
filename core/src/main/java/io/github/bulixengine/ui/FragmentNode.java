package io.github.bulixengine.ui;

import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Node;

import java.util.List;

/** 要素を挟まない子の並び（{@link UI#fragment}）。 */
final class FragmentNode extends VNode {

    private final List<VNode> children;

    FragmentNode(List<VNode> children) {
        this.children = children;
    }

    @Override
    void mount(Document doc, Scope scope, Node parent) {
        for (VNode c : children) c.mount(doc, scope, parent);
    }
}
