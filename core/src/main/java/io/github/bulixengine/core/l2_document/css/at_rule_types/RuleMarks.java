package io.github.bulixengine.core.l2_document.css.at_rule_types;

import io.github.bulixengine.core.l2_document.css.css_syntax.Substitutions;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitText;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.ViewportUnits;

/** 値が名前で指す規則（{@code @keyframes}・{@code @position-try}）の中の値が、名指した要素の何に依るかの印（字句だけで決まる純粋関数）。 */
public final class RuleMarks {
    private RuleMarks() {}
    /**
     * 規則の中の値の印: 算出で px にする単位がある・書字方向で軸の決まる単位がある・ビューポートを基準にする単位がある・{@code var()} か
     * {@code env()} がある・{@code currentcolor} がある。
     */
    public static final int UNITS = 1, AXIS = 2, VIEWPORT = 4, VARIABLE = 8, COLOR = 16;

    /** 規則の中の値 {@code text} の、単位の印（規則を読むときに 1 度だけ求める）。 */
    public static int unitsOf(String text) {
        if (!UnitText.hasAbsolutizableUnit(text)) return 0;
        return UNITS | (UnitText.hasWritingAxisUnit(text, null) ? AXIS : 0) | (ViewportUnits.inValue(text) ? VIEWPORT : 0);
    }

    /** 規則の中の値 {@code text} の、要素のほかの値を指す印。 */
    static int referencesOf(String text) {
        return (Substitutions.resolvable(text) ? VARIABLE : 0) | (UnitText.mentionsCurrentColor(text) ? COLOR : 0);
    }
}
