package com.nishiyu.enderframelib.core.css;

import java.util.Map;

/**
 * 値がビューポート（{@code vw} / {@code vh} …）・コンテナ（{@code cqw} …）の単位、{@code var()}、{@code env()} を使い得るかの判定
 * （M5-8a で {@code StyleResolver} から分けた）。ビューポートの大きさが変わったときに解き直す要素を決める入力
 * （{@link StyleFacts#usesViewportUnits}）。正規表現（{@code Matcher}）を作らずに判定する。
 */
public final class ViewportUnits {
    private ViewportUnits() {}

    private static final String[] SUFFIXES = {"w", "h", "i", "b", "min", "max"};

    /** 値がビューポート・コンテナの単位、{@code var()}、{@code env()} を含むか。null は偽。 */
    public static boolean inValue(String v) {
        if (v == null) return false;
        int n = v.length();
        for (int i = 0; i < n; i++) {
            char c = v.charAt(i);
            if (c == '(' && i >= 3) {
                if (v.regionMatches(true, i - 3, "var", 0, 3) || v.regionMatches(true, i - 3, "env", 0, 3)) return true;
            }
            if (c >= '0' && c <= '9' && i + 1 < n) {
                int j = i + 1;
                char d = v.charAt(j);
                if ((d == 's' || d == 'S' || d == 'l' || d == 'L' || d == 'd' || d == 'D') && j + 1 < n
                        && (v.charAt(j + 1) == 'v' || v.charAt(j + 1) == 'V') && suffixAt(v, j + 2)) {
                    return true;
                }
                if ((d == 'v' || d == 'V') && suffixAt(v, j + 1)) return true;
                if ((d == 'c' || d == 'C') && j + 1 < n && (v.charAt(j + 1) == 'q' || v.charAt(j + 1) == 'Q')
                        && suffixAt(v, j + 2)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * 宣言の表のどれかの値が {@link #inValue} を満たすか。{@link StyleTable} なら、書き込みのたびに保っている答えを引く
     * （値の文字列を走査し直さない）。
     */
    public static boolean inTable(Map<String, String> raw) {
        if (raw instanceof StyleTable table) return table.anyValueDependsOnViewport();
        for (String value : raw.values()) {
            if (inValue(value)) return true;
        }
        return false;
    }

    /** 末尾の単位（w / h / i / b / min / max）が {@code at} から始まり、その直後が英字でないか。 */
    private static boolean suffixAt(String v, int at) {
        for (String suffix : SUFFIXES) {
            int end = at + suffix.length();
            if (v.regionMatches(true, at, suffix, 0, suffix.length())
                    && (end >= v.length() || !isAsciiLetter(v.charAt(end)))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAsciiLetter(char c) {
        return (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z');
    }
}
