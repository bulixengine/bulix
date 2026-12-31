package io.github.bulixengine.core.l1_base.primitives.css_units;

/**
 * キーワード値の照合を、{@code trim().toLowerCase()} の新しい文字列を作らずに行う。
 * 算出スタイルの事実（{@link StyleFacts}）や空白・改行の扱いの判定が、構築のたびに文字列を 1〜2 個確保していたのを無くす。
 */
public final class KeywordMatch {
    private KeywordMatch() {}

    /** {@code value.trim().equalsIgnoreCase(lowerKeyword)} と同じ。{@code value} が null なら false。 */
    public static boolean is(String value, String lowerKeyword) {
        if (value == null) return false;
        int s = 0, e = value.length();
        while (s < e && value.charAt(s) <= ' ') s++;
        while (e > s && value.charAt(e - 1) <= ' ') e--;
        return e - s == lowerKeyword.length() && value.regionMatches(true, s, lowerKeyword, 0, e - s);
    }
}
