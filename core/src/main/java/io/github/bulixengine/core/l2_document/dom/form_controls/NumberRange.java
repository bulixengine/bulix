package io.github.bulixengine.core.l2_document.dom.form_controls;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ControlKind;
import io.github.bulixengine.core.l2_document.dom.dom_types.HtmlNumbers;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import java.math.BigDecimal;
import java.math.RoundingMode;
import org.jetbrains.annotations.Nullable;

/**
 * 数を値に持つ入力（{@code <input type=range>}・{@code <input type=number>}）の、今の {@code min}・{@code max}・{@code step} と、そこから決まる値
 * （HTML §4.10.5.1.12・§4.10.5.1.13・§4.10.5.3.8。BX-402）。描画・ドラッグ・キー・検証・{@code value} の読み出しは、どれも、ここだけに聞く。
 *
 * <p>何が壊れていたか: つまみの丸めを描画・ドラッグ・検証が別々に持ち、ドラッグだけが {@code step} を見ずに整数へ丸めた。{@code value} の無い
 * つまみの値を読むと、中央の値でなく空文字だった。</p>
 *
 * <p>範囲や刻みの決め方で標準とブラウザが割れる所は、Chrome の実測（{@code chrome_comparison/controls/chrome-keys.txt}）に合わせる: 妥当な数でない属性は無いものとし、
 * ちょうど中間の値は刻みの始まりから遠い方へ丸める。</p>
 */
public final class NumberRange {
    private static final BigDecimal SLIDER_MAX = BigDecimal.valueOf(100), PAGES = BigDecimal.TEN, FINE_STEPS = BigDecimal.valueOf(100);

    private final HtmlNode input;
    /** 範囲の端（無ければ null。つまみには必ずある）。 */
    @Nullable
    private final BigDecimal min, max;
    /** 刻み（{@code any} なら null）と、その始まり。 */
    @Nullable
    private final BigDecimal step;
    private final BigDecimal base;

    private NumberRange(HtmlNode input) {
        this.input = input;
        boolean slider = input.definition().control() == ControlKind.RANGE;
        BigDecimal low = HtmlNumbers.parse(input.getAttribute("min")), high = HtmlNumbers.parse(input.getAttribute("max"));
        BigDecimal start = low != null ? low : HtmlNumbers.parse(ControlState.declaredValue(input));
        this.base = start != null ? start : BigDecimal.ZERO;
        this.min = low == null && slider ? BigDecimal.ZERO : low;
        this.max = !slider ? high : (high != null ? high : SLIDER_MAX).max(min);
        String declared = input.getAttribute("step");
        BigDecimal size = HtmlNumbers.parse(declared);
        this.step = "any".equalsIgnoreCase(declared) ? null : size != null && size.signum() > 0 ? size : BigDecimal.ONE;
    }

    /** {@code input}（つまみか数の欄）の、今の属性から決まる範囲。 */
    public static NumberRange of(HtmlNode input) {
        return new NumberRange(input);
    }

    /** 範囲の小さい側の端（無ければ null）。 */
    @Nullable
    public BigDecimal min() { return min; }

    /** 範囲の大きい側の端（無ければ null）。 */
    @Nullable
    public BigDecimal max() { return max; }

    // ------------------------------------------------------------------
    // つまみ
    // ------------------------------------------------------------------

    /** つまみの値の文字（{@code value} が無いか数でなければ、範囲の中央。範囲の中の、刻みの値へ丸めてある）。 */
    public String text() {
        return HtmlNumbers.text(value());
    }

    /** つまみの値の位置（0〜1。範囲が空なら 0）。 */
    public double fraction() {
        double width = max.subtract(min).doubleValue();
        return width > 0 ? value().subtract(min).doubleValue() / width : 0;
    }

    /** つまみを {@code ratio}（0〜1）の位置へ動かした値の文字。 */
    public String at(double ratio) {
        return HtmlNumbers.text(snap(min.add(max.subtract(min).multiply(BigDecimal.valueOf(ratio)))));
    }

