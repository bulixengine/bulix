package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssWideKeyword;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssWords;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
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
        return DeclarationCheck.accepts(longhand, ParsedValue.of(values));
    }

    /** 語 1 つが {@code longhand} の値か。 */
    static boolean fitsWord(String longhand, List<List<ComponentValue>> words, int i) {
        return fits(longhand, words.get(i));
    }

    /** 語 {@code from}〜{@code to} がまとめて {@code longhand} の値か。 */
    static boolean fitsRun(String longhand, List<List<ComponentValue>> words, int from, int to) {
        return fits(longhand, CssWords.join(words, from, to));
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
