package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.CssSyntax.ComponentValue;
import io.github.bulixengine.core.css.LengthResolver.CompiledLength;

import java.util.List;

/**
 * 角の半径のロングハンド（{@code border-top-left-radius} ほか。{@code <length-percentage [0,∞]>{1,2}}。CSS Backgrounds 3 §5.1）を、横と縦の
 * 長さ（{@code calc()} も 1 つの値）に 1 回だけ読んだ値（M9-3B ②）。1 語の角は横と縦が同じ。横の % は箱の幅、縦の % は箱の高さが基準。
 *
 * <p>何が壊れていたか: 以前は算出値の文字列のまま持ち、スタイルを解き直すたびに（リサイズでは毎フレーム全ての角丸の箱で）% と
 * ビューポートの単位を探して字句へ分け、半径を読み直していた（プロセスで共有した字句の表の最大の読み手）。</p>
 */
public final class CornerRadius {

    private final String text;
    private final CompiledLength x;
    private final CompiledLength y;
    /** 半径が箱の寸法とビューポートに依らない（%・ビューポートの単位を式の中にも含まない）か。 */
    private final boolean fixed;

    private CornerRadius(String text, CompiledLength x, CompiledLength y, boolean fixed) {
        this.text = text;
        this.x = x;
        this.y = y;
        this.fixed = fixed;
    }

    /** 値を読む。null は null。 */
    public static CornerRadius parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    static CornerRadius parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        return of(value, CssSyntax.trim(CssSyntax.valuesOf(value, values)));
    }

    /** 読んだ値 {@code values}（前後の空白を除いた 1〜2 語）から。{@code text} は算出値の書き方。 */
    static CornerRadius of(String text, List<ComponentValue> values) {
        List<List<ComponentValue>> words = CssSyntax.splitOnWhitespace(values);
        if (words.isEmpty()) return new CornerRadius(text, CompiledLength.ZERO, CompiledLength.ZERO, true);
        CompiledLength x = length(words.getFirst());
        CompiledLength y = words.size() > 1 ? length(words.get(1)) : x;
        return new CornerRadius(text, x, y, fixed(x) && fixed(y));
    }

    private static CompiledLength length(List<ComponentValue> word) {
        return LengthResolver.compile(CssSyntax.serialize(word), word);
    }

    private static boolean fixed(CompiledLength l) {
        return switch (l.unit()) {
            case PIXELS, EM, REM, NONE -> true;
            case EXPRESSION -> !UnitText.hasPercentOrViewportUnit(l.raw(), List.of(l.expression()));
            default -> false;
        };
    }

    /** 横の半径（px。% は箱の幅 {@code w}）。 */
    float x(float w, float vw, float vh, float fontPx, float rootFontPx) {
        return x.paintPx(w, vw, vh, fontPx, rootFontPx);
    }

    /** 縦の半径（px。% は箱の高さ {@code h}）。 */
    float y(float h, float vw, float vh, float fontPx, float rootFontPx) {
        return y.paintPx(h, vw, vh, fontPx, rootFontPx);
    }

    /** 半径が箱の寸法とビューポートに依らないか（字の大きさには依ってよい）。 */
    boolean fixed() {
        return fixed;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof CornerRadius c && text.equals(c.text);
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
