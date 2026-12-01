package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.StyleSheet.CascadeOrigin;
import com.nishiyu.enderframelib.core.css.StyleSheet.StyleRule;
import com.nishiyu.enderframelib.core.css.ValueComputer.CssWideKeyword;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

import java.util.List;

/**
 * カスケードを重ねていく途中の状態（M5-8a で {@code StyleResolver} から分けた）。規則の宣言を、オリジンとレイヤーが変わるたびに
 * 巻き戻し先のスナップショットを取りながら、宣言順に適用する。
 *
 * <p>表に書くのは要素が宣言した値だけで、継承する値は持たない（継承は算出スタイルを組むときに親の型付きの群から写す。
 * {@link Style#fromSource}）。{@code --*} だけは {@code var()} の参照先なので、親の表を共有して始める。</p>
 */
final class CascadeState {
    private final StyleTable result;
    private final StyleTable uaValues;
    private final StyleTable userValues;
    private final Style parent;

    /** 現在のレイヤー（と重要度・オリジン）の始まりの時点の結果。{@code revert-layer} の巻き戻し先。 */
    private StyleTable layerBase;
    private CascadeOrigin currentOrigin;
    private int currentLayer;
    private boolean currentImportant;
    private boolean started;

    /**
     * @param uaValues   UA オリジンの宣言だけで重ねた結果（{@code revert} の巻き戻し先）。巻き戻しを追わないなら null
     * @param userValues UA とユーザーのオリジンの宣言で重ねた結果。巻き戻しを追わないなら null
     */
    CascadeState(StyleTable result, StyleTable uaValues, StyleTable userValues, Style parent) {
        this.result = result;
        this.uaValues = uaValues;
        this.userValues = userValues;
        this.parent = parent;
        this.layerBase = uaValues != null ? result.copy() : null;
    }

    void apply(StyleRule rule) {
        StyleSheet.Specificity s = rule.specificity;
        if (!started || s.origin() != currentOrigin || s.layer() != currentLayer || s.important() != currentImportant) {
            if (uaValues != null) layerBase = result.copy();
            currentOrigin = s.origin();
            currentLayer = s.layer();
            currentImportant = s.important();
            started = true;
        }
        switch (s.origin()) {
            case USER_AGENT -> {
                applyDeclarations(result, rule.compiled(), null, layerBase, parent);
                if (uaValues != null) {
                    applyDeclarations(uaValues, rule.compiled(), null, uaValues, parent);
                    applyDeclarations(userValues, rule.compiled(), null, userValues, parent);
                }
            }
            case USER -> {
                applyDeclarations(result, rule.compiled(), uaValues, layerBase, parent);
                if (uaValues != null) applyDeclarations(userValues, rule.compiled(), uaValues, userValues, parent);
            }
            default -> applyDeclarations(result, rule.compiled(), userValues, layerBase, parent);
        }
    }

    /** style 属性の宣言。作者のスタイルの層に入っていない宣言と同じ位置で重なる。 */
    void applyInline(CompiledDeclarations declarations) {
        if (declarations == null) return;
        if (currentOrigin != CascadeOrigin.AUTHOR || currentLayer != StyleSheet.LayerTree.UNLAYERED) {
            if (uaValues != null) layerBase = result.copy();
            currentOrigin = CascadeOrigin.AUTHOR;
            currentLayer = StyleSheet.LayerTree.UNLAYERED;
        }
        applyDeclarations(result, declarations, userValues, layerBase, parent);
    }

    /**
     * カスケードの始まりの表: 親の {@code --*}（{@code var()} の参照先。書き換えるまで親の表を共有する）と、登録済みのカスタム
     * プロパティ（{@code @property}）の初期値。継承するロングハンドは入れない（{@link Style#fromSource} が親の型付きの群から写す）。
     */
    static StyleTable start(Style parent, StyleSheet sheet) {
        StyleTable result = new StyleTable();
        CustomProperties custom = parent != null ? parent.custom : null;
        if (custom != null) {
            CustomProperties inherited = custom.hasOnlyCustom() ? custom : custom.onlyCustom();
            if (inherited != null) result.shareExtrasFrom(inherited.asMap(), (byte) (inherited.usesViewport() ? 1 : 0));
        }
        applyRegisteredInitialValues(result, sheet);
        return result;
    }

