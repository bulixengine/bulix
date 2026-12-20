package io.github.bulixengine.ui;

import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Node;
import org.jetbrains.annotations.Nullable;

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
    void mount(Document doc, Scope scope, Node parent) {
        Element el = doc.createElement(tag);
        for (Prop p : props) {
            if (p instanceof BoundProp b) b.apply(el, scope);
            else p.apply(el);
        }
        for (VNode c : children) c.mount(doc, scope, el);
        for (Consumer<? super Element> r : refs) r.accept(el);
        parent.appendChild(el);
    }
}
