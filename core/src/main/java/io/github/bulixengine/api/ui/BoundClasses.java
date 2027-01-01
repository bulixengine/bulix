package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.DOMTokenList;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.signal.Signal;
import io.github.bulixengine.api.signal.Signals;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 1 つの要素の、値に結んだクラスの指定（{@link UI#className(Signal)}）の組。値が変わると、その指定が前に挙げた名前のうち、ほかのどの指定も
 * 挙げていないものだけを外す（BX-374。前は変わらない指定や別の値が付けた同じ名前まで外した）。
 */
final class BoundClasses {

    private final Element element;
    /** 値に結ばない指定が付けた名前（いつまでも外さない）。 */
    private final Set<String> fixed;
    /** 指定ごとの今の名前。 */
    private final List<Set<String>> current = new ArrayList<>();

    private BoundClasses(Element element) {
        this.element = element;
        this.fixed = tokens(element.getClassName());
    }

    /** 値に結ばない指定を全て掛けた後の {@code element} に、値 {@code names} を結ぶ。 */
    static void bind(Element element, List<Signal<String>> names, Scope scope) {
        BoundClasses c = new BoundClasses(element);
        for (Signal<String> s : names) {
            int i = c.current.size();
            c.current.add(Set.of());
            scope.own(Signals.effect(s, v -> c.change(i, tokens(v))));
        }
    }

    private void change(int i, Set<String> next) {
        Set<String> before = current.set(i, next);
        DOMTokenList list = element.getClassList();
        for (String t : before) if (!wanted(t)) list.remove(t);
        for (String t : next) list.add(t);
    }

    private boolean wanted(String token) {
        if (fixed.contains(token)) return true;
        for (Set<String> s : current) if (s.contains(token)) return true;
        return false;
    }

    private static Set<String> tokens(String raw) {
        return raw == null || raw.isBlank() ? Set.of() : new java.util.LinkedHashSet<>(List.of(UI.WHITESPACE.split(raw.trim())));
    }

    /** 値に結んだクラスの指定 1 つ（{@link ElementNode} が、要素のほかの指定を掛けた後にまとめて結ぶ）。 */
    static final class ClassProp extends BoundProp {
        final Signal<String> names;

        ClassProp(Signal<String> names) {
            this.names = names;
        }

        @Override
        void apply(Element element, Scope scope) {
            bind(element, List.of(names), scope);
        }
    }
}
