package io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Declaration;

/**
 * {@code style} 属性の字句を解いた宣言の組（BX-285。計画書 §1.16 の 3）。値は字句だけで決まる不変の値で、節は属性の値と一緒に
 * 持つ（{@link io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode#inlineStyle()}）。組は解いた字句 {@link #source} を持ち、節の属性の値の
 * 文字列が同じ実体（{@code ==}）の間だけ使う（属性を書き換えると別の文字列になる）。以前は節の属性の版（書き換えのたびに進む数）で
 * 使い回すかを決めていた。宣言の値と展開は文書のシートの宣言の記憶（§2.3 の L1）から引くので、同じ値を書いた要素が共有する。
 *
 * @param source       解いた {@code style} 属性の字句（節の属性の値と {@code ==} で比べる）
 * @param normal       通常の宣言（無ければ null）
 * @param important    {@code !important} の宣言（無ければ null）
 * @param normalRevert 通常の宣言が {@code revert} / {@code revert-layer} を書く
 * @param impRevert    {@code !important} の宣言が {@code revert} / {@code revert-layer} を書く
 */
public record InlineDeclarations(String source, CompiledDeclarations normal, CompiledDeclarations important, boolean normalRevert,
                          boolean impRevert) {

    /**
     * 節 {@code node} の {@code style} 属性の字句 {@code text}（null なら属性が無い）を解いた組。節が持つ組が同じ字句の実体を解いたものなら
     * それを返し、違えば解いて節に置く。
     */
    public static InlineDeclarations of(io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode node, String text, DeclarationMemo memo) {
        Object held = node.inlineStyle();
        if (text == null) {
            if (held != null) node.setInlineStyle(null);
            return null;
        }
        if (held instanceof InlineDeclarations d && d.source == text) return d;
        InlineDeclarations parsed = memo != null ? memo.inline(text) : parse(text, null);
        node.setInlineStyle(parsed);
        return parsed;
    }

    /** 同じ字句の別の実体 {@code text} の組。 */
    InlineDeclarations of(String text) {
        return new InlineDeclarations(text, normal, important, normalRevert, impRevert);
    }

    /**
     * {@code text} を解く（{@code memo} は値と展開の記憶。無ければ null）。宣言は解くときに 1 回だけ確かめて前処理する
     * （{@link CompiledDeclarations.Builder}。BX-327）。
     */
    static InlineDeclarations parse(String text, DeclarationMemo memo) {
        CompiledDeclarations.Builder normal = new CompiledDeclarations.Builder(memo, null);
        CompiledDeclarations.Builder important = new CompiledDeclarations.Builder(memo, null);
        for (Declaration decl : CssSyntax.parseDeclarationList(text)) {
            (decl.important() ? important : normal).declare(decl);
        }
        CompiledDeclarations n = normal.isEmpty() ? null : normal.build();
        CompiledDeclarations i = important.isEmpty() ? null : important.build();
        return new InlineDeclarations(text, n, i, n != null && n.mentionsRevert, i != null && i.mentionsRevert);
    }
}
