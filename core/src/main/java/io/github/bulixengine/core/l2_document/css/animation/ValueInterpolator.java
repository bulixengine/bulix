package io.github.bulixengine.core.l2_document.css.animation;

/**
 * 算出値の補間（CSS Transitions / Animations の「値の補間」）の、字句を受ける口。両端を {@link MotionValue} に読んで {@link MotionValue#mix}
 * で混ぜる（規則はそこの 1 か所。補間の表は端を 1 度だけ読んだ値を持つ）。複合値の部品（{@link CompoundInterpolator} の長さ・色）が使う。
 *
 * <p>色は sRGB で、数値は線形に、長さは単位が同じなら数値のまま、違えば {@code calc()} で混ぜる。補間できない組（キーワードと長さ、
 * {@code auto} など）は {@code null} を返し、呼び出し側が離散的に（進行度 0.5 で切り替えて）扱う。</p>
 */
public final class ValueInterpolator {

    private ValueInterpolator() {}

    /**
     * @param t 0 で {@code from}、1 で {@code to}（イージング後の進行度。範囲外もそのまま外挿する）
     * @return 補間した値。補間できなければ null
     */
    public static String interpolate(String property, String from, String to, double t) {
        if (from == null || to == null) return null;
        return MotionValue.mix(property, MotionValue.of(property, from), MotionValue.of(property, to), t);
    }

    /** 小数 4 桁まで、末尾の 0 を落とした文字列（指数表記にしない）。 */
    static String format(double v) {
        return MotionValue.format(v);
    }
}
