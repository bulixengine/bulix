package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.stylesheet.named_definitions.CustomPropertyRegistration;
import io.github.bulixengine.core.l2_document.css.stylesheet.declaration_block.DeclarationMemo;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.css.computed_style.Shorthands;
import io.github.bulixengine.core.l2_document.css.computed_style.SpecifiedValue;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleTable;
import io.github.bulixengine.core.l2_document.css.computed_style.ValueComputer;
import io.github.bulixengine.core.l2_document.css.style_derivation.VarResolver;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssNames;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssPropertyIndex;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitText;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.ViewportUnits;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * 1 つの要素の {@code var()} の置き換えと、登録したカスタムプロパティ（{@code @property}）の算出値（CSS Properties and Values 1 §2.4・§3.1）。
 * 参照先は要素自身（親から継いだ分を含む。{@code :root} の変数もカスケードと継承で届く）→ 埋め込み側の環境変数（{@code --name} を {@code name}
 * で引く）の順。登録した値は、構文に合うかを確かめて算出値（長さは px）にする。合わなければ算出時に無効で、継承するなら親の算出値、しなければ初期値。
 *
 * <p>長さの基準は、要素の基準を決める宣言（{@link #DECIDING}。字の大きさ・書体・行の高さ・書字方向）だけを先に算出して決める（BX-399B・不具合 45。
 * 以前は値を解く前に見積もり、{@code font-size} が {@code var()} なら親の字、行の高さは {@code normal}、書体は無し、向きは横書きとして解いた）。
 * その宣言が、字に依る単位を持つ登録した値を引けば循環で、宣言も変数も無効（同 §3.1）。基準は、単位のある登録した値を引いたときだけ求める。</p>
 */
final class ElementVariables {
    /** 単位の基準を決めるプロパティ（{@code font} は {@code var()} を含んで展開を待つ短縮形）。 */
    private static final int[] DECIDING = {CssPropertyIndex.WRITING_MODE, CssPropertyIndex.FONT_SIZE, CssPropertyIndex.FONT_FAMILY, CssPropertyIndex.FONT_STYLE,
            CssPropertyIndex.FONT_WEIGHT, CssPropertyIndex.FONT_STRETCH, CssPropertyIndex.LINE_HEIGHT, PropertyIds.of("font")};

    private final StyleTable raw;
    private final StyleSheet sheet;
    private final ValueComputer.Context ctx;
    private final VarResolver vars;
    /** 循環で無効になった変数（登録した値が少ない要素では作らない）。 */
    private Set<String> cyclic = Set.of();
    private UnitBasis basis;
    /** 基準を決める宣言を解いている間。 */
    private boolean deciding;
    private boolean viewport;

    /**
     * @param raw カスケードの結果（{@code var()} の参照先）
     * @param ctx 要素の値を解く文脈（親・根・ビューポート・コンテナ・書体）
     */
    ElementVariables(StyleTable raw, StyleSheet sheet, Map<String, String> env, ValueComputer.Context ctx) {
        this.raw = raw;
        this.sheet = sheet;
        this.ctx = ctx;
        this.vars = VarResolver.of(raw, env, this::finish);
    }

    /** 使った登録した値のどれかがビューポート基準か（算出で px になり、値からは分からない。BX-369）。 */
    boolean viewport() {
        return viewport;
    }

    /** 変数 {@code name} が登録されているか。 */
    boolean registered(String name) {
        return registration(name) != null;
    }

    /** 添字 {@code id} の宣言 {@code declared} の {@code var()} を置き換えた値（算出時に無効なら {@code unset}）。中の名前は、宣言を書いた CSS から数える。 */
    SpecifiedValue substitute(int id, SpecifiedValue declared) {
        boolean outer = deciding;
        deciding = decides(id);
        try {
            String resolved = vars.substitute(declared.text), base = declared.base();
            if (base != null) resolved = CssNames.rebase(base, resolved);
            return resolved == null ? SpecifiedValue.of(id, "unset")
                    : sheet != null ? sheet.declarationMemo.substituted(id, resolved) : DeclarationMemo.substitute(id, resolved);
        } finally {
            deciding = outer;
        }
    }

    /** 添字を持たない宣言の {@code var()} を置き換えた値（算出時に無効なら null）。 */
    String substitute(String text) {
        return vars.substitute(text);
    }

    /** カスタムプロパティ {@code name} の算出値。循環・未定義なら null。 */
    String custom(String name) {
        return vars.resolveCustomProperty(name);
    }

    private CustomPropertyRegistration registration(String name) {
        return sheet == null ? null : sheet.registeredProperties.get(name);
    }

    /** 参照を解いた値 {@code resolved}（null は無効）の、変数 {@code name} の算出値。 */
    private String finish(String name, String resolved) {
        CustomPropertyRegistration registration = registration(name);
        if (registration == null) return resolved;
        if (resolved != null) {
            UnitBasis units = null;
            if (UnitText.hasAbsolutizableUnit(resolved)) {
                viewport |= ViewportUnits.inValue(resolved);
                if (deciding && usesFont(resolved)) {
                    if (cyclic.isEmpty()) cyclic = new HashSet<>(4);
                    cyclic.add(name);
                    return null;
                }
                units = basis();
            }
            String computed = cyclic.contains(name) ? null : registration.compute(resolved, units);
            if (computed != null) return computed;
        }
        String fallback = registration.inherits() && ctx.parent() != null ? ctx.parent().cssProperty(name) : null;
        return fallback != null ? fallback : registration.initialValue();
    }

    /** 要素の単位の基準。基準を決める宣言を解いている間は、その宣言が使える分（書字方向と、要素の外の値）だけ。 */
    private UnitBasis basis() {
        if (basis != null) return basis;
        if (deciding) return basisOf(1);
        return basis = basisOf(DECIDING.length);
    }

    /** {@link #DECIDING} の初めの {@code count} 個の宣言を算出した基準。 */
    private UnitBasis basisOf(int count) {
        StyleTable t = new StyleTable();
        for (int i = 0; i < count; i++) {
            int id = DECIDING[i];
            SpecifiedValue v = raw.value(id);
            if (v == null) continue;
            t.put(id, v);
            if (v.hasVar) t.put(id, substitute(id, v));
        }
        Shorthands.expandPending(t, sheet != null ? sheet.declarationMemo : null);
        ValueComputer.compute(t, ctx);
        return ValueComputer.basisOf(t, ctx);
    }

    private static boolean decides(int id) {
        for (int d : DECIDING) if (d == id) return true;
        return false;
    }

    /** 値が要素の字に依る単位（{@code em}・{@code ch}・{@code lh} ほか）を使うか。 */
    private static boolean usesFont(String value) {
        boolean[] font = {false};
        UnitText.eachUnit(value, u -> font[0] |= u.basis == CssUnits.Basis.FONT);
        return font[0];
    }
}
