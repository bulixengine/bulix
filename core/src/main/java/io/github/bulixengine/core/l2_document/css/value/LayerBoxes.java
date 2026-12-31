package io.github.bulixengine.core.l2_document.css.value;

import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code background-origin}・{@code background-clip}・{@code mask-origin}・{@code mask-clip} の算出値（層ごとの箱のカンマ区切り）を 1 回だけ
 * 読んだ値（BX-323B）。CSS の箱を持つ要素では、{@code fill-box} を {@code content-box}、{@code stroke-box}・{@code view-box} を {@code border-box} として
 * 使う（CSS Masking 1 §7.5。以前は {@code fill-box} も枠の箱だった）。マスクの {@code no-clip} と {@code border-area} は枠の箱として描く。
 * {@code text} を含む層は文字の形で切る（{@code background-clip: text}）。CSS の箱を持たない SVG の要素は {@link #svgAt} で、{@code content-box}・
 * {@code padding-box}・{@code fill-box} を {@code fill-box}、{@code border-box}・{@code stroke-box} を {@code stroke-box} として読む（BX-323B ②）。
 *
 * <p>何が壊れていたか: 以前は描画が層を組むたびに区切り直し、箱の名前を大文字・小文字を区別して比べていた（{@code Padding-Box} は枠の箱）。
 * 文字で切るかは描画とシーンの層の判定が別々に区切り直していた。</p>
 */
public final class LayerBoxes {

    /** 層の箱。 */
    public enum Box { BORDER_BOX, PADDING_BOX, CONTENT_BOX, TEXT }

    private final String text;
    private final Box[] layers;
    /** 層ごとの SVG の要素の箱（{@code no-clip} は null）。 */
    private final ClipPath.Box[] svg;
    private final boolean anyText;

    private LayerBoxes(String text, Box[] layers, ClipPath.Box[] svg) {
        this.text = text;
        this.layers = layers;
        this.svg = svg;
        boolean t = false;
        for (Box b : layers) t |= b == Box.TEXT;
        this.anyText = t;
    }

    /** 値を読む。null は null。読めない層は枠の箱。 */
    public static LayerBoxes parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static LayerBoxes parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        List<Box> out = new ArrayList<>();
        List<ClipPath.Box> svg = new ArrayList<>();
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.valuesOf(value, values), Type.COMMA)) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(CssSyntax.trim(part));
            if (words.isEmpty()) continue;
            Box box = Box.BORDER_BOX;
            String last = null;
            for (List<ComponentValue> w : words) {
                last = CssSyntax.soleIdent(w);
                Box b = box(last);
                if (b == Box.TEXT) {
                    box = Box.TEXT;
                    break;
                }
                box = b;
            }
            out.add(box);
            svg.add(svgBox(last));
        }
        if (out.isEmpty()) {
            out.add(Box.BORDER_BOX);
            svg.add(ClipPath.Box.STROKE);
        }
        return new LayerBoxes(value, out.toArray(Box[]::new), svg.toArray(ClipPath.Box[]::new));
    }

    private static Box box(String word) {
        if (word == null) return Box.BORDER_BOX;
        return switch (word) {
            case "padding-box", "padding" -> Box.PADDING_BOX;
            case "content-box", "content", "fill-box" -> Box.CONTENT_BOX;
            case "text" -> Box.TEXT;
            default -> Box.BORDER_BOX;
        };
    }

    /** CSS の箱を持たない SVG の要素の箱（CSS Masking 1 §4.1 の対応）。{@code no-clip} は null。 */
    private static ClipPath.Box svgBox(String word) {
        if (word == null) return ClipPath.Box.STROKE;
        return switch (word) {
            case "content-box", "content", "padding-box", "padding", "fill-box" -> ClipPath.Box.FILL;
            case "view-box" -> ClipPath.Box.VIEW;
            case "no-clip" -> null;
            default -> ClipPath.Box.STROKE;
        };
    }

    /** 層 {@code i} の箱（短いリストは繰り返す）。値が null なら {@code fallback}（その性質の初期値）。 */
    public static Box at(LayerBoxes l, int i, Box fallback) {
        return l == null ? fallback : l.layers[i % l.layers.length];
    }

    /**
     * CSS の箱を持たない SVG の要素の層 {@code i} の箱（{@link ClipPath.Box#FILL}・{@link ClipPath.Box#STROKE}・{@link ClipPath.Box#VIEW}。短いリストは
     * 繰り返す）。{@code no-clip} は null。値が null なら初期値 {@code border-box} の {@link ClipPath.Box#STROKE}。
     */
    public static ClipPath.Box svgAt(LayerBoxes l, int i) {
        return l == null ? ClipPath.Box.STROKE : l.svg[i % l.svg.length];
    }

    /** 値が null でなく、文字の形で切る層があるか（{@code background-clip: text}）。 */
    public static boolean anyText(LayerBoxes l) {
        return l != null && l.anyText;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof LayerBoxes l && text.equals(l.text);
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