    /**
     * 登録済みのカスタムプロパティ（{@code @property}）の初期値と継承の有無を反映する。
     * 継承しないプロパティは親から受け取らず、初期値があれば初期値から始める。継承するプロパティは
     * 親が値を持っていなければ初期値から始める。
     */
    private static void applyRegisteredInitialValues(StyleTable result, StyleSheet sheet) {
        if (sheet == null || sheet.registeredProperties.isEmpty()) return;
        for (CustomPropertyRegistration registration : sheet.registeredProperties.values()) {
            String name = registration.name();
            if (!registration.inherits()) result.removeExtra(name);
            if (result.custom(name) == null && registration.initialValue() != null) {
                result.putExtra(name, registration.initialValue());
            }
        }
    }

    /**
     * 宣言を宣言順に適用する。
     *
     * ショートハンドを適用するときは、先行するルールのロングハンド（入れ子のショートハンドを含む）を
     * 消してから置く。こうしないと算出時の展開が {@code putIfAbsent} なので、後に書いた
     * ショートハンドが前に書いたロングハンドに負ける。
     *
     * @param revertSource {@code revert} の巻き戻し先（1 つ下のオリジンの結果）。UA オリジンの宣言を適用するときは
     *                     null（UA 自身の {@code revert} は {@code unset} になる）
     * @param layerBase    {@code revert-layer} の巻き戻し先（今のレイヤーの始まりの時点の結果）
     */
    private static void applyDeclarations(StyleTable target, CompiledDeclarations decls,
                                          StyleTable revertSource, StyleTable layerBase, Style parent) {
        for (int i = 0; i < decls.n; i++) {
            String key = decls.names[i];
            CssWideKeyword keyword = decls.wide[i];

            if (decls.isAll[i]) {
                if (keyword != null) applyAll(target, keyword, revertSource, layerBase, parent);
                continue;
            }
            if (keyword == CssWideKeyword.REVERT && revertSource != null) {
                revert(target, i, decls, revertSource);
                continue;
            }
            if (keyword == CssWideKeyword.REVERT_LAYER) {
                revert(target, i, decls, layerBase);
                continue;
            }
            // 不正な値は宣言ごと無効（先行するロングハンドを消さない）。判定は解析時に済んでいる
            if (decls.invalid[i]) continue;

            int[] subIds = decls.subIds[i];
            if (subIds.length != 0) {
                String[] subNames = decls.subNames[i];
                for (int j = 0; j < subIds.length; j++) {
                    if (subIds[j] >= 0) target.remove(subIds[j]);
                    else target.removeExtra(subNames[j]);
                }
            }
            int id = decls.ids[i];
            Shorthands.Expansion expansion = decls.expanded[i];
            if (expansion != null) {
                if (id >= 0) target.remove(id);
                target.writeAll(expansion);
                continue;
            }
            SpecifiedValue value = keyword == CssWideKeyword.REVERT ? UNSET : decls.values[i];
            if (keyword != CssWideKeyword.REVERT && LogicalProperties.apply(target, key, value.text, parent)) {
                target.inheritDeps |= InheritanceRecipe.OTHER; // 写す先は writing-mode・direction（継承する値）で決まる
                continue;
            }
            if (id >= 0) target.put(id, value);
            else target.putExtra(key, value.text);
        }
    }

    /** UA 自身の {@code revert}（巻き戻すオリジンが無い）は {@code unset}。 */
    private static final SpecifiedValue UNSET = SpecifiedValue.of(ComputedStyle.CssPropertyId.NONE, "unset");

