package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code background-repeat}・{@code mask-repeat} の算出値（{@code <repeat-style>#}。CSS Backgrounds 3 §3.4）を、層ごとの横・縦の敷き方に
 * 1 回だけ読んだ値（M9-3B）。{@code repeat-x} は横だけ、{@code repeat-y} は縦だけ敷き、1 語は両方の軸に同じ敷き方。
 *
 * <p>何が壊れていたか: 以前は描画が層を組むたびに空白で区切り直し、プロセスに 1 つの表 {@code REPEAT_CACHE} に覚えていた（大文字の
 * {@code REPEAT-X} は敷き方にならなかった）。</p>
 */
public final class LayerRepeats {

    /** 1 軸の敷き方。 */
    public enum Style { REPEAT, SPACE, ROUND, NO_REPEAT }

    /** 1 層の横・縦の敷き方。 */
    public record Repeat(Style x, Style y) {
        /** どちらの軸も 1 枚だけ置く（{@code no-repeat}）。 */
        public boolean single() {
            return x == Style.NO_REPEAT && y == Style.NO_REPEAT;
        }
    }

    /** 初期値 {@code repeat}。 */
    public static final Repeat BOTH = new Repeat(Style.REPEAT, Style.REPEAT);
    private static final Repeat NONE = new Repeat(Style.NO_REPEAT, Style.NO_REPEAT);

    private final String text;
    private final Repeat[] layers;

    private LayerRepeats(String text, Repeat[] layers) {
        this.text = text;
        this.layers = layers;
    }

    /** 値を読む。null は null。読めない層は {@code repeat}。 */
    public static LayerRepeats parse(String value) {
        if (value == null) return null;
        List<Repeat> out = new ArrayList<>();
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.parseComponentValues(value), Type.COMMA)) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(CssSyntax.trim(part));
            if (!words.isEmpty()) out.add(repeat(words));
        }
        if (out.isEmpty()) out.add(BOTH);
        return new LayerRepeats(value, out.toArray(Repeat[]::new));
    }

    private static Repeat repeat(List<List<ComponentValue>> words) {
        String a = keyword(words.getFirst());
        if (words.size() == 1) {
            if ("repeat-x".equals(a)) return new Repeat(Style.REPEAT, Style.NO_REPEAT);
            if ("repeat-y".equals(a)) return new Repeat(Style.NO_REPEAT, Style.REPEAT);
            Style s = style(a);
            return s == Style.REPEAT ? BOTH : s == Style.NO_REPEAT ? NONE : new Repeat(s, s);
        }
        if (words.size() != 2) return BOTH;
        Style x = style(a), y = style(keyword(words.get(1)));
        if (x == Style.REPEAT && y == Style.REPEAT) return BOTH;
        return x == Style.NO_REPEAT && y == Style.NO_REPEAT ? NONE : new Repeat(x, y);
    }

    private static Style style(String k) {
        if (k == null) return Style.REPEAT;
        return switch (k) {
            case "space" -> Style.SPACE;
            case "round" -> Style.ROUND;
            case "no-repeat" -> Style.NO_REPEAT;
            default -> Style.REPEAT;
        };
    }

    private static String keyword(List<ComponentValue> word) {
        CssSyntax.Token t = word.size() == 1 ? CssSyntax.tokenOf(word.getFirst()) : null;
        return t != null && t.type() == Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
    }

    /** 層 {@code i} の敷き方（短いリストは繰り返す）。値が null なら {@code repeat}。 */
    public static Repeat at(LayerRepeats l, int i) {
        return l == null ? BOTH : l.layers[i % l.layers.length];
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof LayerRepeats l && text.equals(l.text);
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }
}
