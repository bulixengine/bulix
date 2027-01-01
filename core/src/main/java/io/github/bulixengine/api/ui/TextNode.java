package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Node;

/** 変わらない文字。 */
final class TextNode extends VNode {

    private final String text;

    TextNode(String text) {
        this.text = text;
    }

    @Override
    Placed mount(Document doc, Scope scope, Node parent) {
        return Placed.one(parent.appendChild(doc.createTextNode(text)));
    }
}
