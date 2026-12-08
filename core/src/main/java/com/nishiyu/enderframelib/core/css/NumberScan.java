package com.nishiyu.enderframelib.core.css;

/**
 * 前後に空白の無い字句が CSS の数（符号・整数部・小数部）か、数と ASCII の英字だけの単位（{@code 1.5}・{@code 20px}・{@code 2lh}）かを、
 * 字句の木も部分の文字列も作らずに読む（M8-4 ①）。指数・逃がし文字・数式などは読まず、呼び手が字句解析に任せる（答えは字句解析と同じ）。
 */
final class NumberScan {
    private NumberScan() {}

    /** 数の後の単位の始まり（単位が無ければ {@code text.length()}）。数と英字の単位だけの字句でなければ -1。 */
    static int unitStart(String text) {
        return unitStart(text, 0, text.length());
    }

    /** {@link #unitStart(String)} の、{@code text} の {@code [from, n)} の部分の版（部分の文字列を作らない）。 */
    static int unitStart(String text, int from, int n) {
        int i = from;
        if (i < n && (text.charAt(i) == '+' || text.charAt(i) == '-')) i++;
        int digits = 0;
        while (i < n && isDigit(text.charAt(i))) {
            i++;
            digits++;
        }
        if (i < n && text.charAt(i) == '.') {
            i++;
            int fraction = 0;
            while (i < n && isDigit(text.charAt(i))) {
                i++;
                fraction++;
            }
            if (fraction == 0) return -1;
            digits += fraction;
        }
        if (digits == 0) return -1;
        int unit = i;
        if (i < n && (text.charAt(i) == 'e' || text.charAt(i) == 'E')) {
            // 指数（1e3）か単位（em・ex）か: e の後が数字か、符号と数字なら指数（字句解析に任せる）
            int k = i + 1;
            if (k < n && (text.charAt(k) == '+' || text.charAt(k) == '-')) k++;
            if (k < n && isDigit(text.charAt(k))) return -1;
        }
        while (i < n && isAsciiLetter(text.charAt(i))) i++;
        return i == n ? unit : -1;
    }

    /** {@link #unitStart} が読んだ字句 {@code text} の、{@code end}（単位の始まり）までの数の値。 */
    static double value(String text, int end) {
        return value(text, 0, end);
    }

    /** {@link #value(String, int)} の、{@code from} から始まる数の版。 */
    static double value(String text, int from, int end) {
        int i = from;
        boolean negative = false;
        char first = text.charAt(from);
        if (first == '+' || first == '-') {
            negative = first == '-';
            i++;
        }
        long mantissa = 0;
        int fraction = 0;
        boolean afterDot = false;
        for (; i < end; i++) {
            char c = text.charAt(i);
            if (c == '.') {
                afterDot = true;
                continue;
            }
            if (mantissa >= (1L << 53) / 10) return Double.parseDouble(text.substring(from, end)); // 長い数は丸めを Java に任せる
            mantissa = mantissa * 10 + (c - '0');
            if (afterDot) fraction++;
        }
        if (fraction > 22) return Double.parseDouble(text.substring(from, end));
        // 2^53 未満の整数を 10 の 22 乗以下（どちらも double で正確）で割るので、結果は正しく丸めた値（Double.parseDouble と同じ）
        double scale = 1;
        for (int k = 0; k < fraction; k++) scale *= 10; // 10 の 22 乗までは各段が正確
        double v = mantissa / scale;
        return negative ? -v : v;
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
}
