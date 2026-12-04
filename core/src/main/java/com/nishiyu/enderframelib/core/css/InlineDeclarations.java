package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.CssSyntax.Declaration;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * {@code style} 属性の字句を解いた宣言の組（M3f-2。計画書 §1.16 の 3）。値は字句だけで決まる不変の値で、節は属性の値と一緒に
 * 持つ（{@link com.nishiyu.enderframelib.core.dom.node.HtmlNode#inlineStyle()}）。組は解いた字句 {@link #source} を持ち、節の属性の値の
 * 文字列が同じ実体（{@code ==}）の間だけ使う（属性を書き換えると別の文字列になる）。以前は節の属性の版（書き換えのたびに進む数）で
 * 使い回すかを決めていた。宣言の値と展開は文書のシートの宣言の記憶（§2.3 の L1）から引くので、同じ値を書いた要素が共有する。
 *
 * @param source       解いた {@code style} 属性の字句（節の属性の値と {@code ==} で比べる）
 * @param normal       通常の宣言（無ければ null）
 * @param important    {@code !important} の宣言（無ければ null）
 * @param normalRevert 通常の宣言が {@code revert} / {@code revert-layer} を書く
 * @param impRevert    {@code !important} の宣言が {@code revert} / {@code revert-layer} を書く
 */
record InlineDeclarations(String source, CompiledDeclarations normal, CompiledDeclarations important, boolean normalRevert,
                          boolean impRevert) {

    /**
     * 節 {@code node} の {@code style} 属性の字句 {@code text}（null なら属性が無い）を解いた組。節が持つ組が同じ字句の実体を解いたものなら
     * それを返し、違えば解いて節に置く。
     */
    static InlineDeclarations of(com.nishiyu.enderframelib.core.dom.node.HtmlNode node, String text, DeclarationMemo memo) {
        Object held = node.inlineStyle();
        if (text == null) {
            if (held != null) node.setInlineStyle(null);
            return null;
        }
        if (held instanceof InlineDeclarations d && d.source == text) return d;
        InlineDeclarations parsed = parse(text, memo);
        node.setInlineStyle(parsed);
        return parsed;
    }

    /** {@code text} を解く（{@code memo} は値と展開の記憶。無ければ null）。 */
    static InlineDeclarations parse(String text, DeclarationMemo memo) {
        Map<String, String> normal = new LinkedHashMap<>();
        Map<String, String> important = new LinkedHashMap<>();
        split(text, normal, important);
        CompiledDeclarations n = normal.isEmpty() ? null : CompiledDeclarations.of(normal, memo);
        CompiledDeclarations i = important.isEmpty() ? null : CompiledDeclarations.of(important, memo);
        return new InlineDeclarations(text, n, i, n != null && n.mentionsRevert, i != null && i.mentionsRevert);
    }

    /** {@code text} の通常の宣言を宣言順の表にする（数値バインディングの直接書き込み値を重ねる元）。 */
    static Map<String, String> normalDeclarations(String text) {
        Map<String, String> normal = new LinkedHashMap<>();
        if (text != null) split(text, normal, new LinkedHashMap<>());
        return normal;
    }

    private static void split(String text, Map<String, String> normal, Map<String, String> important) {
        for (Declaration decl : CssSyntax.parseDeclarationList(text)) {
            CompiledDeclarations.declare(decl.important() ? important : normal, decl.name(), decl.valueText());
        }
    }
}
