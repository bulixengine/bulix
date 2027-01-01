package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;

import io.github.bulixengine.api.signal.Signal;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.stream.Stream;

/**
 * 要素の関数に渡した部品の仕分け。{@link Prop} は指定、{@link VNode} はそのまま子、{@link Signal} は値に結んだ文字、DOM の {@link Node} は
 * そのまま置く節、{@link Iterable}・配列・{@link Stream} は中身を順に、{@code null} と {@link Boolean} は何も置かず、文字列・数・文字は文字にする。ほかは誤りとして断る。
 */
final class Children {

    private Children() {}

    /** 要素の部品（指定・key・ref・子）。 */
    static final class Parts {
        final List<Prop> props = new ArrayList<>();
        final List<VNode> children = new ArrayList<>();
        final List<Consumer<? super Element>> refs = new ArrayList<>();
        Object key;
    }

    static Parts element(Object[] items) {
        Parts parts = new Parts();
        if (items != null) for (Object item : items) add(item, parts, true);
        return parts;
    }

    /** 子だけ（{@link UI#fragment}・{@link UI#dynamic} の関数の結果。指定は置けない）。 */
    static List<VNode> nodes(Object output) {
        Parts parts = new Parts();
        add(output, parts, false);
        return parts.children;
    }

    private static void add(Object item, Parts parts, boolean element) {
        switch (item) {
            case null -> { }
            case Boolean b -> { }
            case UI.KeyProp k -> {
                requireElement(element, item);
                if (parts.key != null) throw new IllegalArgumentException("key は 1 つ: " + parts.key + " と " + k.key());
                parts.key = k.key();
            }
            case UI.RefProp r -> {
                requireElement(element, item);
                parts.refs.add(r.callback());
            }
            case Prop p -> {
                requireElement(element, item);
                parts.props.add(p);
            }
            case VNode v -> parts.children.add(v);
            case Signal<?> s -> parts.children.add(new SignalText<>(s, String::valueOf));
            case Node n -> parts.children.add(new DomNode(n));
            case Iterable<?> it -> {
                for (Object o : it) add(o, parts, element);
            }
            case Object[] arr -> {
                for (Object o : arr) add(o, parts, element);
            }
            case Stream<?> st -> st.forEachOrdered(o -> add(o, parts, element));
            case CharSequence s -> parts.children.add(new TextNode(s.toString()));
            case Number n -> parts.children.add(new TextNode(n.toString()));
            case Character c -> parts.children.add(new TextNode(c.toString()));
            default -> throw new IllegalArgumentException("子に置けない値: " + item.getClass().getName()
                    + "（文字にするなら toString() などで文字列に。CSS の宣言は Css.inline(…) か CssClass に入れる）");
        }
    }

    private static void requireElement(boolean element, Object item) {
        if (!element) throw new IllegalArgumentException("指定は要素にだけ掛けられる（fragment・dynamic の子に置いた）: " + item);
    }
}
