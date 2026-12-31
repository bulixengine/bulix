package io.github.bulixengine.core.l2_document.css.keyword_types;

import java.util.Locale;

/**
 * {@code aspect-ratio} の算出値（CSS Sizing 4 §5.1: {@code auto || <ratio>}。BX-317B。以前は文字列のまま持ち、レイアウトが読むたびに
 * {@code auto} を消して {@code /} で切っていた）。{@code width} は 0 以上、{@code height} は省けば 1。比を書かなければ NaN。
 *
 * @param auto 置換要素は内在の比を優先する（{@code auto}）
 */
public record CssRatio(boolean auto, double width, double height) {

    public static final CssRatio AUTO = new CssRatio(true, Double.NaN, Double.NaN);

    /** 字句を読む（数は 0 以上の数だけ。数式は読まない）。読めなければ null。 */
    public static CssRatio parse(String value) {
        if (value == null) return null;
        String v = value.trim().toLowerCase(Locale.ROOT);
        if (v.equals("auto")) return AUTO;
        boolean auto = false;
        if (v.startsWith("auto ")) {
            auto = true;
            v = v.substring(5).trim();
        } else if (v.endsWith(" auto")) {
            auto = true;
            v = v.substring(0, v.length() - 5).trim();
        }
        int slash = v.indexOf('/');
        double w = number(slash < 0 ? v : v.substring(0, slash));
        double h = slash < 0 ? 1 : number(v.substring(slash + 1));
        return Double.isNaN(w) || Double.isNaN(h) ? null : new CssRatio(auto, w, h);
    }

    private static double number(String s) {
        String t = s.trim();
        if (t.isEmpty()) return Double.NaN;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (!(c >= '0' && c <= '9' || c == '.' || c == 'e' || c == 'E' || c == '+' || (c == '-' && i > 0))) return Double.NaN;
        }
        try {
            double d = Double.parseDouble(t);
            return d >= 0 && Double.isFinite(d) ? d : Double.NaN;
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** 幅 / 高さ（比が無い・退化した比〈どちらかが 0〉なら NaN）。 */
    public float value() {
        return width > 0 && height > 0 ? (float) (width / height) : Float.NaN;
    }

    /** 算出値の書き方（{@code auto}・{@code 16 / 9}・{@code auto 1 / 1}）。 */
    public String cssText() {
        if (Double.isNaN(width)) return "auto";
        return (auto ? "auto " : "") + num(width) + " / " + num(height);
    }

    private static String num(double d) {
        return java.math.BigDecimal.valueOf(d).stripTrailingZeros().toPlainString();
    }
}
