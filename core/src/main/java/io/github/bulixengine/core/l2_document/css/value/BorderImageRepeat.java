package io.github.bulixengine.core.l2_document.css.value;

import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.syntax.CssSyntax.Type;

import java.util.List;
import java.util.Locale;

/**
 * {@code border-image-repeat} の算出値（{@code [ stretch | repeat | round | space ]{1,2}}。CSS Backgrounds 3 §6.5）を 1 回だけ読んだ値
 * （BX-323B）。1 つ目が横（上・中央・下の区画）、2 つ目が縦（左・中央・右の区画）で、1 つなら両方に同じ値。
 *
 * <p>何が壊れていたか: 以前は読まずに全ての区画を伸ばしたので、辺の画像は 1 枚に引き伸ばされた（WPT の
 * css3-border-image-repeat-repeat）。</p>
 */
public final class BorderImageRepeat {
    /** 区画の 1 軸の並べ方。 */
    public enum Mode { STRETCH, REPEAT, ROUND, SPACE }

    /** 既定値（{@code stretch}）。 */
    public static final BorderImageRepeat STRETCH = new BorderImageRepeat("stretch", Mode.STRETCH, Mode.STRETCH);

    private final String text;
    private final Mode x;
    private final Mode y;

    private BorderImageRepeat(String text, Mode x, Mode y) {
        this.text = text;
        this.x = x;
        this.y = y;
    }

    /** 値を読む。null は null、読めなければ {@link #STRETCH}。 */
    public static BorderImageRepeat parse(String value) {
        return parse(value, null);
    }

    /** {@link #parse(String)} の、読んだ値 {@code values}（null なら字句から読む）の版。字句を読み直さない。 */
    public static BorderImageRepeat parse(String value, List<ComponentValue> values) {
        if (value == null) return null;
        List<ComponentValue> words = CssSyntax.trim(CssSyntax.valuesOf(value, values));
        Mode[] modes = new Mode[2];
        int n = 0;
        for (ComponentValue c : words) {
            CssSyntax.Token t = CssSyntax.tokenOf(c);
            if (t != null && t.type() == Type.WHITESPACE) continue;
            Mode m = t != null && t.type() == Type.IDENT ? mode(t.value()) : null;
            if (m == null || n == 2) return new BorderImageRepeat(value, Mode.STRETCH, Mode.STRETCH);
            modes[n++] = m;
        }
        if (n == 0) return new BorderImageRepeat(value, Mode.STRETCH, Mode.STRETCH);
        return new BorderImageRepeat(value, modes[0], n == 2 ? modes[1] : modes[0]);
    }

    private static Mode mode(String word) {
        return switch (word.toLowerCase(Locale.ROOT)) {
            case "stretch" -> Mode.STRETCH;
            case "repeat" -> Mode.REPEAT;
            case "round" -> Mode.ROUND;
            case "space" -> Mode.SPACE;
            default -> null;
        };
    }

    /** {@code r} が null なら既定値。 */
    public static BorderImageRepeat orStretch(BorderImageRepeat r) {
        return r == null ? STRETCH : r;
    }

    /** 横の並べ方（上・中央・下の区画）。 */
    public Mode x() {
        return x;
    }

    /** 縦の並べ方（左・中央・右の区画）。 */
    public Mode y() {
        return y;
    }

    /** 算出値の書き方（宣言のまま）。 */
    public String cssText() {
        return text;
    }

    /** 同じ書き方なら等しい。 */
    @Override
    public boolean equals(Object o) {
        return o instanceof BorderImageRepeat r && text.equals(r.text);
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
