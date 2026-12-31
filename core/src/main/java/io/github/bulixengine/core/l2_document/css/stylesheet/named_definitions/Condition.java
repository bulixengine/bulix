package io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions;

import java.util.function.Predicate;

/**
 * {@code @media}・{@code @container} の条件を 1 度だけ読んだもの（BX-323B の 2）。相手 {@code E}（メディア環境・問い合わせコンテナ）ごとの真偽だけを
 * 答える。同じ条件かは字句で比べる。
 *
 * <p>何が壊れていたか: 以前は規則が条件を文字列で持ち、ビューポートの変化のたびに全規則、{@code @container} は照合する要素のたびに、字句から
 * 読み直した。</p>
 */
public final class Condition<E> {
    private final String text;
    private final Predicate<E> test;

    public Condition(String text, Predicate<E> test) {
        this.text = text;
        this.test = test;
    }

    /** {@code on} で条件が成り立つか。 */
    public boolean holds(E on) {
        return test.test(on);
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof Condition<?> c && text.equals(c.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    /** 書いた条件の字句。 */
    @Override
    public String toString() {
        return text;
    }
}
