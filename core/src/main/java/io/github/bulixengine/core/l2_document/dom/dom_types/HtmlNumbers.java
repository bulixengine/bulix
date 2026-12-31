package io.github.bulixengine.core.l2_document.dom.dom_types;

import java.math.BigDecimal;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Nullable;

/** HTML の数の文字（HTML §2.3.4.3）: 部品の値と {@code min}・{@code max}・{@code step} の読み書き（BX-402）。 */
public final class HtmlNumbers {
    /** 妥当な浮動小数点数（valid floating-point number）。前後の空白・{@code +} で始まる数・後ろの余りは許さない。 */
    private static final Pattern VALID = Pattern.compile("-?(?:\\d+(?:\\.\\d+)?|\\.\\d+)(?:[eE][+-]?\\d+)?");
    /** これより長い数は、倍精度の数を経て読む（桁の数だけ計算が重くなるのを止める）。 */
    private static final int LONGEST_EXACT = 64;

    private HtmlNumbers() {}

    /**
     * 妥当な数の、丸めの無い値（妥当でない・無い・倍精度で無限になるなら null）。十進のまま持つのは、{@code 0.1} の刻みを足した値が
     * {@code 0.30000000000000004} にならないように。
     */
    @Nullable
    public static BigDecimal parse(@Nullable String s) {
        if (s == null || !VALID.matcher(s).matches()) return null;
        double d = Double.parseDouble(s);
        if (Double.isInfinite(d)) return null;
        if (d == 0) return BigDecimal.ZERO; // 0 と、倍精度で 0 になる数（指数の桁だけが大きい数を展開しない）
        return s.length() > LONGEST_EXACT ? BigDecimal.valueOf(d) : new BigDecimal(s);
    }

    /** 数の最良の表現（HTML §2.3.4.3。JavaScript の {@code Number::toString} と同じ文字）。 */
    public static String text(BigDecimal value) {
        double d = value.doubleValue();
        if (d == 0) return "0";
        BigDecimal shortest = BigDecimal.valueOf(d).stripTrailingZeros();
        int exponent = shortest.precision() - shortest.scale() - 1;
        if (exponent >= -6 && exponent < 21) return shortest.toPlainString();
        String digits = shortest.unscaledValue().abs().toString();
        return (d < 0 ? "-" : "") + digits.charAt(0) + (digits.length() > 1 ? "." + digits.substring(1) : "")
                + (exponent < 0 ? "e" : "e+") + exponent;
    }
}
