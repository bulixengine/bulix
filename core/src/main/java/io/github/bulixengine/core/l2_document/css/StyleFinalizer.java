package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.element_state.ContainerBox;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.at_rule_types.RuleMarks;
import io.github.bulixengine.core.l2_document.css.stylesheet.NamedRules;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.InheritanceRecipe;
import io.github.bulixengine.core.l2_document.css.computed_style.LogicalDecls;
import io.github.bulixengine.core.l2_document.css.computed_style.LogicalProperties;
import io.github.bulixengine.core.l2_document.css.computed_style.Shorthands;
import io.github.bulixengine.core.l2_document.css.computed_style.SpecifiedValue;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleTable;
import io.github.bulixengine.core.l2_document.css.computed_style.ValueComputer;
import io.github.bulixengine.core.l2_document.css.css_syntax.Substitutions;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import java.util.Map;

/**
 * カスケードの結果から算出スタイルを確定する段（BX-240A で {@code StyleResolver} から分けた）。順序は CSS と同じで、{@code var()} の置換 →
 * ショートハンドの展開 → 算出値（CSS 全域キーワード・{@code font-size}・{@code em} / {@code rem}・{@code currentcolor}）→ 型付きの群。
 *
 * <p>表は要素が宣言した値（と親から共有した {@code --*}）だけを持つ。宣言の無い継承する値は、群を組むときに親の型付きの群から写す
 * （{@link Style#fromSource}）ので、ここでは親の値を文字列で読み直さない。</p>
 */
final class StyleFinalizer {
    private StyleFinalizer() {}

    /**
     * @param style          書き換えてよい作業表（呼び出し側が所有権を手放した表か、その複製）
     * @param rawStyle       カスケードの結果（{@code var()} の参照先。{@code style} と同じでもよい）
     * @param parentStyle    親の算出スタイル（継承値と {@code inherit} の参照先）
     * @param parentFontSize 親のフォントサイズ（px）。{@code font-size} 自身の em / % の基準
     * @param rootFontSize   ルート要素のフォントサイズ（px）。{@code rem} の基準
     * @param rootLineHeight ルート要素の行の高さ（px）。{@code rlh} の基準
     */
    static ComputedStyle finish(StyleTable style, StyleTable rawStyle, StyleSheet sheet, Map<String, String> env,
                                Style parentStyle, float parentFontSize, float rootFontSize, float rootLineHeight,
                                int viewportW, int viewportH, ContainerBox container) {
        return finish(style, rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, rootLineHeight, viewportW, viewportH, container,
                null);
    }

    /** {@code glyphFonts} は {@code ch}・{@code ex} を測るビューの書体の解決（BX-308 ②。null なら {@code GlyphUnits} の既定）。 */
    static ComputedStyle finish(StyleTable style, StyleTable rawStyle, StyleSheet sheet, Map<String, String> env,
                                Style parentStyle, float parentFontSize, float rootFontSize, float rootLineHeight,
                                int viewportW, int viewportH, ContainerBox container,
                                io.github.bulixengine.core.l1_base.text.text_types.FontResolver glyphFonts) {
        return finish(style, rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, rootLineHeight, viewportW, viewportH, container,
                glyphFonts, null, false);
    }

