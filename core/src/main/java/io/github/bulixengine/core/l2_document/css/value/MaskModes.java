package io.github.bulixengine.core.l2_document.css.value;

import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Type;

import java.util.List;

/**
 * {@code mask-mode} の算出値（{@code [ alpha | luminance | match-source ]#}。CSS Masking 1 §7.2）を 1 回だけ読んだ値（BX-323B）。マスクは全ての
 * 層を 1 つの描画先に重ねるので、描画先が明るさで切るかは先頭の層で決める。層ごとの値（{@link #at}）は文書の中の {@code <mask>} の参照が
 * {@code mask-type} を読むか（{@code match-source}）を決める（BX-323B ②）。
 *
 * <p>何が壊れていたか: 以前はシーンの層を組むたびに算出値を区切り直していた。</p>
 */
public final class MaskModes {

    /** 層の {@code mask-mode}。 */
    public enum Mode { ALPHA, LUMINANCE, MATCH_SOURCE }

    private final String text;
    private final boolean luminance;
    /** 層ごとの値（層の数に足りなければ繰り返す。読めない層は {@code match-source}）。 */
    private final Mode[] modes;

    private MaskModes(String text, boolean luminance, Mode[] modes) {
        this.text = text;
        this.luminance = luminance;
        this.modes = modes;
    }

    /** 値を読む。null は null。 */
    public static MaskModes parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static MaskModes parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        List<List<ComponentValue>> layers = CssSyntax.split(CssSyntax.valuesOf(value, values), Type.COMMA);
        Mode[] modes = new Mode[Math.max(1, layers.size())];
        for (int i = 0; i < modes.length; i++) {
            List<ComponentValue> l = i < layers.size() ? CssSyntax.trim(layers.get(i)) : List.of();
            CssSyntax.Token t = CssSyntax.soleToken(l);
            String w = t != null && t.type() == Type.IDENT ? t.value() : "";
            modes[i] = w.equalsIgnoreCase("luminance") ? Mode.LUMINANCE : w.equalsIgnoreCase("alpha") ? Mode.ALPHA : Mode.MATCH_SOURCE;
        }
        return new MaskModes(value, modes[0] == Mode.LUMINANCE, modes);
    }

    /** 層 {@code i} の値（値が null なら {@code match-source}。BX-323B ②: 文書の中の {@code <mask>} の参照が {@code mask-type} を読むかを決める）。 */
    public static Mode at(MaskModes m, int i) {
        return m == null ? Mode.MATCH_SOURCE : m.modes[i % m.modes.length];
    }

    /**
     * 層 {@code i} を明るさで読むか（{@code luminance}）。{@code match-source} は源の既定 {@code sourceLuminance}（{@code <mask>} は
     * {@code mask-type} が {@code alpha} でなければ明るさ、画像は不透明度。CSS Masking 1 §7.3）。
     */
    public static boolean luminance(MaskModes m, int i, boolean sourceLuminance) {
        Mode mode = at(m, i);
        return mode == Mode.LUMINANCE || mode == Mode.MATCH_SOURCE && sourceLuminance;
    }

    /** 値が null でなく、先頭の層が明るさで切るか（{@code luminance}）。 */
    public static boolean luminance(MaskModes m) {
        return m != null && m.luminance;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof MaskModes m && text.equals(m.text);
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
