package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.ValueComputer.CssWideKeyword;

import java.util.ArrayList;
import java.util.List;

/**
 * ショートハンドの値を語（最上位の空白で区切ったコンポーネント値の並び）に分け、語がどのロングハンドの値かを<b>そのロングハンドの文法</b>
 * で決める部品（BX-325 ②。決定 DB）。以前は展開器ごとにキーワードの集合（線の種類・繰り返し・箱・フォントの語など 10 個）を手で写して
 * 持ち、文法と 15 件を超えて食い違っていた（{@code flex-flow: balance}・{@code border: round(5px, 1px) solid red}・
 * {@code background: image-set(…)} を色と読むなど）。語の振り分けは宣言の表の文法 1 つだけを引く。
 *
 * <p>値は解析で読んだコンポーネント値（{@link ParsedValue}）のまま受け取り、文法の照合も展開した値も読んだ列の部分で作る（BX-325 ①。字句を
 * 語ごと・展開ごとに読み直さない）。</p>
 */
final class ShorthandWords {
    private ShorthandWords() {}

    /** 語を繋ぐ空白（{@link #join}）。 */
    private static final ComponentValue SPACE = new CssSyntax.Preserved(new Token(CssSyntax.Type.WHITESPACE, " ", 0, null, false, " ", 0, 0));
    /** 層を繋ぐ {@code ,}（{@link #joinLayers}）。 */
    private static final ComponentValue COMMA = new CssSyntax.Preserved(new Token(CssSyntax.Type.COMMA, ",", 0, null, false, ",", 0, 0));

    /** 値 {@code value} の、最上位の空白で区切った語の並び。 */
    static List<List<ComponentValue>> words(ParsedValue value) {
        List<List<ComponentValue>> out = new ArrayList<>(4);
        for (List<ComponentValue> part : CssSyntax.splitOnWhitespace(value.values())) {
            List<ComponentValue> t = CssSyntax.trim(part);
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }

    /** 値 {@code value} の、最上位の {@code ,} で区切った組（層）。 */
    static List<List<ComponentValue>> layers(ParsedValue value) {
        return CssSyntax.split(value.values(), CssSyntax.Type.COMMA);
    }

    /** 語 {@code from}〜{@code to}（含まない）の値（字句は語の間に空白 1 つ。列は読んだ語をそのまま繋ぐ）。 */
    static ParsedValue value(List<List<ComponentValue>> words, int from, int to) {
        return new ParsedValue(text(words, from, to), join(words, from, to));
    }

    /** 語 1 つの値。 */
    static ParsedValue value(List<ComponentValue> word) {
        return new ParsedValue(CssSyntax.serialize(word), word);
    }

    /** 値 {@code parts} を空白で繋いだ値（{@code grid-template-rows: [a] auto 40px}）。 */
    static ParsedValue join(List<ParsedValue> parts) {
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
    static ParsedValue joinLayers(List<ParsedValue> layers) {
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
    static List<ComponentValue> join(List<List<ComponentValue>> words, int from, int to) {
        if (to - from == 1) return words.get(from);
        List<ComponentValue> out = new ArrayList<>();
        for (int i = from; i < to; i++) {
            if (i > from) out.add(SPACE);
            out.addAll(words.get(i));
        }
        return out;
    }

    /**
     * コンポーネント値の列 {@code values} がロングハンド {@code longhand} の値として受け取れるか（宣言の表の文法と受理の関数。CSS 全域
     * キーワードはショートハンドの中の語にはなれないので偽）。
     */
    static boolean fits(String longhand, List<ComponentValue> values) {
        if (values.size() == 1 && CssSyntax.tokenOf(values.getFirst()) instanceof Token t && t.is(CssSyntax.Type.IDENT)
                && CssWideKeyword.of(t.value()) != null) {
            return false;
        }
        PropertyRegistry.Property p = PropertyRegistry.get(longhand);
        if (p == null) return false;
        if (p.grammar() != null) {
            if (!p.grammar().matches(values)) return false;
            return p.validator() == null || p.validator().test(CssSyntax.serialize(values));
        }
        return CompiledDeclarations.accepts(longhand, ParsedValue.of(values));
    }

    /** 語 1 つが {@code longhand} の値か。 */
    static boolean fitsWord(String longhand, List<List<ComponentValue>> words, int i) {
        return fits(longhand, words.get(i));
    }

    /** 語 {@code from}〜{@code to} がまとめて {@code longhand} の値か。 */
    static boolean fitsRun(String longhand, List<List<ComponentValue>> words, int from, int to) {
        return fits(longhand, join(words, from, to));
    }

    /** 語が区切りの記号 {@code c}（{@code /} など）1 つか。 */
    static boolean isDelim(List<ComponentValue> word, char c) {
        return word.size() == 1 && CssSyntax.tokenOf(word.getFirst()) instanceof Token t && t.isDelim(c);
    }

    /** 語が識別子 {@code ident}（大文字小文字を区別しない）1 つか。 */
    static boolean isIdent(List<ComponentValue> word, String ident) {
        return word.size() == 1 && CssSyntax.tokenOf(word.getFirst()) instanceof Token t && t.isIdent(ident);
    }

    /**
     * 最上位の {@code /} を語として切り出した並び（{@code center/cover} は 3 語。{@code calc(1px / 2)} の中の {@code /} は切らない）。
     */
    static List<List<ComponentValue>> wordsWithSlash(List<ComponentValue> values) {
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

    /**
     * 語の並び {@code words} を、順不同（{@code ||}）の成分 {@code slots}（ロングハンドの名前と 1 成分の語の数の上限）へ割り当てる。
     * 各成分は高々 1 回で、1 つの成分の値は続いた語。どれにも合わない語があれば null。割り当ては後戻りで探し、最初に見つかったもの
     * （語の多い読みを先に試す）を返す。戻り値は成分ごとの {@code [始め, 終わり]}（書かれなかった成分は null）。
     */
    static int[][] assign(List<List<ComponentValue>> words, String[] slots, int[] maxWords) {
        int[][] out = new int[slots.length][];
        return assign(words, 0, slots, maxWords, out) ? out : null;
    }

    private static boolean assign(List<List<ComponentValue>> words, int at, String[] slots, int[] maxWords, int[][] out) {
        if (at == words.size()) return true;
        for (int s = 0; s < slots.length; s++) {
            if (out[s] != null) continue;
            for (int end = Math.min(words.size(), at + maxWords[s]); end > at; end--) {
                if (!fitsRun(slots[s], words, at, end)) continue;
                out[s] = new int[]{at, end};
                if (assign(words, end, slots, maxWords, out)) return true;
                out[s] = null;
            }
        }
        return false;
    }
}
