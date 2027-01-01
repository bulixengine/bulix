package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Node;
import java.util.ArrayList;
import java.util.List;

/** 利用者が作った DOM の節をそのまま置く（同じ節は 1 か所にしか置けない。2 度目に描くと前の場所から動く）。 */
final class DomNode extends VNode {

    private final Node node;

    DomNode(Node node) {
        this.node = node;
    }

    @Override
    Placed mount(Document doc, Scope scope, Node parent) {
        if (node.getNodeType() == Node.DOCUMENT_FRAGMENT_NODE) { // 置かれるのは中身
            List<Node> children = new ArrayList<>();
            for (Node c = node.getFirstChild(); c != null; c = c.getNextSibling()) children.add(c);
            parent.appendChild(node);
            return out -> out.addAll(children);
        }
        return Placed.one(parent.appendChild(node));
    }
}
