package io.github.bulixengine.api.ui.css;

import java.util.Objects;

/** 生成したプロパティ関数（{@link Css}）が値を組み立て、宣言の表の文法から決めた許容値を確かめる補助。 */
final class CssValues {

    private CssValues() {}

    /** 空白で連ねた値（{@code 9px 16px} など）。{@code raw} は生の値を含むか（{@link CssCheck} が知らせる）。 */
    private record Joined(String css, boolean raw) implements CssValue {}

    /** 数（単位なし）。 */
    record Num(String css) implements CssValue {}

    static CssValue join(CssValue... parts) {
        StringBuilder sb = new StringBuilder();
        boolean raw = false;
        for (CssValue p : parts) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(Objects.requireNonNull(p, "value").css());
            raw |= isRaw(p);
        }
        return new Joined(sb.toString(), raw);
    }

    /** 生の値（{@link Raw}）か、それを連ねた値か。 */
    static boolean isRaw(CssValue v) {
        return v instanceof Raw || v instanceof Joined j && j.raw;
    }

    /** 上・右・下・左の 1〜4 個（CSS の順）。 */
    static CssValue sides(CssValue[] sides) {
        if (sides.length < 1 || sides.length > 4) throw new IllegalArgumentException("辺の値は 1〜4 個: " + sides.length);
        return join(sides);
    }

    /**
     * 長さの許容値を確かめる（{@code percent}: 割合を受けるか、{@code nonNegative}: 負を受けないか。宣言の表の文法から生成器が決める）。
     * カスタムプロパティ（{@code var()}）は値が分からないので確かめない。
     */
    static <V extends Value<Length>> V length(String property, V v, boolean percent, boolean nonNegative) {
        if (v instanceof Length l) {
            if (!percent && l.isPercentage()) throw new IllegalArgumentException(property + " は割合を受けない: " + l);
            if (nonNegative && l.isNegative()) throw new IllegalArgumentException(property + " は負の長さを受けない: " + l);
        }
        return v;
    }

    static Num num(double v) {
        return new Num(Length.num(v));
    }

    static Num integer(int v) {
        return new Num(Integer.toString(v));
    }

    static CssValue ratio(double w, double h) {
        if (!(w > 0 && h > 0)) throw new IllegalArgumentException("比は正の数: " + w + " / " + h);
        return new Num(Length.num(w) + " / " + Length.num(h));
    }

    static Num weight(int v) {
        if (v < 1 || v > 1000) throw new IllegalArgumentException("font-weight は 1〜1000: " + v);
        return integer(v);
    }
}
