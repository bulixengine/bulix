package io.github.bulixengine.core.l2_document.css.css_syntax;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import java.util.ArrayList;
import java.util.List;

/** 読んだ値を語（最上位の空白で区切った並び）・層（最上位の {@code ,} で区切った組）に分け、繋ぎ直す純粋関数。語が何の値かは知らない。 */
public final class CssWords {
    private CssWords() {}
    /** 語を繋ぐ空白（{@link #join}）。 */
    private static final ComponentValue SPACE = new CssSyntax.Preserved(new Token(CssSyntax.Type.WHITESPACE, " ", 0, null, false, " ", 0, 0));

    /** 層を繋ぐ {@code ,}（{@link #joinLayers}）。 */
    private static final ComponentValue COMMA = new CssSyntax.Preserved(new Token(CssSyntax.Type.COMMA, ",", 0, null, false, ",", 0, 0));

    /** 値 {@code value} の、最上位の空白で区切った語の並び。 */
    public static List<List<ComponentValue>> words(ParsedValue value) {
        List<List<ComponentValue>> out = new ArrayList<>(4);
        for (List<ComponentValue> part : CssSyntax.splitOnWhitespace(value.values())) {
            List<ComponentValue> t = CssSyntax.trim(part);
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** 値 {@code value} の、最上位の {@code ,} で区切った組（層）。 */
    public static List<List<ComponentValue>> layers(ParsedValue value) {
        return CssSyntax.split(value.values(), CssSyntax.Type.COMMA);
    }

    /** 語 {@code from}〜{@code to}（含まない）の値（字句は語の間に空白 1 つ。列は読んだ語をそのまま繋ぐ）。 */
    public static ParsedValue value(List<List<ComponentValue>> words, int from, int to) {
        return new ParsedValue(text(words, from, to), join(words, from, to));
    }

    /** 語 1 つの値。 */
    public static ParsedValue value(List<ComponentValue> word) {
        return new ParsedValue(CssSyntax.serialize(word), word);
    }

    /** 値 {@code parts} を空白で繋いだ値（{@code grid-template-rows: [a] auto 40px}）。 */
    public static ParsedValue join(List<ParsedValue> parts) {
        if (parts.size() == 1) return parts.getFirst();
        StringBuilder text = new StringBuilder();
        List<ComponentValue> values = new ArrayList<>();
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                text.append(' ');
                values.add(SPACE);
            }
            text.append(parts.get(i).text());
            values.addAll(parts.get(i).values());
        }
        return new ParsedValue(text.toString(), values);
    }

    /** 層ごとの値 {@code layers} を {@code ", "} で繋いだ値（{@code background-image: a, b}）。 */
    public static ParsedValue joinLayers(List<ParsedValue> layers) {
        if (layers.size() == 1) return layers.getFirst();
        StringBuilder text = new StringBuilder();
        List<ComponentValue> values = new ArrayList<>();
        for (int i = 0; i < layers.size(); i++) {
            if (i > 0) {
                text.append(", ");
                values.add(COMMA);
                values.add(SPACE);
            }
            text.append(layers.get(i).text());
            values.addAll(layers.get(i).values());
        }
        return new ParsedValue(text.toString(), values);
    }

    /** 語 {@code from}〜{@code to}（含まない）を 1 つの字句に（語の間は空白 1 つ）。 */
    static String text(List<List<ComponentValue>> words, int from, int to) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) {
            if (i > from) sb.append(' ');
            sb.append(CssSyntax.serialize(words.get(i)));
        }
        return sb.toString();
    }

    static String text(List<ComponentValue> word) {
        return CssSyntax.serialize(word);
    }

    /** 語 {@code from}〜{@code to} を 1 つのコンポーネント値の列に（語の間に空白を挟む）。 */
    public static List<ComponentValue> join(List<List<ComponentValue>> words, int from, int to) {
        if (to - from == 1) return words.get(from);
        List<ComponentValue> out = new ArrayList<>();
        for (int i = from; i < to; i++) {
            if (i > from) out.add(SPACE);
            out.addAll(words.get(i));
        }
        return out;
    }

    /** 語が区切りの記号 {@code c}（{@code /} など）1 つか。 */
    public static boolean isDelim(List<ComponentValue> word, char c) {
        return word.size() == 1 && CssSyntax.tokenOf(word.getFirst()) instanceof Token t && t.isDelim(c);
    }

    /** 語が識別子 {@code ident}（大文字小文字を区別しない）1 つか。 */
    public static boolean isIdent(List<ComponentValue> word, String ident) {
        return word.size() == 1 && CssSyntax.tokenOf(word.getFirst()) instanceof Token t && t.isIdent(ident);
    }

    /**
     * 最上位の {@code /} を語として切り出した並び（{@code center/cover} は 3 語。{@code calc(1px / 2)} の中の {@code /} は切らない）。
     */
    public static List<List<ComponentValue>> wordsWithSlash(List<ComponentValue> values) {
        List<List<ComponentValue>> out = new ArrayList<>();
        List<ComponentValue> cur = new ArrayList<>();
        for (ComponentValue v : values) {
            boolean slash = CssSyntax.tokenOf(v) instanceof Token t && t.isDelim('/');
            if (slash || CssSyntax.isWhitespace(v)) {
                if (!cur.isEmpty()) out.add(cur);
                cur = new ArrayList<>();
                if (slash) out.add(List.of(v));
            } else {
                cur.add(v);
            }
        }
        if (!cur.isEmpty()) out.add(cur);
        return out;
    }

    /** 1〜4 語を上・右・下・左へ配る（CSS Backgrounds 3 §4 の 1〜4 値の規則）。語の数が合わなければ null。 */
    public static ParsedValue[] fourSides(List<List<ComponentValue>> words) {
        int n = words.size();
        if (n == 0 || n > 4) return null;
        ParsedValue[] p = new ParsedValue[n];
        for (int i = 0; i < n; i++) p[i] = value(words.get(i));
        return switch (n) {
            case 1 -> new ParsedValue[]{p[0], p[0], p[0], p[0]};
            case 2 -> new ParsedValue[]{p[0], p[1], p[0], p[1]};
            case 3 -> new ParsedValue[]{p[0], p[1], p[2], p[1]};
            default -> p;
        };
    }
}
