package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.CssSyntax.ComponentValue;

import java.util.List;

/**
 * 宣言の値の字句 {@code text} と、それを 1 回だけ読んだコンポーネント値の列 {@code values}（前後の空白は除く）。
 *
 * <p>M8-4 ①: 解析（{@link CssSyntax.Declaration}）→ 前処理（{@link CompiledDeclarations}）→ 展開（{@link Shorthands}・
 * {@link ShorthandExpanders}）→ 確かめ（{@link ValueGrammar}）を、字句を読み直さずに通す。以前は宣言の値を字句へ書き戻し、受け取るかの
 * 照合・展開・展開したロングハンドの照合のたびに読み直していた（文書を開く経路で、スタイルシートの字数の約 2〜5 倍を読んでいた）。
 * 解析した宣言は読んだ列をそのまま渡し、字句しか無い入口（{@code @supports}・CSSOM・ホストが直に書いた表・{@code var()} を置き換えた
 * 後の値・展開器の定数）だけが {@link #parse} で 1 回読む。展開した値は語の列の部分（{@link ShorthandWords#value}）で、読み直さない。</p>
 *
 * <p>値は持ち運ぶだけで保持しない（型付きの値 {@link SpecifiedValue} は、算出で字句を書き換える値の列だけを持つ）。列は読み取り専用として扱う。</p>
 */
record ParsedValue(String text, List<ComponentValue> values) {

    /** 字句 {@code text} を読む（字句しか無い入口だけが呼ぶ）。 */
    static ParsedValue parse(String text) {
        String t = text == null ? "" : text;
        return new ParsedValue(t, CssSyntax.trim(CssSyntax.parseComponentValues(t)));
    }

    /**
     * 定数の字句 {@code text}（展開器が書く {@code auto}・登録表の初期値など。静的初期化で 1 回だけ読む）。要素や宣言ごとに呼ばない
     * （字句を読み直す入口は {@link #parse} だけにし、境界の番人 {@code retokenize} が数える）。
     */
    static ParsedValue constant(String text) {
        return parse(text);
    }

    /**
     * 読んだコンポーネント値の列 {@code values}（前後の空白は除く。注釈が残した字句の間の隙間は空白の字句にする〔
     * {@link CssSyntax#commentGapsAsWhitespace}〕）。字句は列を書き戻したもの。
     */
    static ParsedValue of(List<ComponentValue> values) {
        List<ComponentValue> t = CssSyntax.commentGapsAsWhitespace(CssSyntax.trim(values));
        return new ParsedValue(CssSyntax.serialize(t), t);
    }

    /** 値が空（空白だけ）か。 */
    boolean isEmpty() {
        return values.isEmpty();
    }

    @Override
    public String toString() {
        return text;
    }
}
