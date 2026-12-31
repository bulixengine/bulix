package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssWideKeyword;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.Substitutions;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;

/**
 * 宣言 {@code 名前: 値} を受け取るかの判定（解析・{@code @supports}・CSSOM・{@code var()} の置き換えの後）。登録表と値の字句だけで決まる純粋関数。
 */
public final class DeclarationCheck {
    private DeclarationCheck() {}
    /**
     * 宣言 {@code name: value} を受け取るか（{@code @supports}・CSSOM・確かめていない表の前処理の判定）。CSS 全域キーワードと置き換える
     * 関数（{@code var()}・{@code env()}・{@code attr()}）を含む値は置き換えるまで分からないので受け取る。宣言の表の文法
     * （{@link ValueGrammar}。BX-317A）に合わない値・解けないショートハンド・色の型のプロパティの色でない値・キーワードだけを取る
     * プロパティの知らない語を捨てる。
     */
    public static boolean accepts(String name, String value) {
        if (value == null) return false;
        if (CssWideKeyword.of(value) != null || Substitutions.pending(value)) return true;
        int id = PropertyIds.of(name);
        if (id < 0) return true;
        PropertyRegistry.Property p = PropertyRegistry.get(name);
        // 文法を持たないロングハンドは字句を読まずに決まる
        if (!ShorthandExpansion.expands(id) && p.grammar() == null) return acceptsWithoutGrammar(p, name, value);
        return accepts(name, ParsedValue.parse(value)); // 字句しか無い入口（@supports・CSSOM・var() を置き換えた値）
    }

    /** {@link #accepts(String, String)} の、読んだ値の版（解析した宣言・展開した値。字句を読み直さない）。 */
    public static boolean accepts(String name, ParsedValue value) {
        String text = value.text();
        if (CssWideKeyword.of(text) != null || Substitutions.pending(text)) return true;
        int id = PropertyIds.of(name);
        if (id < 0) return true;
        if (ShorthandExpansion.expands(id)) return ShorthandExpansion.accepts(id, value);
        PropertyRegistry.Property p = PropertyRegistry.get(name);
        if (p.grammar() == null) return acceptsWithoutGrammar(p, name, text);
        if (!p.grammar().matches(value.values())) return false;
        if (p.validator() != null) return p.validator().test(text); // 宣言の表が受理の関数を持つプロパティ（will-change など）
        return p.keywords() == null || acceptsKeyword(p, text);
    }

    /** 文法を持たないロングハンドの受理: 受理の関数・色の型の値・キーワードの型の語（文法を持つ色のプロパティは文法が色を確かめる）。 */
    private static boolean acceptsWithoutGrammar(PropertyRegistry.Property p, String name, String text) {
        if (p.validator() != null) return p.validator().test(text); // 宣言の表が受理の関数を持つプロパティ（will-change など）
        if (!isValidColorValue(p, name, text)) return false;
        return p.keywords() == null || acceptsKeyword(p, text);
    }

    /** ショートハンドを展開したロングハンド {@code id}（未登録は -1）の値が受け取れるか。 */
    public static boolean acceptsLonghand(int id, ParsedValue value) {
        return id < 0 || accepts(PropertyIds.name(id), value);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static boolean acceptsKeyword(PropertyRegistry.Property p, String value) {
        return CssKeywords.parse((Class) p.keywords(), value) != null;
    }

    /** 色の型のプロパティなら、値が色として解けるか。色の型でなければ常に真。 */
    private static boolean isValidColorValue(PropertyRegistry.Property p, String key, String value) {
        if (p == null || p.type() != PropertyRegistry.ValueType.COLOR || CssWideKeyword.of(value) != null) return true;
        return ColorParser.isColor(value);
    }
}
