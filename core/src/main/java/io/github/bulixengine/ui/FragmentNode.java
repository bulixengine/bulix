package io.github.bulixengine.ui;

import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Node;

import java.util.ArrayList;
import java.util.List;

/** 要素を挟まない子の並び（{@link UI#fragment}）。 */
final class FragmentNode extends VNode {

    private final List<VNode> children;

    FragmentNode(List<VNode> children) {
        this.children = children;
    }

    @Override
    Placed mount(Document doc, Scope scope, Node parent) {
        List<Placed> placed = new ArrayList<>(children.size());
        for (VNode c : children) placed.add(c.mount(doc, scope, parent));
        return out -> {
            for (Placed p : placed) p.addTo(out);
        };
    }
}
