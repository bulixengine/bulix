package io.github.bulixengine.core.l2_document.css.value;

import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Type;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code background-repeat}・{@code mask-repeat} の算出値（{@code <repeat-style>#}。CSS Backgrounds 3 §3.4）を、層ごとの横・縦の敷き方に
 * 1 回だけ読んだ値（BX-323B）。{@code repeat-x} は横だけ、{@code repeat-y} は縦だけ敷き、1 語は両方の軸に同じ敷き方。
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
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static LayerRepeats parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        List<Repeat> out = new ArrayList<>();
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.valuesOf(value, values), Type.COMMA)) {
            List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(CssSyntax.trim(part));
            if (!words.isEmpty()) out.add(repeat(words));
        }
        if (out.isEmpty()) out.add(BOTH);
        return new LayerRepeats(value, out.toArray(Repeat[]::new));
    }

    private static Repeat repeat(List<List<ComponentValue>> words) {
        String a = CssSyntax.soleIdent(words.getFirst());
        if (words.size() == 1) {
            if ("repeat-x".equals(a)) return new Repeat(Style.REPEAT, Style.NO_REPEAT);
            if ("repeat-y".equals(a)) return new Repeat(Style.NO_REPEAT, Style.REPEAT);
            Style s = style(a);
            return s == Style.REPEAT ? BOTH : s == Style.NO_REPEAT ? NONE : new Repeat(s, s);
        }
        if (words.size() != 2) return BOTH;
        Style x = style(a), y = style(CssSyntax.soleIdent(words.get(1)));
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

    /** 層 {@code i} の敷き方（短いリストは繰り返す）。値が null なら {@code repeat}。 */
    public static Repeat at(LayerRepeats l, int i) {
        return l == null ? BOTH : l.layers[i % l.layers.length];
    }

    /** 1 軸に並べるタイルの数の上限（1 画素の画像を巨大な箱に敷いても、格子の数え方が溢れないように）。 */
    public static final int MAX_AXIS = 1 << 16;

    /**
     * {@code round} の軸のタイル {@code tile}（{@code [幅, 高さ]}）を、配置領域 {@code areaW × areaH} に整数の枚数が収まるよう伸び縮みさせる
     * （CSS Backgrounds 3 §3.4）。{@code round} が片方の軸だけで、もう片方の大きさの指定が {@code auto} なら、{@code ratio}（画像の固有の比があるか）の
     * ときはそちらも同じ率で伸び縮みさせて比を保つ（BX-323B の 5）。
     */
    public static float[] fitRound(Repeat r, LayerSizes.Size size, float[] tile, float areaW, float areaH, boolean ratio) {
        boolean x = r.x() == Style.ROUND, y = r.y() == Style.ROUND;
        if (!x && !y) return tile;
        float w = x ? roundLength(areaW, tile[0]) : tile[0], h = y ? roundLength(areaH, tile[1]) : tile[1];
        boolean lengths = ratio && size.fit() == LayerSizes.Fit.LENGTH;
        if (x && !y && lengths && !size.hasHeight()) h = tile[1] * w / tile[0];
        if (y && !x && lengths && !size.hasWidth()) w = tile[0] * h / tile[1];
        return new float[]{w, h};
    }

    private static float roundLength(float areaLen, float tile) {
        return areaLen / Math.max(1, Math.round(areaLen / tile));
    }

    /**
     * 1 軸の格子 {@code {始点, 間隔, 数}}（CSS Backgrounds 3 §3.4）。配置領域は {@code areaStart} から {@code areaLen}、描く範囲は
     * {@code paintMin}〜{@code paintMax}、最初のタイルは {@code origin}（位置で解いた）から長さ {@code tile}。{@code repeat}・{@code round} は描く範囲を
     * 覆うまで前後に、{@code space} は配置領域の端から均等な隙間で並べた続きを描く範囲いっぱいに（2 枚入らなければ 1 枚を位置に）、
     * {@code no-repeat} は 1 枚。描く範囲に掛かる
     * タイルが無ければ null。HTML の箱の層（{@code BoxDecorations#tiles}）と SVG の要素のマスクの層が同じ 1 か所で決める（BX-323B ②）。
     */
    public static float[] axis(Style s, float areaStart, float areaLen, float paintMin, float paintMax, float origin, float tile) {
        switch (s) {
            case REPEAT, ROUND -> {
                float first = origin - (float) Math.ceil((origin - paintMin) / tile) * tile;
                int count = (int) Math.ceil((paintMax - first) / tile);
                return new float[]{first, tile, Math.clamp(count, 1, MAX_AXIS)};
            }
            case SPACE -> {
                int count = (int) Math.floor(areaLen / tile);
                if (count >= 2) {
                    float step = tile + (areaLen - count * tile) / (count - 1);
                    // 描く範囲に掛かるタイルだけ（始めと終わりを詰める）。描く範囲が配置領域より広ければ（枠の下など）その外にも並べる
                    int lo = (int) Math.floor((paintMin - areaStart - tile) / step);
                    while (areaStart + lo * step + tile <= paintMin) lo++;
                    int hi = Math.min(lo + MAX_AXIS, (int) Math.ceil((paintMax - areaStart) / step) + 1);
                    while (hi > lo && areaStart + (hi - 1) * step >= paintMax) hi--;
                    return hi > lo ? new float[]{areaStart + lo * step, step, hi - lo} : null;
                }
                return origin < paintMax && origin + tile > paintMin ? new float[]{origin, tile, 1} : null;
            }
            default -> {
                return origin < paintMax && origin + tile > paintMin ? new float[]{origin, tile, 1} : null;
            }
        }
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
