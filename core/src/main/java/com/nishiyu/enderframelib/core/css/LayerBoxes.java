package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code background-origin}・{@code background-clip}・{@code mask-origin}・{@code mask-clip} の算出値（層ごとの箱のカンマ区切り）を 1 回だけ
 * 読んだ値（M9-3B）。描かない箱（SVG の {@code fill-box}・{@code stroke-box}・{@code view-box}、マスクの {@code no-clip}、{@code border-area}）は
 * 枠の箱として描く。{@code text} を含む層は文字の形で切る（{@code background-clip: text}）。
 *
 * <p>何が壊れていたか: 以前は描画が層を組むたびに区切り直し、箱の名前を大文字・小文字を区別して比べていた（{@code Padding-Box} は枠の箱）。
 * 文字で切るかは描画とシーンの層の判定が別々に区切り直していた。</p>
 */
public final class LayerBoxes {

    /** 層の箱。 */
    public enum Box { BORDER_BOX, PADDING_BOX, CONTENT_BOX, TEXT }

    private final String text;
    private final Box[] layers;
    private final boolean anyText;

    private LayerBoxes(String text, Box[] layers) {
        this.text = text;
        this.layers = layers;
        boolean t = false;
        for (Box b : layers) t |= b == Box.TEXT;
        this.anyText = t;
    }

    /** 値を読む。null は null。読めない層は枠の箱。 */
    public static LayerBoxes parse(String value) {
        if (value == null) return null;
        List<Box> out = new ArrayList<>();
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.parseComponentValues(value), Type.COMMA)) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(CssSyntax.trim(part));
            if (words.isEmpty()) continue;
            Box box = Box.BORDER_BOX;
            for (List<ComponentValue> w : words) {
                Box b = box(w);
                if (b == Box.TEXT) {
                    box = Box.TEXT;
                    break;
                }
                box = b;
            }
            out.add(box);
        }
        if (out.isEmpty()) out.add(Box.BORDER_BOX);
        return new LayerBoxes(value, out.toArray(Box[]::new));
    }

    private static Box box(List<ComponentValue> word) {
        CssSyntax.Token t = word.size() == 1 ? CssSyntax.tokenOf(word.getFirst()) : null;
        if (t == null || t.type() != Type.IDENT) return Box.BORDER_BOX;
        return switch (t.value().toLowerCase(Locale.ROOT)) {
            case "padding-box", "padding" -> Box.PADDING_BOX;
            case "content-box", "content" -> Box.CONTENT_BOX;
            case "text" -> Box.TEXT;
            default -> Box.BORDER_BOX;
        };
    }

    /** 層 {@code i} の箱（短いリストは繰り返す）。値が null なら {@code fallback}（その性質の初期値）。 */
    public static Box at(LayerBoxes l, int i, Box fallback) {
        return l == null ? fallback : l.layers[i % l.layers.length];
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
