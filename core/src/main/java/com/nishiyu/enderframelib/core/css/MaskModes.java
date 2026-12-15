package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;

import java.util.List;

/**
 * {@code mask-mode} の算出値（{@code [ alpha | luminance | match-source ]#}。CSS Masking 1 §7.2）を 1 回だけ読んだ値（M9-3B）。マスクは全ての
 * 層を 1 つの描画先に重ねるので、読むのは先頭の層が明るさで切るかだけ。
 *
 * <p>何が壊れていたか: 以前はシーンの層を組むたびに算出値を区切り直していた。</p>
 */
public final class MaskModes {

    private final String text;
    private final boolean luminance;

    private MaskModes(String text, boolean luminance) {
        this.text = text;
        this.luminance = luminance;
    }

    /** 値を読む。null は null。 */
    public static MaskModes parse(String value) {
        if (value == null) return null;
        List<List<ComponentValue>> layers = CssSyntax.split(CssSyntax.parseComponentValues(value), Type.COMMA);
        List<ComponentValue> first = layers.isEmpty() ? List.of() : CssSyntax.trim(layers.getFirst());
        CssSyntax.Token t = first.size() == 1 ? CssSyntax.tokenOf(first.getFirst()) : null;
        return new MaskModes(value, t != null && t.type() == Type.IDENT && "luminance".equalsIgnoreCase(t.value()));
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
