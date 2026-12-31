package io.github.bulixengine.core.l2_document.css.css_syntax;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Block;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Function;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;

import java.util.List;

/**
 * 宣言の値の字句 {@code text} と、それを 1 回だけ読んだコンポーネント値の列 {@code values}（前後の空白は除く）。
 *
 * <p>BX-325 ①: 解析（{@link CssSyntax.Declaration}）→ 前処理（{@code CompiledDeclarations}）→ 展開（{@code Shorthands}・
 * {@code ShorthandExpanders}）→ 確かめ（{@code ValueGrammar}）を、字句を読み直さずに通す。以前は宣言の値を字句へ書き戻し、受け取るかの
 * 照合・展開・展開したロングハンドの照合のたびに読み直していた（文書を開く経路で、スタイルシートの字数の約 2〜5 倍を読んでいた）。
 * 解析した宣言は読んだ列をそのまま渡し、字句しか無い入口（{@code @supports}・CSSOM・ホストが直に書いた表・{@code var()} を置き換えた
 * 後の値・展開器の定数）だけが {@link #parse} で 1 回読む。展開した値は語の列の部分（{@link ShorthandWords#value}）で、読み直さない。</p>
 *
 * <p>値は持ち運ぶだけで保持しない（型付きの値 {@code SpecifiedValue} は、算出で字句を書き換える値の列だけを持つ）。列は読み取り専用として扱う。</p>
 */
public record ParsedValue(String text, List<ComponentValue> values) {

    /**
     * どの値にも書けない字句（行の途中で切れた文字列・壊れた {@code url()}・対の無い閉じ括弧）があるか（{@code <any-value>}・
     * {@code <declaration-value>}。CSS Syntax 3 §8.2）。{@code declaration} なら、括弧の外と {@code var()} の代わりの値の {@code !} も数える。
     */
    public static boolean hasBadTokens(List<ComponentValue> values, boolean declaration) {
        for (int i = 0, n = values.size(); i < n; i++) {
            ComponentValue v = values.get(i);
            if (v instanceof Function f) {
                if (hasBadTokens(f.args(), declaration && f.is("var"))) return true;
            } else if (v instanceof Block b) {
                if (hasBadTokens(b.body(), false)) return true;
            } else {
                Token t = CssSyntax.tokenOf(v);
                Type type = t.type();
                if (type == Type.BAD_STRING || type == Type.BAD_URL || type == Type.RIGHT_PAREN || type == Type.RIGHT_BRACKET
                        || type == Type.RIGHT_BRACE || declaration && t.isDelim('!')) return true;
            }
        }
        return false;
    }

    /** 字句 {@code text} を読む（字句しか無い入口だけが呼ぶ）。 */
    public static ParsedValue parse(String text) {
        String t = text == null ? "" : text;
        return new ParsedValue(t, CssSyntax.trim(CssSyntax.parseComponentValues(t)));
    }

    /**
     * 定数の字句 {@code text}（展開器が書く {@code auto}・登録表の初期値など。静的初期化で 1 回だけ読む）。要素や宣言ごとに呼ばない
     * （字句を読み直す入口は {@link #parse} だけにし、境界の番人 {@code retokenize} が数える）。
     */
    public static ParsedValue constant(String text) {
        return parse(text);
    }

    /**
     * 読んだコンポーネント値の列 {@code values}（前後の空白は除く。注釈が残した字句の間の隙間は空白の字句にする〔
     * {@link CssSyntax#commentGapsAsWhitespace}〕）。字句は列を書き戻したもの。
     */
    public static ParsedValue of(List<ComponentValue> values) {
        List<ComponentValue> t = CssSyntax.commentGapsAsWhitespace(CssSyntax.trim(values));
        return new ParsedValue(CssSyntax.serialize(t), t);
    }

    /** 中の名前を基準 {@code base}（{@link CssNames#base}。null なら頁）から数えた値。名前が無ければこの値。 */
    public ParsedValue from(@org.jetbrains.annotations.Nullable String base) {
        List<ComponentValue> v = CssNames.rebase(base, values);
        return v == values ? this : new ParsedValue(CssSyntax.serialize(v), v);
    }

    /** 値が空（空白だけ）か。 */
    public boolean isEmpty() {
        return values.isEmpty();
    }

    @Override
    public String toString() {
        return text;
    }
}
