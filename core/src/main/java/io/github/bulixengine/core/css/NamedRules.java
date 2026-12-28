package io.github.bulixengine.core.css;

/**
 * 値が名前で指す規則（{@code @keyframes}・{@code @position-try}）の中の長さを、名指した要素の算出の段で px にする（M9-9A）。規則は文書に 1 つで、
 * {@code em}・{@code vw} などの基準は要素ごとに違うので、規則を読むときには px にできない。
 *
 * <p>単位を持つ規則だけ、要素の基準で px にした写しを作り、{@code animation-name}・{@code position-try-fallbacks} の型付きの値
 * （{@link MotionList}・{@link PositionTryFallbacks}）に付ける。配置と描画は付いた規則を読むので、単位も基準も受け取らない。基準が変わったら
 * 要素を解き直す印（{@link InheritanceRecipe}・{@link StyleFacts#usesViewportUnits}）は、宣言の値と同じ規則で立てる。</p>
 *
 * <p>何が壊れていたか: 以前は規則の単位を配置と描画が解き、そこへ届かない基準の単位（{@code lh}・{@code cqw} ほか）は近似か 0 だった。</p>
 */
final class NamedRules {
    private NamedRules() { }

    /** 規則の中の値の印: 算出で px にする単位がある・書字方向で軸の決まる単位がある・ビューポートを基準にする単位がある。 */
    static final int UNITS = 1, AXIS = 2, VIEWPORT = 4;

    /** 規則の中の値 {@code text} の印（規則を読むときに 1 度だけ求める）。 */
    static int unitsOf(String text) {
        if (!UnitText.hasAbsolutizableUnit(text)) return 0;
        return UNITS | (UnitText.hasWritingAxisUnit(text, null) ? AXIS : 0) | (ViewportUnits.inValue(text) ? VIEWPORT : 0);
    }

    /** 印 {@code units} の規則を名指す要素の、親の値に依る印（{@link InheritanceRecipe#depsOf} の値の規則と同じ）。 */
    static int deps(int units) {
        return ((units & UNITS) != 0 ? InheritanceRecipe.FONT : 0) | ((units & AXIS) != 0 ? InheritanceRecipe.OTHER : 0);
    }

    /** 算出を終えた表 {@code style} の値に、シート {@code sheet} の規則を付ける。返り値は px にした規則の印の和。 */
    static int attach(StyleTable style, StyleSheet sheet, ValueComputer.Context ctx) {
        if (sheet == null) return 0;
        int units = 0;
        SpecifiedValue names = style.value(CssPropertyIndex.ANIMATION_NAME);
        if (names != null && !sheet.keyframes.isEmpty() && names.typed instanceof MotionList list) {
            for (int i = 0; i < list.size(); i++) units |= unitsOf(sheet.keyframes.get(MotionList.name(list, i)));
            if (units != 0) {
                UnitBasis basis = ValueComputer.basisOf(style, ctx);
                style.put(CssPropertyIndex.ANIMATION_NAME, names.withTyped(list.withRules(name -> {
                    Keyframes rule = sheet.keyframes.get(name);
                    return unitsOf(rule) != 0 ? rule.computed(basis) : null;
                })));
            }
        }
        SpecifiedValue fallbacks = style.value(CssPropertyIndex.POSITION_TRY_FALLBACKS);
        if (fallbacks != null && !sheet.positionTryRules.isEmpty() && fallbacks.typed instanceof PositionTryFallbacks list && !list.isNone()) {
            for (PositionTryFallbacks.Option o : list.options()) {
                PositionTryRule rule = o.name() != null ? sheet.positionTryRules.get(o.name()) : null;
                if (rule != null) units |= rule.units();
            }
            UnitBasis basis = units != 0 ? ValueComputer.basisOf(style, ctx) : null;
            style.put(CssPropertyIndex.POSITION_TRY_FALLBACKS, fallbacks.withTyped(list.withRules(name -> {
                PositionTryRule rule = sheet.positionTryRules.get(name);
                return rule == null || rule.units() == 0 ? rule : rule.computed(basis);
            })));
        }
        return units;
    }

    private static int unitsOf(Keyframes rule) {
        int units = 0;
        if (rule != null) for (KeyframeBlock block : rule.blocks()) units |= block.units();
        return units;
    }
}