    /**
     * {@code ownLanguage} は要素自身が宣言した言語（{@code ElementLanguage#own}。未指定は null、空文字は不明の明示。BX-361H）、{@code root} はルート要素か
     * （{@link ValueComputer.Context#root}）。
     */
    static ComputedStyle finish(StyleTable style, StyleTable rawStyle, StyleSheet sheet, Map<String, String> env,
                                Style parentStyle, float parentFontSize, float rootFontSize, float rootLineHeight,
                                int viewportW, int viewportH, ContainerBox container,
                                io.github.bulixengine.core.l1_base.text.text_types.FontResolver glyphFonts, String ownLanguage, boolean root) {
        Style p = parentStyle != null ? parentStyle : Style.DEFAULT;
        int deps = 0; // 継承し直しの印（BX-243）は置き換え・算出の前の宣言から
        boolean variables = style.extras() != null && !style.extrasFromParent(); // 自分の --* の宣言か、var() のある値を持つ
        SpecifiedValue[] declared = style.values();
        for (int id = 0; id < declared.length; id++) {
            if (declared[id] == null) continue;
            deps |= InheritanceRecipe.depsOf(id, declared[id]);
            variables |= declared[id].hasVar;
        }
        LogicalDecls logical = style.logical();
        if (logical != null) {
            deps |= InheritanceRecipe.WRITING; // 写す先は親の writing-mode・direction で決まる
            for (int i = 0, n = logical.count(); i < n; i++) { // 値の印は物理の宣言と同じ規則（em・var()・inherit ほか。BX-344）
                SpecifiedValue v = logical.value(i);
                if (logical.key(i) >= 0 && v != null) deps |= InheritanceRecipe.depsOf(declared.length + logical.key(i), v);
                variables |= v != null && v.hasVar;
            }
        }
        // どちらも無い要素（大半）では、変数を解く部品を作らない
        String resolvedLang = ownLanguage != null ? ownLanguage : p.inherited.language;
        ValueComputer.Context ctx = new ValueComputer.Context(p, parentFontSize, rootFontSize, viewportW, viewportH,
                container.width(), container.height(), rootLineHeight, container.vertical(), glyphFonts, resolvedLang, root);
        ElementVariables vars = variables ? new ElementVariables(rawStyle, sheet, env, ctx) : null;
        if (vars != null) substituteVariables(style, vars);
        Shorthands.expandPending(style, sheet != null ? sheet.declarationMemo : null);
        LogicalProperties.resolve(style, parentStyle); // 向きが決まった後に、論理の宣言を宣言の順のまま物理へ写す（BX-318A）
        boolean viewport = vars != null && vars.viewport() || style.anyValueDependsOnViewport(); // 解く前に見る（font-size などの vw は px に解かれて値から消える）
        ValueComputer.compute(style, ctx);
        int named = NamedRules.attach(style, sheet, env, ctx);
        deps |= NamedRules.deps(named);
        viewport |= (named & RuleMarks.VIEWPORT) != 0;
        if (root) { // 子と疑似要素が継ぐ rem・rlh の基準（この要素の算出値）
            UnitBasis own = ValueComputer.basisOf(style, ctx);
            rootFontSize = own.rootFontSize();
            rootLineHeight = own.rootLineHeight();
        }
        return ComputedStyle.ofOwned(style, parentFontSize, rootFontSize, rootLineHeight, p, viewport, InheritanceRecipe.of(style, deps, viewport), ownLanguage);
    }

    /** 表 {@code style} の {@code var()} を {@code vars} で解く。算出時に無効になった宣言は {@code unset} に、無効なカスタムプロパティは削除する。 */
    private static void substituteVariables(StyleTable style, ElementVariables vars) {
        // 添字を持つ宣言: var() を含む値だけを解く（添字で配列を直接走査する。論理の宣言は物理の後ろの添字）
        int count = style.logical() != null ? PropertyIds.count() : style.values().length;
        for (int id = 0; id < count; id++) {
            SpecifiedValue value = style.value(id);
            if (value == null || !value.hasVar) continue;
            style.replace(id, vars.substitute(id, value), style.orderOf(id)); // 書いた順は保つ
        }
        // 添字を持たない宣言: {@code --*}（と未登録の名前）。親から共有したまま書き換えていない表は、親が解き終えた値
        if (style.extras() == null || style.extrasFromParent()) return;
        for (String key : style.extras().keySet().toArray(new String[0])) {
            String value = style.extras().get(key);
            if (key.startsWith("--")) {
                // 参照も登録も無い普通のカスタムプロパティ（継承で大量に届く）は、解いた値が宣言そのもの
                if (value != null && !Substitutions.resolvable(value) && !vars.registered(key)) continue;
                String resolved = vars.custom(key);
                if (resolved == null) style.removeExtra(key);
                else style.putExtra(key, resolved);
            } else if (value != null && Substitutions.resolvable(value)) {
                String resolved = vars.substitute(value);
                style.putExtra(key, resolved != null ? resolved : "unset");
            }
        }
    }
}
