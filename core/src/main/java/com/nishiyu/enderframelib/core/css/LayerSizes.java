package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.ComponentValue;
import com.nishiyu.enderframelib.core.css.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * {@code background-size}・{@code mask-size} の算出値（{@code <bg-size>#}。CSS Backgrounds 3 §3.9）を層ごとに 1 回だけ読んだ値（M9-3B）。
 * 長さは式のまま持ち（{@code %} は配置領域の寸法に対して）、描くときに解く。{@code auto} の軸は null。
 *
 * <p>何が壊れていたか: 以前は描画が層を組むたびに空白で区切り直していたので、{@code calc(50% + 4px)} が割れて {@code auto} 扱いになり、
 * {@code COVER} などの大文字は効かなかった。</p>
 */
public final class LayerSizes {

    /** 大きさの決め方。{@code LENGTH} は 2 つの軸の長さか {@code auto}。 */
    public enum Fit { LENGTH, COVER, CONTAIN }

    /** 1 層の大きさ。{@code width}・{@code height} は {@code auto} なら null（{@code COVER}・{@code CONTAIN} はどちらも null）。 */
    public record Size(Fit fit, LengthResolver.CompiledLength width, LengthResolver.CompiledLength height) {
        /** 両方の軸が {@code auto}。 */
        public boolean auto() {
            return fit == Fit.LENGTH && width == null && height == null;
        }

        /** 幅を {@code auto} 以外で書いたか。 */
        public boolean hasWidth() {
            return width != null;
        }

        public boolean hasHeight() {
            return height != null;
        }

        /** 書いた幅を、配置領域の幅 {@code base}（% の基準）・ビューポート・書体の大きさで解いた px（{@code auto} なら NaN）。 */
        public float widthPx(float base, float vw, float vh, float fontPx, float rootFontPx) {
            return width == null ? Float.NaN : width.paintPx(base, vw, vh, fontPx, rootFontPx);
        }

        /** 書いた高さを解いた px（{@code base} は配置領域の高さ。{@code auto} なら NaN）。 */
        public float heightPx(float base, float vw, float vh, float fontPx, float rootFontPx) {
            return height == null ? Float.NaN : height.paintPx(base, vw, vh, fontPx, rootFontPx);
        }
    }

    /** 初期値 {@code auto}。 */
    public static final Size AUTO = new Size(Fit.LENGTH, null, null);
    private static final Size COVER = new Size(Fit.COVER, null, null), CONTAIN = new Size(Fit.CONTAIN, null, null);

    private final String text;
    private final Size[] layers;

    private LayerSizes(String text, Size[] layers) {
        this.text = text;
        this.layers = layers;
    }

    /** 値を読む。null は null。読めない層は {@code auto}。 */
    public static LayerSizes parse(String value) {
        if (value == null) return null;
        List<Size> out = new ArrayList<>();
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.parseComponentValues(value), Type.COMMA)) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(CssSyntax.trim(part));
            if (!words.isEmpty()) out.add(size(words));
        }
        if (out.isEmpty()) out.add(AUTO);
        return new LayerSizes(value, out.toArray(Size[]::new));
    }

    private static Size size(List<List<ComponentValue>> words) {
        String k = keyword(words.getFirst());
        if (words.size() == 1 && "cover".equals(k)) return COVER;
        if (words.size() == 1 && "contain".equals(k)) return CONTAIN;
        if (words.size() > 2) return AUTO;
        LengthResolver.CompiledLength w = axis(words.getFirst());
        LengthResolver.CompiledLength h = words.size() > 1 ? axis(words.get(1)) : null;
        return w == null && h == null ? AUTO : new Size(Fit.LENGTH, w, h);
    }

    /** {@code auto}・読めない語は null。 */
    private static LengthResolver.CompiledLength axis(List<ComponentValue> word) {
        if (keyword(word) != null) return null;
        LengthResolver.CompiledLength c = LengthResolver.compile(CssSyntax.serialize(word), word);
        return c.unit() == LengthResolver.Unit.NONE ? null : c;
    }

    private static String keyword(List<ComponentValue> word) {
        CssSyntax.Token t = word.size() == 1 ? CssSyntax.tokenOf(word.getFirst()) : null;
        return t != null && t.type() == Type.IDENT ? t.value().toLowerCase(Locale.ROOT) : null;
    }

    /** 層 {@code i} の大きさ（短いリストは繰り返す）。値が null なら {@code auto}。 */
    public static Size at(LayerSizes l, int i) {
        return l == null ? AUTO : l.layers[i % l.layers.length];
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof LayerSizes l && text.equals(l.text);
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
