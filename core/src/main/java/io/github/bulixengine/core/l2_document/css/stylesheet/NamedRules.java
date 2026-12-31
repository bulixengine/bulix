package io.github.bulixengine.core.l2_document.css.stylesheet;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.property_grammar.DeclarationCheck;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.at_rule_types.KeyframeBlock;
import io.github.bulixengine.core.l2_document.css.at_rule_types.Keyframes;
import io.github.bulixengine.core.l2_document.css.at_rule_types.MotionList;
import io.github.bulixengine.core.l2_document.css.at_rule_types.PositionTryFallbacks;
import io.github.bulixengine.core.l2_document.css.at_rule_types.PositionTryRule;
import io.github.bulixengine.core.l2_document.css.at_rule_types.RuleMarks;
import io.github.bulixengine.core.l2_document.css.computed_style.InheritanceRecipe;
import io.github.bulixengine.core.l2_document.css.computed_style.SpecifiedValue;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleTable;
import io.github.bulixengine.core.l2_document.css.computed_style.ValueComputer;
import io.github.bulixengine.core.l2_document.css.style_derivation.VarResolver;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssProperty;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import io.github.bulixengine.core.l2_document.css.css_syntax.ParsedValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.Substitutions;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitText;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 値が名前で指す規則（{@code @keyframes}・{@code @position-try}）の中の値を、名指した要素の算出の段で解く（BX-399A。色と {@code var()} は BX-399B）。
 * 規則は文書に 1 つで、{@code em}・{@code vw} などの基準も、{@code currentcolor}・{@code var()} の指す値も要素ごとに違うので、規則を読むときには
 * 解けない。
 *
 * <p>解くものを持つ規則だけ、要素の値で解いた写しを作り、{@code animation-name}・{@code position-try-fallbacks} の型付きの値
 * （{@link MotionList}・{@link PositionTryFallbacks}）に付ける。配置・描画・補間は付いた規則を読むので、単位も基準も色も受け取らない。基準や
 * 色が変わったら要素を解き直す印（{@link InheritanceRecipe}・{@code StyleFacts#usesViewportUnits}）は、宣言の値と同じ規則で立てる。</p>
 *
 * <p>何が壊れていたか: 以前は規則の単位を配置と描画が解き、そこへ届かない基準の単位（{@code lh}・{@code cqw} ほか）は近似か 0 だった。描画の側の
 * チャネルの {@code currentcolor} と、全ての {@code var()} は解かずに捨て、{@code currentcolor} を使うことが手がかりに無いので、継いだ色が変わっても
 * 前の色のまま残った（不具合 40）。</p>
 */
public final class NamedRules {
    private final StyleTable style;
    private final Map<String, String> env;
    private final ValueComputer.Context ctx;
    /** 解くときだけ組む、要素の単位の基準と変数の引き当て。 */
    private UnitBasis basis;
    private VarResolver vars;
    /** 付けた規則の印の和（変数を置き換えて初めて現れた単位・色を含む）。 */
    private int marks;

    private NamedRules(StyleTable style, Map<String, String> env, ValueComputer.Context ctx) {
        this.style = style;
        this.env = env;
        this.ctx = ctx;
    }

    /** 印 {@code marks} の規則を名指す要素の、親の値に依る印（{@link InheritanceRecipe#depsOf} の値の規則と同じ）。 */
    public static int deps(int marks) {
        return ((marks & RuleMarks.UNITS) != 0 ? InheritanceRecipe.FONT : 0) | ((marks & (RuleMarks.AXIS | RuleMarks.VARIABLE)) != 0 ? InheritanceRecipe.OTHER : 0)
                | ((marks & RuleMarks.COLOR) != 0 ? InheritanceRecipe.COLOR : 0);
    }

    /**
     * 算出を終えた表 {@code style} の値に、シート {@code sheet} の規則を付ける。{@code env} は埋め込み側の環境変数。返り値は付けた規則の印の和。
     */
    public static int attach(StyleTable style, StyleSheet sheet, Map<String, String> env, ValueComputer.Context ctx) {
        if (sheet == null) return 0;
        SpecifiedValue names = style.value(CssPropertyIndex.ANIMATION_NAME), fallbacks = style.value(CssPropertyIndex.POSITION_TRY_FALLBACKS);
        MotionList animations = names != null && !sheet.keyframes.isEmpty() && names.typed instanceof MotionList l ? l : null;
        PositionTryFallbacks tries = fallbacks != null && !sheet.positionTryRules.isEmpty()
                && fallbacks.typed instanceof PositionTryFallbacks l && !l.isNone() ? l : null;
        if (animations == null && tries == null) return 0;
        NamedRules element = new NamedRules(style, env, ctx);
        if (animations != null) {
            boolean own = false;
            for (int i = 0; i < animations.size(); i++) own |= marksOf(sheet.keyframes.get(MotionList.name(animations, i))) != 0;
            if (own) style.put(CssPropertyIndex.ANIMATION_NAME, names.withTyped(animations.withRules(name -> {
                Keyframes rule = sheet.keyframes.get(name);
                return marksOf(rule) != 0 ? new Keyframes(rule.name(), rule.blocks().stream().map(element::computed).toList()) : null;
            })));
        }
        if (tries != null) {
            style.put(CssPropertyIndex.POSITION_TRY_FALLBACKS, fallbacks.withTyped(tries.withRules(name -> {
                PositionTryRule rule = sheet.positionTryRules.get(name);
                return rule == null || rule.marks() == 0 ? rule : element.computed(rule);
            })));
        }
        return element.marks;
    }

    /** 段 {@code block} を要素の値で解いた段（解くものが無ければその段）。変形のほかの長さは論理の側が重ねて算出し直すので、字句のまま。 */
    private KeyframeBlock computed(KeyframeBlock block) {
        if (block.marks() == 0) return block;
        Map<String, String> out = new LinkedHashMap<>(block.declarations());
        out.replaceAll((property, text) -> value(property, text, (PropertyRegistry.motionChannel(property) & AnimationSpec.CH_TRANSFORM) != 0));
        String timing = out.remove(CssProperty.ANIMATION_TIMING_FUNCTION); // var() を含むので、規則を読むときに緩急にできなかった
        MotionList steps = timing != null ? MotionList.easings(timing) : null;
        return KeyframeBlock.of(block.percent(), steps != null ? MotionList.easing(steps, 0) : block.easing(), Collections.unmodifiableMap(out));
    }

    /** 規則 {@code rule} の宣言を要素の値で解いた写し。 */
    private PositionTryRule computed(PositionTryRule rule) {
        Map<String, String> out = new LinkedHashMap<>();
        // var() のショートハンドは、置き換えて初めて分けられる（解けない値は unset で、辺の値にならず捨てられる）
        rule.declarations().forEach((property, text) -> CssParser.CssRuleParser.putPositionTryDecl(property, ParsedValue.parse(value(property, text, true)), out));
        return new PositionTryRule(rule.name(), out);
    }

    private static int marksOf(Keyframes rule) {
        int marks = 0;
        if (rule != null) for (KeyframeBlock block : rule.blocks()) marks |= block.marks();
        return marks;
    }

    /**
     * 規則の中の宣言 {@code property}: {@code text} を要素の値で解いた字句。{@code var()} が解けない・置き換えた値を受け取れないなら {@code unset}
     * （要素の宣言と同じ。CSS Variables 1 §3.1）。{@code lengths} なら長さの単位も px にする。
     */
    String value(String property, String text, boolean lengths) {
        if (property.startsWith("--")) return text; // 規則の中のカスタムプロパティは動かさない
        if (Substitutions.resolvable(text)) {
            marks |= RuleMarks.VARIABLE;
            if (vars == null) vars = VarResolver.of(style, env, (name, resolved) -> resolved); // 表の --* は算出を終えている
            String with = vars.substitute(text);
            text = with != null && DeclarationCheck.accepts(property, with) ? with : "unset";
        }
        if (UnitText.mentionsCurrentColor(text)) {
            marks |= RuleMarks.COLOR;
            // color 自身の currentcolor は継いだ色（CSS Color 4 §4.3）
            text = UnitText.replaceCurrentColor(text, ValueComputer.colorText(property.equals(CssProperty.COLOR) ? null : style, ctx));
        }
        int units = lengths ? RuleMarks.unitsOf(text) : 0;
        if (units == 0) return text;
        marks |= units;
        if (basis == null) basis = ValueComputer.basisOf(style, ctx);
        return LengthUnits.computed(text, basis);
    }
}
