package io.github.bulixengine.core.css;

import io.github.bulixengine.core.css.model.ContainerBox;

import java.util.Map;
import java.util.function.Function;

/**
 * カスケードの結果から算出スタイルを確定する段（M5-8a で {@code StyleResolver} から分けた）。順序は CSS と同じで、{@code var()} の置換 →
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
     * @param rootLineHeight ルート要素の行の高さ（px）。分からなければ NaN（ルートの {@code normal} の高さ）
     */
    static ComputedStyle finish(StyleTable style, StyleTable rawStyle, StyleSheet sheet, Map<String, String> env,
                                Style parentStyle, float parentFontSize, float rootFontSize, float rootLineHeight,
                                int viewportW, int viewportH, ContainerBox container) {
        return finish(style, rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, rootLineHeight, viewportW, viewportH, container,
                null);
    }

    /** {@code glyphFonts} は {@code ch}・{@code ex} を測るビューの書体の解決（M8-6 ②。null なら {@link GlyphUnits} の既定）。 */
    static ComputedStyle finish(StyleTable style, StyleTable rawStyle, StyleSheet sheet, Map<String, String> env,
                                Style parentStyle, float parentFontSize, float rootFontSize, float rootLineHeight,
                                int viewportW, int viewportH, ContainerBox container,
                                io.github.bulixengine.core.text.model.FontResolver glyphFonts) {
        return finish(style, rawStyle, sheet, env, parentStyle, parentFontSize, rootFontSize, rootLineHeight, viewportW, viewportH, container,
                glyphFonts, null);
    }

    /** {@code ownLanguage} は要素自身が宣言した言語（{@link ElementLanguage#own}。未指定は null、空文字は不明の明示。M6f-3H）。 */
    static ComputedStyle finish(StyleTable style, StyleTable rawStyle, StyleSheet sheet, Map<String, String> env,
                                Style parentStyle, float parentFontSize, float rootFontSize, float rootLineHeight,
                                int viewportW, int viewportH, ContainerBox container,
                                io.github.bulixengine.core.text.model.FontResolver glyphFonts, String ownLanguage) {
        Style p = parentStyle != null ? parentStyle : Style.DEFAULT;
        int deps = 0; // 継承し直しの印（M5-10）は置き換え・算出の前の宣言から
        boolean variables = style.extras != null && !style.extrasFromParent; // 自分の --* の宣言か、var() のある値を持つ
        SpecifiedValue[] declared = style.values;
        for (int id = 0; id < declared.length; id++) {
            if (declared[id] == null) continue;
            deps |= InheritanceRecipe.depsOf(id, declared[id]);
            variables |= declared[id].hasVar;
        }
        LogicalDecls logical = style.logical;
        if (logical != null) {
            deps |= InheritanceRecipe.WRITING; // 写す先は親の writing-mode・direction で決まる
            for (int i = 0, n = logical.count(); i < n; i++) { // 値の印は物理の宣言と同じ規則（em・var()・inherit ほか。M8-15）
                SpecifiedValue v = logical.value(i);
                if (logical.key(i) >= 0 && v != null) deps |= InheritanceRecipe.depsOf(declared.length + logical.key(i), v);
                variables |= v != null && v.hasVar;
            }
        }
        // どちらも無い要素（大半）では、変数を解く部品も、登録した変数の基準も作らない
        boolean registered = variables && substituteVariables(style, rawStyle, sheet, env, p,
                registeredBasis(rawStyle, parentFontSize, rootFontSize, rootLineHeight, viewportW, viewportH, container));
        Shorthands.expandPending(style, sheet != null ? sheet.declarationMemo : null);
        LogicalProperties.resolve(style, parentStyle); // 向きが決まった後に、論理の宣言を宣言の順のまま物理へ写す（M7-3a）
        boolean viewport = registered || style.anyValueDependsOnViewport(); // 解く前に見る（font-size などの vw は px に解かれて値から消える）
        String resolvedLang = ownLanguage != null ? ownLanguage : p.inherited.language;
        ValueComputer.Context ctx = new ValueComputer.Context(p, parentFontSize, rootFontSize, viewportW, viewportH,
                container.width(), container.height(), rootLineHeight, container.vertical(), glyphFonts, resolvedLang);
        ValueComputer.compute(style, ctx);
        int named = NamedRules.attach(style, sheet, ctx);
        deps |= NamedRules.deps(named);
        viewport |= (named & NamedRules.VIEWPORT) != 0;
        return ComputedStyle.ofOwned(style, parentFontSize, rootFontSize, p, viewport, InheritanceRecipe.of(style, deps, viewport), ownLanguage);
    }

    /** 登録したカスタムプロパティの値の中の単位を px にする基準（要素の値を解く前なので、字の大きさは見積もり）。 */
    private static UnitBasis registeredBasis(StyleTable raw, float parentFontSize, float rootFontSize, float rootLineHeight,
                                             int viewportW, int viewportH, ContainerBox container) {
        float fontSize = estimateFontSize(raw, parentFontSize, rootFontSize, viewportW, viewportH);
        return new UnitBasis(viewportW, viewportH, fontSize, rootFontSize, LengthUnits.normalLineHeight(fontSize),
                Float.isNaN(rootLineHeight) ? LengthUnits.normalLineHeight(rootFontSize) : rootLineHeight,
                container.width(), container.height(), null, false, container.vertical());
    }

    /** 登録したカスタムプロパティの絶対化に使う、この要素のフォントサイズ（var() を含むなら親のまま）。 */
    private static float estimateFontSize(StyleTable raw, float parentFontSize, float rootFontSize,
                                          int viewportW, int viewportH) {
        SpecifiedValue fontSize = raw.value(CssPropertyIndex.FONT_SIZE);
        if (fontSize == null || fontSize.hasVar || fontSize.wide != null) return parentFontSize;
        return ValueComputer.resolveFontSize(fontSize,
                new ValueComputer.Context(Style.DEFAULT, parentFontSize, rootFontSize, viewportW, viewportH));
    }

    /**
     * カスタムプロパティの参照を解く。参照先は要素自身（親から継承した分を含む。{@code :root} の変数もカスケードと継承で届く）→
     * 埋め込み側の環境変数（{@code --name} を {@code name} で引く）の順。
     * 算出時に無効になった宣言は {@code unset} に、無効なカスタムプロパティは削除する。
     *
     * 登録したカスタムプロパティ（{@code @property}）は、解いた値が構文に合うかを確かめて算出値（絶対化した形）にする。
     * 合わなければ算出時に無効で、継承するなら親の算出値、しなければ初期値になる。
     *
     * @return 登録したカスタムプロパティの値がビューポート基準か（算出で px になり、値からは分からない。M8-24）
     */
    private static boolean substituteVariables(StyleTable style, StyleTable raw,
                                            StyleSheet sheet, Map<String, String> env,
                                            Style parent, UnitBasis basis) {
        Function<String, CustomPropertyRegistration> registrations =
                name -> sheet == null ? null : sheet.registeredProperties.get(name);
        boolean[] viewport = {false};
        VarResolver vars = new VarResolver(name -> {
            String v = raw.custom(name);
            if (v == null && env != null) v = env.get(name.substring(2));
            // 空のカスタムプロパティ（--x:;）は空の値で、未定義ではない（フォールバックは効かない。CSS Variables 1 §2）
            return v == null ? null : v.isBlank() ? "" : v;
        }, (name, resolved) -> {
            CustomPropertyRegistration registration = registrations.apply(name);
            if (registration == null) return resolved;
            viewport[0] |= ViewportUnits.inValue(resolved);
            String computed = registration.compute(resolved, basis);
            if (computed != null) return computed;
            // 算出時に無効: 継承するなら親の算出値、そうでなければ初期値
            String fallback = registration.inherits() && parent != null ? parent.cssProperty(name) : null;
            return fallback != null ? fallback : registration.initialValue();
        }, name -> {
            // env(): 埋め込み側の環境変数 → UA の既定（M7-2a）
            String v = env != null ? env.get(name) : null;
            return v != null ? v : VarResolver.uaEnvironment(name);
        });
        // 添字を持つ宣言: var() を含む値だけを解く（添字で配列を直接走査する。論理の宣言は物理の後ろの添字）
        int count = style.logical != null ? ComputedStyle.CssPropertyId.count() : style.values.length;
        for (int id = 0; id < count; id++) {
            SpecifiedValue value = style.value(id);
            if (value == null || !value.hasVar) continue;
            String resolved = vars.substitute(value.text);
            SpecifiedValue with = resolved == null ? SpecifiedValue.of(id, "unset")
                    : sheet != null ? sheet.declarationMemo.substituted(id, resolved) : DeclarationMemo.substitute(id, resolved);
            style.replace(id, with, style.orderOf(id)); // 書いた順は保つ
        }
        // 添字を持たない宣言: {@code --*}（と未登録の名前）。親から共有したまま書き換えていない表は、親が解き終えた値
        if (style.extras == null || style.extrasFromParent) return viewport[0];
        for (String key : style.extras.keySet().toArray(new String[0])) {
            String value = style.extras.get(key);
            if (key.startsWith("--")) {
                // 参照も登録も無い普通のカスタムプロパティ（継承で大量に届く）は、解いた値が宣言そのもの
                if (value != null && !Substitutions.resolvable(value) && registrations.apply(key) == null) continue;
                String resolved = vars.resolveCustomProperty(key);
                if (resolved == null) style.removeExtra(key);
                else style.putExtra(key, resolved);
            } else if (value != null && Substitutions.resolvable(value)) {
                String resolved = vars.substitute(value);
                style.putExtra(key, resolved != null ? resolved : "unset");
            }
        }
        return viewport[0];
    }
}
