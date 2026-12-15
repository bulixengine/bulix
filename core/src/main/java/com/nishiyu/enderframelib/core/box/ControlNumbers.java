package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.dom.element.ControlKind;
import com.nishiyu.enderframelib.core.dom.element.ElementDefinition;
import com.nishiyu.enderframelib.core.dom.element.ElementRole;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

/**
 * 数を値に持つ部品（{@code input type=range}・{@code progress}・{@code meter}）の値の位置（M9-3B ②）。箱を作るときに属性を HTML の規則で
 * 1 度だけ数へ解き、描画は写した割合（{@link DomValues#fraction}）だけを読む。
 *
 * <p>何が壊れていたか: 以前は描画が描くたびに属性の文字を {@code Float.parseFloat} で読み直し、HTML の数の規則（前の空白・後ろの余りを許す）と
 * 違って {@code "40px"} を読めずに既定の値にした。値の無い range は {@code min}・{@code max} に依らず 50 を置き（{@code max=10} なら右端。
 * 規則は範囲の中央）、{@code step} で値を丸めず、{@code progress} が持たない {@code min} を読み、{@code max} が 0 以下の {@code progress} を
 * 既定の 1 にしなかった。</p>
 */
final class ControlNumbers {
    private ControlNumbers() {}

    /**
     * 色の入力の値の色（HTML §4.10.5.1.15。不透明の ARGB）: {@code value} が妥当な単純な色（{@code #} と 16 進の 6 桁。大文字・小文字を問わない）なら
     * その色、そうでなければ（値が無い・色の名前・3 桁・{@code rgb()} を含む）黒 {@code #000000}。以前は描画が値を CSS の色として読み、値の無い入力を
     * エンジン独自の水色 {@code #89b4fa} で描いた。
     */
    static int color(HtmlNode n) {
        String v = n.getAttribute("value");
        if (v == null || v.length() != 7 || v.charAt(0) != '#') return 0xFF000000;
        int rgb = 0;
        for (int i = 1; i < 7; i++) {
            char c = v.charAt(i); // ASCII の 16 進だけ（Character.digit は全角の数字も読む）
            int d = c >= '0' && c <= '9' ? c - '0' : c >= 'a' && c <= 'f' ? c - 'a' + 10 : c >= 'A' && c <= 'F' ? c - 'A' + 10 : -1;
            if (d < 0) return 0xFF000000;
            rgb = rgb << 4 | d;
        }
        return 0xFF000000 | rgb;
    }

    /** 数の部品でない要素の値（{@link DomValues#fraction} の既定）。 */
    static final float NONE = Float.NaN;

    /**
     * 要素 {@code n} の値の位置（0〜1）。range は値の範囲の中の位置、progress は {@code value / max}、meter は {@code min}〜{@code max} の中の
     * 位置。値を持たない progress（不定の進み具合）は 0。数の部品でなければ {@link #NONE}。
     */
    static float fraction(HtmlNode n, ElementDefinition def) {
        if (def.control() == ControlKind.RANGE) return range(n);
        if (def.role() == ElementRole.PROGRESS) return progress(n);
        if (def.role() == ElementRole.METER) return meter(n);
        return NONE;
    }

    /**
     * range（HTML §4.10.5.1.13）: 既定の最小 0・最大 100（最大が最小より小さければ最小）。値が無い・読めなければ範囲の中央、範囲の外は端へ、
     * {@code step}（既定 1。{@code any} は丸めない）の刻みの最も近い値へ丸める（等しく近ければ大きい方。HTML §4.10.5.3.8）。刻みの値が範囲に
     * 無ければ丸めない。刻みの基点は最小（Chrome の {@code RangeInputType} と同じ。HTML の step base は {@code min} が無ければ {@code value}
     * 属性を基点にするが、Chrome は range では最小を使う）。
     */
    static float range(HtmlNode n) {
        double min = numberOr(n.getAttribute("min"), 0), max = numberOr(n.getAttribute("max"), 100);
        if (max < min) max = min;
        double value = number(n.getAttribute("value"));
        if (Double.isNaN(value)) value = min + (max - min) / 2;
        value = Math.clamp(value, min, max);
        String stepAttr = n.getAttribute("step");
        if (stepAttr == null || !stepAttr.strip().equalsIgnoreCase("any")) {
            double step = number(stepAttr);
            if (!(step > 0)) step = 1;
            value = snap(value, min, step, min, max);
        }
        return max > min ? (float) ((value - min) / (max - min)) : 0f;
    }

