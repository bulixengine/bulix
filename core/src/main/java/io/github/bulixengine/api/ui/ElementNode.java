package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.signal.Signal;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/** 要素（{@link UI#element} ほか）。指定を掛け、子を作ってから {@code ref} を呼び、組み上がった要素を親へ足す。 */
final class ElementNode extends VNode {

    final String tag;
    private final List<Prop> props;
    private final List<VNode> children;
    private final List<Consumer<? super Element>> refs;
    /** {@link UI#dynamic} の子の同一性（{@link UI#key}）。無ければ null。 */
    final @Nullable Object key;

    ElementNode(String tag, List<Prop> props, List<VNode> children, List<Consumer<? super Element>> refs, @Nullable Object key) {
        this.tag = tag;
        this.props = props;
        this.children = children;
        this.refs = refs;
        this.key = key;
    }

    @Override
    Placed mount(Document doc, Scope scope, Node parent) {
        Element el = doc.createElement(tag);
        List<Signal<String>> classes = null;
        for (Prop p : props) {
            if (p instanceof BoundClasses.ClassProp c) {
                if (classes == null) classes = new ArrayList<>(1);
                classes.add(c.names);
            } else if (p instanceof BoundProp b) {
                b.apply(el, scope);
            } else {
                p.apply(el);
            }
        }
        if (classes != null) BoundClasses.bind(el, classes, scope);
        for (VNode c : children) c.mount(doc, scope, el);
        for (Consumer<? super Element> r : refs) r.accept(el);
        return Placed.one(parent.appendChild(el));
    }
}