    /** つまみを 1 刻み（{@code page} なら範囲の 10 分の 1 か 1 刻みの、大きい方）だけ、{@code direction}（1 か -1）へ動かした値の文字。 */
    public String moved(int direction, boolean page) {
        BigDecimal width = max.subtract(min), by = step != null ? step : width.divide(FINE_STEPS);
        if (page) by = by.max(width.divide(PAGES));
        return HtmlNumbers.text(snap(direction > 0 ? value().add(by) : value().subtract(by)));
    }

    private BigDecimal value() {
        BigDecimal v = current();
        return snap(v != null ? v : min.add(max.subtract(min).divide(BigDecimal.TWO)));
    }

    /** 数の文字 {@code s} に最も近い、つまみの取れる値（数でなければ null）。 */
    @Nullable
    public String nearest(String s) {
        BigDecimal v = HtmlNumbers.parse(s.strip());
        return v == null ? null : HtmlNumbers.text(snap(v));
    }

    /** 範囲の中の、最も近い刻みの値（刻みの値が範囲に無ければ、範囲へ収めただけの値）。 */
    private BigDecimal snap(BigDecimal value) {
        BigDecimal inside = value.max(min).min(max);
        if (step == null) return inside;
        BigDecimal near = onStep(inside, RoundingMode.HALF_UP);
        if (near.compareTo(max) > 0) near = near.subtract(step);
        else if (near.compareTo(min) < 0) near = near.add(step);
        return near.compareTo(min) < 0 || near.compareTo(max) > 0 ? inside : near;
    }

    // ------------------------------------------------------------------
    // 数の欄
    // ------------------------------------------------------------------

    /** 数の欄の値を、上下の矢印で {@code direction}（1 か -1）へ 1 刻み動かした文字（動かないなら null）。数の入っていない欄は 0 から数える。 */
    @Nullable
    public String stepped(int direction) {
        BigDecimal now = current(), next = next(now, direction > 0);
        return next == null || now != null && HtmlNumbers.text(next).equals(HtmlNumbers.text(now)) ? null : HtmlNumbers.text(next);
    }

    @Nullable
    private BigDecimal next(@Nullable BigDecimal now, boolean up) {
        BigDecimal near = up ? min : max, far = up ? max : min; // 範囲の外からは、まず近い端へ
        if (now != null && near != null && (up ? now.compareTo(near) < 0 : now.compareTo(near) > 0)) return near;
        if (now != null && far != null && (up ? now.compareTo(far) >= 0 : now.compareTo(far) <= 0)) return null;
        BigDecimal from = now != null ? now : BigDecimal.ZERO, by = step != null ? step : BigDecimal.ONE;
        BigDecimal to = !mismatches(from) ? (up ? from.add(by) : from.subtract(by)) : onStep(from, up ? RoundingMode.CEILING : RoundingMode.FLOOR);
        if (min != null && to.compareTo(min) < 0) to = step == null ? min : onStep(min, RoundingMode.CEILING);
        if (max != null && to.compareTo(max) > 0) to = step == null ? max : onStep(max, RoundingMode.FLOOR);
        return to;
    }

    // ------------------------------------------------------------------
    // 検証（HTML §4.10.21.2）
    // ------------------------------------------------------------------

    /** 今の値が妥当な数でないか。 */
    boolean isBad() { return current() == null; }

    boolean isUnderflow() { return min != null && !isBad() && current().compareTo(min) < 0; }

    boolean isOverflow() { return max != null && !isBad() && current().compareTo(max) > 0; }

    boolean isStepMismatch() { return !isBad() && mismatches(current()); }

    // ------------------------------------------------------------------

    /** {@code value} に書いてある数（妥当な数でなければ null）。 */
    @Nullable
    private BigDecimal current() {
        return HtmlNumbers.parse(input.getAttribute("value"));
    }

    private boolean mismatches(BigDecimal value) {
        return step != null && onStep(value, RoundingMode.FLOOR).compareTo(value) != 0;
    }

    /** {@code value} を、始まりから数えた刻みの値へ丸める。 */
    private BigDecimal onStep(BigDecimal value, RoundingMode rounding) {
        return base.add(value.subtract(base).divide(step, 0, rounding).multiply(step));
    }
}
