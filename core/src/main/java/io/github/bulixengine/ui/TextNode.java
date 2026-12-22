package io.github.bulixengine.ui;

import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Node;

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
