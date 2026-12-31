package io.github.bulixengine.core.l2_document.css.keyword_types;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * {@code font-variant} の算出の値（BX-325 ④。以前は宣言の文字列のまま持っていた）。成分は CSS Fonts 4 §6.11 の順（合字・大文字・
 * 異体字・数字・東アジア・位置・絵文字）に並べ直して持つ。{@code normal}・{@code none} は成分 1 つ。
 *
 * @param parts 成分（キーワードか、{@code stylistic(…)} などの関数の書き方。上の順）
 */
public record FontVariant(List<String> parts) {

    public static final FontVariant NORMAL = new FontVariant(List.of("normal"));
    public static final FontVariant NONE = new FontVariant(List.of("none"));

    /** 成分の順。関数は名前に {@code (} を付けて置く。 */
    private static final List<String> ORDER = List.of("normal", "none",
            "common-ligatures", "no-common-ligatures", "discretionary-ligatures", "no-discretionary-ligatures", "historical-ligatures",
            "no-historical-ligatures", "contextual", "no-contextual",
            "small-caps", "all-small-caps", "petite-caps", "all-petite-caps", "unicase", "titling-caps",
            "stylistic(", "historical-forms", "styleset(", "character-variant(", "swash(", "ornaments(", "annotation(",
            "lining-nums", "oldstyle-nums", "proportional-nums", "tabular-nums", "diagonal-fractions", "stacked-fractions", "ordinal",
            "slashed-zero",
            "jis78", "jis83", "jis90", "jis04", "simplified", "traditional", "full-width", "proportional-width", "ruby",
            "sub", "super",
            "text", "emoji", "unicode");

    public FontVariant {
        parts = List.copyOf(parts);
    }

    /** 値 {@code value}（文法で確かめた字句）。知らない成分があれば null。 */
    public static FontVariant parse(String value) {
        if (value == null) return null;
        String v = value.trim();
        if (v.equalsIgnoreCase("normal")) return NORMAL; // font の展開が置く値（確保しない）
        if (v.equalsIgnoreCase("none")) return NONE;
        List<String> words = words(v);
        if (words.isEmpty()) return null;
        List<String> out = new ArrayList<>(words.size());
        for (String w : words) {
            if (rank(w) < 0) return null;
            out.add(w);
        }
        out.sort((a, b) -> Integer.compare(rank(a), rank(b)));
        return new FontVariant(out);
    }

    /** CSS の書き方（成分を上の順で空白で並べる）。 */
    public String cssText() {
        return String.join(" ", parts);
    }

    private static int rank(String word) {
        int paren = word.indexOf('(');
        return ORDER.indexOf(paren >= 0 ? word.substring(0, paren + 1) : word);
    }

    /** 括弧の外の空白で分けた語（関数は 1 語。キーワードは小文字に）。 */
    private static List<String> words(String value) {
        List<String> out = new ArrayList<>();
        int depth = 0, start = -1;
        for (int i = 0; i <= value.length(); i++) {
            char c = i < value.length() ? value.charAt(i) : ' ';
            if (c == '(') depth++;
            else if (c == ')') depth--;
            boolean space = Character.isWhitespace(c) && depth == 0;
            if (!space && start < 0) start = i;
            if (space && start >= 0) {
                String w = value.substring(start, i);
                int paren = w.indexOf('(');
                out.add(paren < 0 ? w.toLowerCase(Locale.ROOT) : w.substring(0, paren).toLowerCase(Locale.ROOT) + w.substring(paren));
                start = -1;
            }
        }
        return out;
    }

    /** 最初のフレームで呼ばれるので手で書く（record の自動の比較は、初めて呼ぶと JVM が比べるためのクラスを作り、起動が遅くなる）。 */
    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof FontVariant v && Objects.equals(parts, v.parts);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(parts);
    }
}
