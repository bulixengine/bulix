package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.Text;

import io.github.bulixengine.api.signal.Signal;
import io.github.bulixengine.api.signal.Signals;
import java.util.function.Function;

/**
 * 値に結んだ文字（{@link UI#text}・子に置いた {@link Signal}）。1 つの {@link Text} を作り、値が変わるとその中身だけを替える（節を作り直さない
 * ので、配置は行の中だけを直す）。
 */
final class SignalText<T> extends VNode {

    private final Signal<T> source;
    private final Function<? super T, ?> format;

    SignalText(Signal<T> source, Function<? super T, ?> format) {
        this.source = source;
        this.format = format;
    }

    @Override
    Placed mount(Document doc, Scope scope, Node parent) {
        Text text = doc.createTextNode(format(source.get()));
        scope.own(Signals.effect(source, v -> {
            String next = format(v);
            if (!next.equals(text.getData())) text.setData(next);
        }));
        return Placed.one(parent.appendChild(text));
    }

    private String format(T value) {
        if (value == null) return "";
        Object s = format.apply(value);
        return s == null ? "" : s.toString();
    }
}