    /** {@code value} を {@code base + k * step} のうち {@code [min, max]} に入る最も近い値へ（等しければ大きい方。入る値が無ければそのまま）。 */
    static double snap(double value, double base, double step, double min, double max) {
        double k = Math.floor((value - base) / step);
        double lo = base + k * step, hi = lo + step;
        double best = value - lo < hi - value ? lo : hi;
        if (best > max) best = lo;
        if (best < min) best = hi;
        return best < min || best > max ? value : best;
    }

    /**
     * progress（HTML §4.10.13）: {@code max} は 0 より大きい数（でなければ 1）。値が無い・読めなければ不定（0 を描く）。値は 0〜{@code max} へ。
     * {@code min} は無い。
     */
    static float progress(HtmlNode n) {
        double value = number(n.getAttribute("value"));
        if (Double.isNaN(value)) return 0f;
        double max = number(n.getAttribute("max"));
        if (!(max > 0)) max = 1;
        return (float) (Math.clamp(value, 0, max) / max);
    }

    /** meter（HTML §4.10.14）: 最小 0・最大 1 が既定（最大が最小より小さければ最小）、値は既定 0 で範囲へ。範囲が空なら 0。 */
    static float meter(HtmlNode n) {
        double min = numberOr(n.getAttribute("min"), 0), max = numberOr(n.getAttribute("max"), 1);
        if (max < min) max = min;
        double value = Math.clamp(numberOr(n.getAttribute("value"), 0), min, max);
        return max > min ? (float) ((value - min) / (max - min)) : 0f;
    }

    private static double numberOr(String s, double fallback) {
        double v = number(s);
        return Double.isNaN(v) ? fallback : v;
    }

    /**
     * HTML の浮動小数点数の値の解析（HTML §2.3.4.3 rules for parsing floating-point number values）。前の ASCII の空白を飛ばし、
     * 数の後ろの余り（{@code "40px"} の {@code px}）は読まない。読めなければ・無限なら NaN。
     */
    static double number(String s) {
        if (s == null) return Double.NaN;
        int i = 0, len = s.length();
        while (i < len && isAsciiWhitespace(s.charAt(i))) i++;
        if (i >= len) return Double.NaN;
        double sign = 1;
        char c = s.charAt(i);
        if (c == '-') {
            sign = -1;
            if (++i >= len) return Double.NaN;
        } else if (c == '+') {
            if (++i >= len) return Double.NaN;
        }
        c = s.charAt(i);
        if (c == '.' && i + 1 < len && isDigit(s.charAt(i + 1))) {
            // 「.5」は「0.5」と読む
        } else if (!isDigit(c)) {
            return Double.NaN;
        }
        int start = i;
        while (i < len && isDigit(s.charAt(i))) i++;
        if (i < len && s.charAt(i) == '.' && i + 1 < len && isDigit(s.charAt(i + 1))) {
            i++;
            while (i < len && isDigit(s.charAt(i))) i++;
        }
        int mantissaEnd = i;
        if (i < len && (s.charAt(i) == 'e' || s.charAt(i) == 'E')) {
            int e = i + 1;
            if (e < len && (s.charAt(e) == '-' || s.charAt(e) == '+')) e++;
            if (e < len && isDigit(s.charAt(e))) {
                while (e < len && isDigit(s.charAt(e))) e++;
                mantissaEnd = e;
            }
        }
        double v;
        try {
            v = Double.parseDouble(s.substring(start, mantissaEnd));
        } catch (NumberFormatException ex) {
            return Double.NaN;
        }
        v *= sign;
        return Double.isInfinite(v) ? Double.NaN : v;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isAsciiWhitespace(char c) {
        return c == ' ' || c == '\t' || c == '\n' || c == '\f' || c == '\r';
    }
}
