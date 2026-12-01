package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.LengthResolver.Metrics;
import com.nishiyu.enderframelib.core.css.ValueComputer.CssWideKeyword;
import com.nishiyu.enderframelib.core.css.model.ContainerBox;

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
    static ComputedStyle finish(StyleTable style, Map<String, String> rawStyle, StyleSheet sheet, Map<String, String> env,
                                Style parentStyle, float parentFontSize, float rootFontSize, float rootLineHeight,
                                int viewportW, int viewportH, ContainerBox container) {
        float ownFontSize = estimateFontSize(rawStyle, parentFontSize, rootFontSize, viewportW, viewportH);
        float rootLineHeightPx = Float.isNaN(rootLineHeight)
                ? rootFontSize * LengthResolver.NORMAL_LINE_HEIGHT_EM : rootLineHeight;
        Metrics typedMetrics = new Metrics(0, viewportW, viewportH, ownFontSize, rootFontSize,
                ownFontSize * LengthResolver.NORMAL_LINE_HEIGHT_EM, rootLineHeightPx,
                container.width(), container.height());
        Style p = parentStyle != null ? parentStyle : Style.DEFAULT;
        substituteVariables(style, rawStyle, sheet, env, p, typedMetrics);
        PropertyRegistry.expandShorthands(style);
        boolean viewport = style.anyValueDependsOnViewport(); // 解く前に見る（font-size などの vw は px に解かれて値から消える）
        ValueComputer.compute(style, new ValueComputer.Context(p, parentFontSize, rootFontSize, viewportW, viewportH,
                container.width(), container.height(), rootLineHeight));
        return ComputedStyle.ofOwned(style, parentFontSize, rootFontSize, p, viewport);
    }

    /** 登録したカスタムプロパティの絶対化に使う、この要素のフォントサイズ（var() を含むなら親のまま）。 */
    private static float estimateFontSize(Map<String, String> raw, float parentFontSize, float rootFontSize,
                                          int viewportW, int viewportH) {
        String fontSize = raw instanceof StyleTable table ? table.textById(CssPropertyIndex.FONT_SIZE) : raw.get(CssProperty.FONT_SIZE);
        if (fontSize == null || fontSize.contains("var(") || CssWideKeyword.of(fontSize) != null) return parentFontSize;
        return ValueComputer.resolveFontSize(fontSize,
                new ValueComputer.Context(Style.DEFAULT, parentFontSize, rootFontSize, viewportW, viewportH));
    }

    /**
     * カスタムプロパティの参照を解く。参照先は要素自身（親から共有した分を含む）→ {@code :root} の変数表 →
     * 埋め込み側の環境変数（{@code --name} を {@code name} で引く）の順。
     * 算出時に無効になった宣言は {@code unset} に、無効なカスタムプロパティは削除する。
     *
     * 登録したカスタムプロパティ（{@code @property}）は、解いた値が構文に合うかを確かめて算出値（絶対化した形）にする。
     * 合わなければ算出時に無効で、継承するなら親の算出値、しなければ初期値になる。
     */
    private static void substituteVariables(StyleTable style, Map<String, String> raw,
                                            StyleSheet sheet, Map<String, String> env,
                                            Style parent, Metrics metrics) {
        Function<String, CustomPropertyRegistration> registrations =
                name -> sheet == null ? null : sheet.registeredProperties.get(name);
        VarResolver vars = new VarResolver(name -> {
            String v = raw.get(name);
            if (v == null && sheet != null) v = sheet.variables.get(name);
            if (v == null && env != null) v = env.get(name.substring(2));
            // 空のカスタムプロパティは未定義と同じに扱う（フォールバックが効く。従来の挙動）
            return v == null || v.isBlank() ? null : v;
        }, (name, resolved) -> {
            CustomPropertyRegistration registration = registrations.apply(name);
            if (registration == null) return resolved;
            String computed = registration.compute(resolved, metrics);
            if (computed != null) return computed;
            // 算出時に無効: 継承するなら親の算出値、そうでなければ初期値
            String fallback = registration.inherits() && parent != null ? parent.cssProperty(name) : null;
            return fallback != null ? fallback : registration.initialValue();
        });
        // 添字を持つ宣言: var() を含む値だけを解く（添字で配列を直接走査する）
        String[] values = style.values;
        for (int id = 0; id < values.length; id++) {
            String value = values[id];
            if (value == null || !value.contains("var(")) continue;
            String key = ComputedStyle.CssPropertyId.name(id);
            String resolved = vars.substitute(value);
            if (resolved != null && !CascadeState.isValidColorValue(PropertyRegistry.get(key), key, resolved)) resolved = null;
            style.putById(id, resolved != null ? resolved : "unset");
        }
        // 添字を持たない宣言: {@code --*}（と未登録の名前）。親から共有したまま書き換えていない表は、親が解き終えた値
        if (style.extras == null || style.extrasFromParent) return;
        for (String key : style.extras.keySet().toArray(new String[0])) {
            String value = style.extras.get(key);
            if (key.startsWith("--")) {
                // 参照も登録も無い普通のカスタムプロパティ（継承で大量に届く）は、解いた値が宣言そのもの
                if (value != null && !value.isBlank() && !value.contains("var(") && registrations.apply(key) == null) continue;
                String resolved = vars.resolveCustomProperty(key);
                if (resolved == null) style.remove(key);
                else style.put(key, resolved);
            } else if (value != null && value.contains("var(")) {
                String resolved = vars.substitute(value);
                if (resolved != null && !CascadeState.isValidColorValue(PropertyRegistry.get(key), key, resolved)) resolved = null;
                style.put(key, resolved != null ? resolved : "unset");
            }
        }
    }
}
