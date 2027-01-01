package io.github.bulixengine.demo;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.ParentNode;

import java.util.ArrayList;
import java.util.List;

/** デモが共有する DOM の小道具（要素を探すのは DOM の標準の口 {@code querySelectorAll}。Java UI は探す関数を持たない）。 */
public final class Dom {
    private Dom() {}

    /** {@code root.querySelectorAll(selector)} の要素の一覧。 */
    public static List<Element> all(ParentNode root, String selector) {
        List<Element> out = new ArrayList<>();
        for (Node n : root.querySelectorAll(selector)) if (n instanceof Element e) out.add(e);
        return out;
    }

    /** {@code tag} の要素（クラスと子つき。文字でない子は節）。append で足す静的な行に使う。 */
    public static Element element(Node owner, String tag, String className, Object... children) {
        Document doc = owner instanceof Document d ? d : owner.getOwnerDocument();
        Element el = doc.createElement(tag);
        if (className != null) el.setClassName(className);
        for (Object c : children) {
            if (c instanceof Node n) el.appendChild(n);
            else el.appendChild(doc.createTextNode(String.valueOf(c)));
        }
        return el;
    }
}
