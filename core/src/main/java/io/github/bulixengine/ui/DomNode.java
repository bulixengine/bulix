package io.github.bulixengine.ui;

import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Node;

/** 利用者が作った DOM の節をそのまま置く（同じ節は 1 か所にしか置けない。2 度目に描くと前の場所から動く）。 */
final class DomNode extends VNode {

    private final Node node;

    DomNode(Node node) {
        this.node = node;
    }

    @Override
    void mount(Document doc, Scope scope, Node parent) {
        parent.appendChild(node);
    }
}
