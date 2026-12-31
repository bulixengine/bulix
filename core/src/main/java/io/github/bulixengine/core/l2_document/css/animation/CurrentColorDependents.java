package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.computed_style.BoxGeomStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.InheritanceRecipe;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleTable;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.FilterList;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitText;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 文字色（{@code color}）が補間で動いている間、{@code currentcolor} を使う値をその時刻の色で書き直す（BX-329 ④）。文字色の補間は描画の側のチャネル
 * （{@code MotionCurve}）が持つので、論理の側の算出値の {@code currentcolor} は目標の色で解かれ、枠・縁取り・影・文字の装飾・色の関数
 * （{@code color-mix()}・相対色・{@code light-dark()}）は始めから終点の色だった（CSS Color 4 §4.3: 使う値は今の文字色）。
 *
 * <p>入力は要素のカスケードの表（指定値。色の関数の中の {@code currentcolor} がまだ残っている）。書き直すのは、見える値だけ: 値に
 * {@code currentcolor} を書いた色のプロパティ（{@code background-color} は描画の側のチャネルなので除く）、初期値が {@code currentcolor} の
 * 色のうち描く線を持つもの（枠・縁取り・段の罫・文字の装飾・圏点・文字の縁取り）、色を省いた・{@code currentcolor} の影と
 * {@code drop-shadow()}。見えない初期値（線の無い枠の色など）は書き直さない（文字色の遷移のたびに無関係な要素を解き直さない。決定 Y）。</p>
 */
public final class CurrentColorDependents {
    private CurrentColorDependents() {}

    /** 色の型のロングハンドのうち、書き直しの対象（{@code color} と描画の側のチャネルを除く）。宣言の表から 1 度だけ作る不変の列。 */
    private static final List<String> COLOR_PROPERTIES = colorProperties();

    /** 影と影を持つフィルタ（色を省けば {@code currentcolor}）。 */
    private static final List<String> SHADOW_PROPERTIES = List.of("box-shadow", "text-shadow", "filter", "backdrop-filter");

    private static List<String> colorProperties() {
        List<String> out = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (p.isShorthand() || p.type() != PropertyRegistry.ValueType.COLOR || p.name().startsWith("--")) continue;
            if (p.name().equals(CssProperty.COLOR) || PropertyRegistry.motionChannel(p.name()) != 0) continue;
            out.add(p.name());
        }
        return List.copyOf(out);
    }

    /**
     * 型付きのスタイル {@code s} が {@code currentcolor} を使う見える値を持ちうるか（{@link #overrides} の前の安い篩。偽なら書き直す値は無い）:
     * 宣言が {@code currentcolor} を書いた（色の関数の中を含む。{@link InheritanceRecipe#COLOR}）、線を持つ枠・縁取り・段の罫の色が
     * {@code currentcolor}、要素の色の影・{@code drop-shadow()}、文字の装飾がある。手がかりの無いスタイルは真。
     */
    public static boolean mayUse(Style s) {
        if (s.recipe == null || (s.recipe.deps & InheritanceRecipe.COLOR) != 0) return true;
        VisualStyle v = s.visual;
        BoxGeomStyle b = s.box;
        if (drawn(b.borderTopStyle) && v.isCurrentColor(VisualStyle.CS_borderTopColor)) return true;
        if (drawn(b.borderRightStyle) && v.isCurrentColor(VisualStyle.CS_borderRightColor)) return true;
        if (drawn(b.borderBottomStyle) && v.isCurrentColor(VisualStyle.CS_borderBottomColor)) return true;
        if (drawn(b.borderLeftStyle) && v.isCurrentColor(VisualStyle.CS_borderLeftColor)) return true;
        if (drawn(v.outlineStyle) && v.isCurrentColor(VisualStyle.CS_outlineColor)) return true;
        if (drawn(s.rare.columnRuleStyle) && v.isCurrentColor(VisualStyle.CS_columnRuleColor)) return true;
        if (v.boxShadow != null && v.boxShadow.usesCurrentColor()) return true;
        if (s.inheritedPaint.textShadow != null && s.inheritedPaint.textShadow.usesCurrentColor()) return true;
        if (usesCurrentColor(v.filter) || usesCurrentColor(v.backdropFilter)) return true;
        String deco = s.inheritedPaint.textDecoration;
        return deco != null && !deco.equals("none");
    }

    private static boolean drawn(io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle style) {
        return style != null && style != io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle.NONE
                && style != io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle.HIDDEN;
    }

    private static boolean usesCurrentColor(FilterList f) {
        if (f == null) return false;
        for (int i = 0, n = f.size(); i < n; i++) if (f.kind(i) == FilterList.Kind.DROP_SHADOW && f.currentColor(i)) return true;
        return false;
    }

    /**
     * カスケードの表 {@code declared} のうち {@code currentcolor} を使う見える値を、文字色 {@code colorText} で解いた字句（プロパティ → 値）。
     * 無ければ空。
     */
    public static Map<String, String> overrides(StyleTable declared, String colorText) {
        Map<String, String> out = null;
        for (String property : COLOR_PROPERTIES) {
            String v = declared.get(property);
            String resolved;
            if (v == null) {
                if (!"currentcolor".equalsIgnoreCase(PropertyRegistry.initialValue(property)) || !drawn(property, declared)) continue;
                resolved = colorText;
            } else {
                if (!UnitText.containsIgnoreCase(v, "currentcolor")) continue;
                resolved = UnitText.replaceCurrentColor(v, colorText);
            }
            (out == null ? out = new LinkedHashMap<>() : out).put(property, resolved);
        }
        for (String property : SHADOW_PROPERTIES) {
            String v = declared.get(property);
            if (v == null || v.equalsIgnoreCase("none")) continue;
            String explicit = CompoundInterpolator.withColor(property, v, "currentcolor");
            if (!UnitText.containsIgnoreCase(explicit, "currentcolor")) continue;
            (out == null ? out = new LinkedHashMap<>() : out).put(property, UnitText.replaceCurrentColor(explicit, colorText));
        }
        return out == null ? Map.of() : out;
    }

    /** 初期値が {@code currentcolor} の色 {@code property} を描く線があるか（線の種類が {@code none}・{@code hidden} でない）。 */
    private static boolean drawn(String property, StyleTable declared) {
        String line = switch (property) {
            case "border-top-color" -> "border-top-style";
            case "border-right-color" -> "border-right-style";
            case "border-bottom-color" -> "border-bottom-style";
            case "border-left-color" -> "border-left-style";
            case "outline-color" -> "outline-style";
            case "column-rule-color" -> "column-rule-style";
            case "text-decoration-color" -> "text-decoration-line";
            case "text-emphasis-color" -> "text-emphasis-style";
            case "-webkit-text-stroke-color" -> "-webkit-text-stroke-width";
            default -> null;
        };
        if (line == null) return false;
        String v = declared.get(line);
        if (v == null) return false;
        String t = v.trim();
        return !(t.equalsIgnoreCase("none") || t.equalsIgnoreCase("hidden") || t.equals("0") || t.equalsIgnoreCase("0px"));
    }
}