    /** 色の型のプロパティなら、値が色として解けるか。色の型でなければ常に真。 */
    static boolean isValidColorValue(PropertyRegistry.Property p, String key, String value) {
        if (p == null || p.type() != PropertyRegistry.ValueType.COLOR || CssWideKeyword.of(value) != null) return true;
        // outline-color だけは invert を取る（CSS UI 4 §3.4）
        if ("outline-color".equals(key) && "invert".equalsIgnoreCase(value.trim())) return true;
        return ColorParser.isColor(value);
    }

    /** 宣言 {@code i} のプロパティ（ショートハンドならサブプロパティも）を {@code source} の値へ戻す。 */
    private static void revert(StyleTable target, int i, CompiledDeclarations decls, StyleTable source) {
        revertOne(target, decls.ids[i], decls.names[i], source);
        int[] subIds = decls.subIds[i];
        for (int j = 0; j < subIds.length; j++) revertOne(target, subIds[j], decls.subNames[i][j], source);
    }

    private static void revertOne(StyleTable target, int id, String name, StyleTable source) {
        if (id >= 0) target.put(id, source.value(id));
        else target.putExtra(name, source.custom(name));
    }

    /** {@code all} はカスタムプロパティと {@code direction} 以外のすべてを書き換える。 */
    private static void applyAll(StyleTable target, CssWideKeyword keyword,
                                 StyleTable revertSource, StyleTable layerBase, Style parent) {
        target.clearForAll();
        StyleTable source = keyword == CssWideKeyword.REVERT_LAYER ? layerBase
                : keyword == CssWideKeyword.REVERT ? revertSource : null;
        int direction = CssPropertyIndex.DIRECTION;
        if (source != null) {
            for (int id = 0; id < source.values.length; id++) {
                if (id != direction && source.values[id] != null) target.put(id, source.values[id]);
            }
            if (source.extras != null) {
                source.extras.forEach((k, v) -> {
                    if (!k.startsWith("--")) target.putExtra(k, v);
                });
            }
            return;
        }
        for (String longhand : PropertyRegistry.allLonghands()) {
            boolean fromParent = keyword == CssWideKeyword.INHERIT
                    || (keyword != CssWideKeyword.INITIAL && PropertyRegistry.isInherited(longhand));
            String value = fromParent && parent != null ? parent.cssProperty(longhand) : null;
            if (value == null) value = PropertyRegistry.initialValue(longhand);
            if (value != null) target.put(longhand, value);
        }
    }

    private static final String[] SIDES = {"top", "right", "bottom", "left"};
    private static final String[] CORNERS = {"top-left", "top-right", "bottom-right", "bottom-left"};

    /**
     * UA の部品で描くチェックボックス・ラジオボタン（{@code appearance} が none 以外）の算出値の調整。
     * Chrome（LayoutTheme::AdjustStyle）と同じく、作者の枠線・padding・角丸は効かない（0 に戻す）。
     * 枠の色は UA のスタイルシートだけでカスケードした値（状態ごとの部品の色。ua.css の :hover / :checked など）に
     * 置き換え、描画側はこれを部品の輪・強調色として読む。背景色は算出値に残るが描画に使わない。
     *
     * 何が壊れていたか: 以前は作者の border / background / padding がそのまま部品の見た目と大きさに効き、
     * Chrome と違って見えた。
     */
    static void adjustForAppearance(HtmlNode node, StyleTable result, StyleTable uaValues) {
        boolean toggle = StyleResolver.isNativeToggle(node, result.get(CssProperty.APPEARANCE));
        if (!toggle && !StyleResolver.isNativeRange(node, result.get(CssProperty.APPEARANCE))) return;
        // UA の宣言は解析のときにロングハンドへ展開してあるので、辺ごとの色をそのまま読む
        for (int i = 0; i < 4; i++) {
            String side = SIDES[i];
            if (toggle) {
                result.put("border-" + side + "-width", "0px");
                result.put("padding-" + side, "0px");
                result.put("border-" + CORNERS[i] + "-radius", "0px");
            }
            String uaColor = uaValues.get("border-" + side + "-color");
            if (uaColor != null) result.put("border-" + side + "-color", uaColor);
        }
    }
}
