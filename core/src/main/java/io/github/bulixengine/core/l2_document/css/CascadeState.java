package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.selector_matching.CascadeOrigin;
import io.github.bulixengine.core.l2_document.css.selector_matching.Specificity;
import io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block.CompiledDeclarations;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.CustomPropertyRegistration;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet.StyleRule;
import io.github.bulixengine.core.l2_document.css.computed_style.LogicalProperties;
import io.github.bulixengine.core.l2_document.css.computed_style.Shorthands;
import io.github.bulixengine.core.l2_document.css.computed_style.SpecifiedValue;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleTable;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssWideKeyword;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * カスケードを重ねていく途中の状態（BX-240A で {@code StyleResolver} から分けた）。規則の宣言を、オリジンとレイヤーが変わるたびに
 * 巻き戻し先のスナップショットを取りながら、宣言順に適用する。
 *
 * <p>表に書くのは要素が宣言した値だけで、継承する値は持たない（継承は算出スタイルを組むときに親の型付きの群から写す。
 * {@link Style#fromSource}）。{@code --*} だけは {@code var()} の参照先なので、親の表を共有して始める。</p>
 */
public final class CascadeState {
    private final StyleTable result;
    private final StyleTable uaValues;
    private final StyleTable userValues;

    /** 現在のレイヤー（と重要度・オリジン）の始まりの時点の結果。{@code revert-layer} の巻き戻し先。 */
    private StyleTable layerBase;
    /**
     * 作者の宣言（style 属性を含む）が書いた背景と枠線（角丸・枠の画像を含む）のロングハンドの名前（出どころを見るときだけ。後の
     * {@code revert}・{@code revert-layer}・{@code all} の巻き戻しで消す）。CSS UI 4 の appearance を止めるプロパティ（select の部品の見た目。
     * {@link #adjustSelect}）。
     */
    private java.util.Set<String> authorDecorations;

    /** 作者の宣言が背景か枠線を書いたか（{@link #authorDecorations} が空でない）。 */
    boolean authorDecoration() { return authorDecorations != null && !authorDecorations.isEmpty(); }
    private CascadeOrigin currentOrigin;
    private int currentLayer;
    private boolean currentImportant;
    private boolean started;

    /**
     * @param uaValues   UA オリジンの宣言だけで重ねた結果（{@code revert} の巻き戻し先）。巻き戻しを追わないなら null
     * @param userValues UA とユーザーのオリジンの宣言で重ねた結果。巻き戻しを追わないなら null
     */
    CascadeState(StyleTable result, StyleTable uaValues, StyleTable userValues) {
        this.result = result;
        this.uaValues = uaValues;
        this.userValues = userValues;
        this.layerBase = uaValues != null ? result.copy() : null;
    }

    void apply(StyleRule rule) {
        Specificity s = rule.specificity;
        if (!started || s.origin() != currentOrigin || s.layer() != currentLayer || s.important() != currentImportant) {
            if (uaValues != null) layerBase = result.copy();
            currentOrigin = s.origin();
            currentLayer = s.layer();
            currentImportant = s.important();
            started = true;
        }
        switch (s.origin()) {
            case USER_AGENT -> {
                applyDeclarations(result, rule.compiled(), null, layerBase);
                if (uaValues != null) {
                    applyDeclarations(uaValues, rule.compiled(), null, uaValues);
                    applyDeclarations(userValues, rule.compiled(), null, userValues);
                }
            }
            case USER -> {
                applyDeclarations(result, rule.compiled(), uaValues, layerBase);
                if (uaValues != null) applyDeclarations(userValues, rule.compiled(), uaValues, userValues);
            }
            default -> {
                applyDeclarations(result, rule.compiled(), userValues, layerBase);
                noteAuthor(rule.compiled());
            }
        }
    }

    /** 作者の宣言 {@code decls} が書いた背景と枠線のロングハンドを {@link #authorDecorations} に入れ、巻き戻した名前を消す（出どころを見るときだけ）。 */
    private void noteAuthor(CompiledDeclarations decls) {
        if (uaValues == null) return;
        for (int i = 0; i < decls.n; i++) {
            if (decls.invalid[i]) continue;
            CssWideKeyword k = decls.wide[i];
            boolean back = k == CssWideKeyword.REVERT || k == CssWideKeyword.REVERT_LAYER;
            if (decls.isAll[i]) {
                if (k != null && authorDecorations != null) authorDecorations.clear(); // all は背景と枠線を全部書き換える（巻き戻しなら作者の値は消える）
                if (k != null && !back) noteDecoration("background-color", false); // initial・inherit・unset も作者が書いた値
                continue;
            }
            String[] subs = decls.subNames[i];
            if (subs != null && subs.length != 0) for (String sub : subs) noteDecoration(sub, back);
            else noteDecoration(decls.names[i], back);
        }
    }

    private void noteDecoration(String name, boolean reverted) {
        if (!name.startsWith("background") && !name.startsWith("border")) return;
        if (reverted) {
            if (authorDecorations != null) authorDecorations.remove(name);
        } else {
            if (authorDecorations == null) authorDecorations = new java.util.HashSet<>();
            authorDecorations.add(name);
        }
    }

    /**
     * 表現の属性の宣言（{@code PresentationalHints}）。作者のオリジンの、どの層よりも前の詳細度 0 の宣言（CSS Cascade 5 §6.2）なので、
     * {@code revert-layer} の巻き戻し先は作者の規則の始まり（ユーザーまでの結果）とは別の層の始まりになる。
     */
    void applyHints(CompiledDeclarations declarations) {
        if (declarations == null) return;
        if (uaValues != null) layerBase = result.copy();
        currentOrigin = CascadeOrigin.AUTHOR;
        currentLayer = HINTS_LAYER;
        currentImportant = false;
        started = true;
        applyDeclarations(result, declarations, userValues, layerBase);
        noteAuthor(declarations);
    }

    /** 表現の属性の層の番号（作者のどの層とも違う）。 */
    private static final int HINTS_LAYER = Integer.MIN_VALUE;

    /** style 属性の宣言。作者のスタイルの層に入っていない宣言と同じ位置で重なる。 */
    void applyInline(CompiledDeclarations declarations) {
        if (declarations == null) return;
        if (currentOrigin != CascadeOrigin.AUTHOR || currentLayer != Specificity.UNLAYERED) {
            if (uaValues != null) layerBase = result.copy();
            currentOrigin = CascadeOrigin.AUTHOR;
            currentLayer = Specificity.UNLAYERED;
        }
        applyDeclarations(result, declarations, userValues, layerBase);
        noteAuthor(declarations);
    }

    /**
     * カスケードの始まりの表: 親の {@code --*}（{@code var()} の参照先。書き換えるまで親の表を共有する）と、登録済みのカスタム
     * プロパティ（{@code @property}）の初期値。継承するロングハンドは入れない（{@link Style#fromSource} が親の型付きの群から写す）。
     */
    public static StyleTable start(Style parent, StyleSheet sheet) {
        StyleTable result = StyleTable.inheriting(parent);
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
                                          StyleTable revertSource, StyleTable layerBase) {
        for (int i = 0; i < decls.n; i++) {
            String key = decls.names[i];
            CssWideKeyword keyword = decls.wide[i];

            if (decls.isAll[i]) {
                if (keyword != null) applyAll(target, keyword, revertSource, layerBase);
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
            // 論理プロパティも宣言の順のまま重ねる（物理へ写すのは writing-mode・direction が決まった算出の前。BX-318A）
            SpecifiedValue value = keyword == CssWideKeyword.REVERT ? UNSET : decls.values[i];
            if (id >= 0) target.put(id, value);
            else target.putExtra(key, value.text);
        }
    }

    /** UA 自身の {@code revert}（巻き戻すオリジンが無い）は {@code unset}。 */
    private static final SpecifiedValue UNSET = SpecifiedValue.of(PropertyIds.NONE, "unset");

    /** 宣言 {@code i} のプロパティ（ショートハンドならサブプロパティも）を {@code source} の値へ戻す。 */
    private static void revert(StyleTable target, int i, CompiledDeclarations decls, StyleTable source) {
        revertOne(target, decls.ids[i], decls.names[i], source);
        int[] subIds = decls.subIds[i];
        for (int j = 0; j < subIds.length; j++) revertOne(target, subIds[j], decls.subNames[i][j], source);
    }

    /**
     * 1 つのプロパティを巻き戻す。論理と物理の組に入るプロパティで巻き戻し先に宣言が無ければ {@code unset} を書く（BX-325 ③。以前は宣言を
     * 消したので、同じ層で先に書いた相方〔{@code margin-inline-start: 5px; margin-left: revert-layer} の論理の側〕が残って勝っていた）。
     */
    private static void revertOne(StyleTable target, int id, String name, StyleTable source) {
        if (id < 0) {
            target.putExtra(name, source.custom(name));
            return;
        }
        SpecifiedValue v = source.value(id);
        // 物理のプロパティを戻す先に値が無く、先に書いた論理の宣言が同じ辺へ写るなら、unset を後の順で書いて論理の値に勝たせる（BX-325 ③。
        // 以前は値を消すだけで、先の margin-inline-start が残った）。論理のプロパティを戻す先に値が無ければ消すだけ（戻す先の起点の物理の
        // 値が残る。unset を書くと UA の物理の枠線を消した: WPT compute-kind-widget-fallback-props-revert-001）
        if (v == null && !LogicalProperties.isLogical(id) && target.hasLogical() && LogicalProperties.targetSlot(id) >= 0) {
            v = SpecifiedValue.of(id, "unset");
        }
        target.put(id, v);
    }

    /** {@code all} はカスタムプロパティと {@code direction} 以外のすべてを書き換える。 */
    private static void applyAll(StyleTable target, CssWideKeyword keyword,
                                 StyleTable revertSource, StyleTable layerBase) {
        target.clearForAll();
        StyleTable source = keyword == CssWideKeyword.REVERT_LAYER ? layerBase
                : keyword == CssWideKeyword.REVERT ? revertSource : null;
        if (source != null) {
            target.restoreAllFrom(source);
            if (source.extras() != null) {
                source.extras().forEach((k, v) -> {
                    if (!k.startsWith("--")) target.putExtra(k, v);
                });
            }
            return;
        }
        for (String longhand : PropertyRegistry.allLonghands()) {
            if (LogicalProperties.isLogical(PropertyIds.of(longhand))) continue; // 物理の対が書き換わる
            // 親の値を写さず、個別の宣言と同じ全域キーワードで置く（算出が親から受け取り、継承の手がかりにも載る。BX-369。以前はここで親の値を
            // 写し、親だけが変わったときに古い値のまま残った）
            boolean fromParent = keyword == CssWideKeyword.INHERIT
                    || (keyword != CssWideKeyword.INITIAL && PropertyRegistry.isInherited(longhand));
            String value = fromParent ? "inherit" : PropertyRegistry.initialValue(longhand);
            if (value != null) target.put(longhand, value);
        }
    }

    private static final String[] BORDER_WIDTHS = {CssProperty.BORDER_TOP_WIDTH, CssProperty.BORDER_RIGHT_WIDTH, CssProperty.BORDER_BOTTOM_WIDTH, CssProperty.BORDER_LEFT_WIDTH};
    private static final String[] BORDER_COLORS = {CssProperty.BORDER_TOP_COLOR, CssProperty.BORDER_RIGHT_COLOR, CssProperty.BORDER_BOTTOM_COLOR, CssProperty.BORDER_LEFT_COLOR};
    private static final String[] PADDINGS = {CssProperty.PADDING_TOP, CssProperty.PADDING_RIGHT, CssProperty.PADDING_BOTTOM, CssProperty.PADDING_LEFT};
    private static final String[] RADII = {CssProperty.BORDER_TOP_LEFT_RADIUS, CssProperty.BORDER_TOP_RIGHT_RADIUS, CssProperty.BORDER_BOTTOM_RIGHT_RADIUS,
            CssProperty.BORDER_BOTTOM_LEFT_RADIUS};
    /** OS の部品で描く select・textarea の角の半径（Chrome〈Windows〉の部品の丸み）。 */
    private static final String NATIVE_RADIUS = "2px";

    /**
     * select・textarea の部品の見た目（CSS UI 4 §7.2・§7.4）: {@code appearance} が部品の見た目（{@code auto} と、{@code button}・{@code menulist}
     * ほかの互換の値）で、作者が背景か枠線（角丸を含む）を書いていなければ、OS の部品と同じく角を丸める（{@link #NATIVE_RADIUS}）。
     * UA のスタイルシートの select・textarea は Chromium の html.css と同じく角を丸めない。{@code none}・{@code base-select}・一覧でない select の
     * {@code menulist-button}（CSS の箱に下向きのボタン）と、作者が背景か枠線を書いた select（値が UA と同じでも。出どころで決める）は
     * CSS の箱のまま描く。
     *
     * <p>何が壊れていたか: 以前は UA のスタイルシートが select の角を常に丸め、{@code menulist-button} と作者が枠線・背景を書いた select が
     * Chrome と違って丸かった（WPT の {@code css-ui/appearance-menulist-button-002}。参照の {@code -webkit-appearance} が捨てられていた間は
     * 偽って合格していた）。textarea も同じ規則にした（BX-345 ⑳。中身を流れの文字として角の内側で切り抜くので、枠を消した欄の端の字が丸く
     * 欠けた。WPT css-text/white-space/textarea-pre-wrap-014）。</p>
     */
    private static void roundNativeBox(HtmlNode node, StyleTable result, boolean authorDecoration) {
        if (authorDecoration) return;
        String a = result.get(CssProperty.APPEARANCE);
        String v = a == null ? "auto" : a.trim().toLowerCase(java.util.Locale.ROOT);
        if (v.equals("none") || v.equals("base-select")) return;
        if (v.equals("menulist-button") && node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SELECT)
                && io.github.bulixengine.core.l2_document.dom.form_controls.SelectOptions.isDropDown(node)) return;
        for (String radius : RADII) result.put(radius, NATIVE_RADIUS);
    }

    /**
     * UA の部品で描くチェックボックス・ラジオボタン（{@code appearance} が none 以外）の算出値の調整。
     * Chrome（LayoutTheme::AdjustStyle）と同じく、作者の枠線・padding・角丸は効かない（0 に戻す）。
     * 枠の色は UA のスタイルシートだけでカスケードした値（状態ごとの部品の色。ua.css の :hover / :checked など）に
     * 置き換え、描画側はこれを部品の輪・強調色として読む。背景色は算出値に残るが描画に使わない。
     *
     * 何が壊れていたか: 以前は作者の border / background / padding がそのまま部品の見た目と大きさに効き、
     * Chrome と違って見えた。
     */
    static void adjustForAppearance(HtmlNode node, StyleTable result, StyleTable uaValues, boolean authorDecoration) {
        if (node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SELECT) || node.is(io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.TEXTAREA)) {
            roundNativeBox(node, result, authorDecoration);
            return;
        }
        boolean toggle = StyleResolver.isNativeToggle(node, result.get(CssProperty.APPEARANCE));
        if (!toggle && !StyleResolver.isNativeRange(node, result.get(CssProperty.APPEARANCE))) return;
        // UA の宣言は解析のときにロングハンドへ展開してあるので、辺ごとの色をそのまま読む
        for (int i = 0; i < 4; i++) {
            if (toggle) {
                result.put(BORDER_WIDTHS[i], "0px");
                result.put(PADDINGS[i], "0px");
                result.put(RADII[i], "0px");
            }
            String uaColor = uaValues.get(BORDER_COLORS[i]);
            if (uaColor != null) result.put(BORDER_COLORS[i], uaColor);
        }
    }
}
