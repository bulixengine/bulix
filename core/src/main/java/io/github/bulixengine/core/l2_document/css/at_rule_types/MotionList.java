package io.github.bulixengine.core.l2_document.css.at_rule_types;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssNumbers;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.ComponentValue;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Token;
import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax.Type;
import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;
import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssMath;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Easings;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthResolver;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;

/**
 * {@code transition-*}・{@code animation-*} のロングハンド 1 つの値: カンマで並べた項目を、宣言の値を作るときに 1 回だけ読んだ不変の列
 * （BX-323B の 2）。項目の型はプロパティごとの読み手（{@link #times} ほか）が決め、短い列は繰り返す（CSS Transitions 1 §2・CSS Animations 1 §3）。
 *
 * <p>何が壊れていたか: 以前は一括指定と各ロングハンドを文字列のまま持ち、再スタイル・曲線の始動・描く項目の組み立てがそれぞれフレームごとに
 * 字句を読み直した。一括指定をロングハンドへ展開しないので、後に書いた {@code transition: none} が先の {@code transition-duration} を消さず、
 * カンマで並べた {@code animation-name} はどのアニメーションも動かさなかった。</p>
 */
public final class MotionList {
    private final String text;
    private final Object[] items;

    private MotionList(String text, Object[] items) {
        this.text = text;
        this.items = items;
    }

    // ---- 読む（宣言の表の typed が挙げる口） ----

    /** 時間の列（ミリ秒。{@code auto} は 0）。 */
    public static MotionList times(String value) {
        return times(value, null);
    }

    public static MotionList times(String value, List<ComponentValue> values) {
        return read(value, values, MotionList::milliseconds);
    }

    /** 緩急の列。 */
    public static MotionList easings(String value) {
        return easings(value, null);
    }

    public static MotionList easings(String value, List<ComponentValue> values) {
        return read(value, values, Easings::of);
    }

    /** {@code transition-property} の列（カスタムプロパティのほかは小文字。{@code all}・{@code none} は語のまま）。 */
    public static MotionList properties(String value) {
        return properties(value, null);
    }

    public static MotionList properties(String value, List<ComponentValue> values) {
        return read(value, values, item -> {
            Token t = CssSyntax.soleToken(item);
            if (t == null || t.type() != Type.IDENT) return null;
            return t.value().startsWith("--") ? t.value() : t.value().toLowerCase(Locale.ROOT);
        });
    }

    /** {@code animation-name} の列（{@code none} は {@link Name#NONE}。文字列の {@code "none"} は名前）。 */
    public static MotionList names(String value) {
        return names(value, null);
    }

    public static MotionList names(String value, List<ComponentValue> values) {
        return read(value, values, item -> {
            Token t = CssSyntax.soleToken(item);
            if (t == null || t.type() != Type.IDENT && t.type() != Type.STRING) return null;
            return t.isIdent("none") ? Name.NONE : new Name(t.value(), CssSyntax.serialize(item), null);
        });
    }

    /** {@code animation-iteration-count} の列（{@code infinite} は正の無限大）。 */
    public static MotionList counts(String value) {
        return counts(value, null);
    }

    public static MotionList counts(String value, List<ComponentValue> values) {
        return read(value, values, item -> {
            if ("infinite".equals(CssSyntax.soleIdent(item))) return Float.POSITIVE_INFINITY;
            LengthResolver.Quantity q = quantity(item);
            return q != null && q.dimension() == LengthResolver.Dimension.NUMBER ? (Float) (float) Math.max(0, q.value()) : null;
        });
    }

    /** {@code animation-direction} の列。 */
    public static MotionList directions(String value) {
        return directions(value, null);
    }

    public static MotionList directions(String value, List<ComponentValue> values) {
        return read(value, values, item -> AnimationSpec.Direction.fromCss(CssSyntax.soleIdent(item)));
    }

    /** {@code animation-fill-mode} の列。 */
    public static MotionList fills(String value) {
        return fills(value, null);
    }

    public static MotionList fills(String value, List<ComponentValue> values) {
        return read(value, values, item -> AnimationSpec.FillMode.fromCss(CssSyntax.soleIdent(item)));
    }

    /** {@code animation-play-state} の列（止めているか）。 */
    public static MotionList playStates(String value) {
        return playStates(value, null);
    }

    public static MotionList playStates(String value, List<ComponentValue> values) {
        return read(value, values, item -> "paused".equals(CssSyntax.soleIdent(item)));
    }

    /** {@code animation-name} の 1 項目。{@code rule} は要素の値で解いた {@code @keyframes}（{@code NamedRules}。解くものが無ければ null）。 */
    private record Name(String value, String css, Keyframes rule) {
        static final Name NONE = new Name(null, "none", null);
    }

    /** 値 {@code value}（{@code values} は読んだ値。null なら字句から読む）の項目を {@code item} で読む。null・読めない項目のある値は null。 */
    private static MotionList read(String value, List<ComponentValue> values, Function<List<ComponentValue>, Object> item) {
        if (value == null) return null;
        List<Object> items = new ArrayList<>(2);
        StringBuilder text = new StringBuilder();
        for (List<ComponentValue> part : CssSyntax.split(CssSyntax.valuesOf(value, values), Type.COMMA)) {
            Object o = item.apply(CssSyntax.trim(part));
            if (o == null) return null;
            text.append(items.isEmpty() ? "" : ", ").append(css(o));
            items.add(o);
        }
        return items.isEmpty() ? null : new MotionList(text.toString(), items.toArray());
    }

    private static Integer milliseconds(List<ComponentValue> item) {
        if ("auto".equals(CssSyntax.soleIdent(item))) return 0;
        LengthResolver.Quantity q = quantity(item);
        return q != null && q.dimension() == LengthResolver.Dimension.TIME ? (Integer) (int) Math.round(q.value() * 1000.0) : null;
    }

    /** 数・単位つきの数・数式 1 つの量。字の大きさなどの文脈は時間と数に現れない（{@link Easings} と同じ既定で解く）。 */
    private static LengthResolver.Quantity quantity(List<ComponentValue> item) {
        if (item.size() != 1) return null;
        if (item.getFirst() instanceof CssSyntax.Function f) return CssMath.evaluate(f, CssMath.Env.PERCENT_AS_IS);
        Token t = CssSyntax.tokenOf(item.getFirst());
        if (t == null) return null;
        if (t.type() == Type.NUMBER) return new LengthResolver.Quantity(t.number(), LengthResolver.Dimension.NUMBER);
        double seconds = t.type() == Type.DIMENSION ? CssUnits.seconds(t.number(), t.unit()) : Double.NaN;
        return Double.isNaN(seconds) ? null : new LengthResolver.Quantity(seconds, LengthResolver.Dimension.TIME);
    }

    // ---- 項目（値が null なら初期値。短い列は繰り返す） ----

    public int size() {
        return items.length;
    }

    private static Object at(MotionList l, int i) {
        return l == null ? null : l.items[i % l.items.length];
    }

    public static int milliseconds(MotionList l, int i) {
        return at(l, i) instanceof Integer ms ? ms : 0;
    }

    public static EasingFunction easing(MotionList l, int i) {
        return at(l, i) instanceof EasingFunction e ? e : EasingFunction.EASE;
    }

    public static String property(MotionList l, int i) {
        return at(l, i) instanceof String s ? s : "all";
    }

    /** {@code @keyframes} の名前。{@code none} は null。 */
    public static String name(MotionList l, int i) {
        return at(l, i) instanceof Name n ? n.value : null;
    }

    /** 名前の列に、名前ごとの規則 {@code rules}（付けない名前は null）を付けた列。 */
    public MotionList withRules(Function<String, Keyframes> rules) {
        Object[] with = items.clone();
        for (int i = 0; i < with.length; i++) {
            if (with[i] instanceof Name n && n.value != null) with[i] = new Name(n.value, n.css, rules.apply(n.value));
        }
        return new MotionList(text, with);
    }

    /** 名前の列 {@code names} の名前 {@code name} に付いた、要素の値で解いた規則（付いていなければ null: 文書の規則がそのまま算出値）。 */
    public static Keyframes rule(MotionList names, String name) {
        for (Object item : names.items) if (item instanceof Name n && name.equals(n.value)) return n.rule;
        return null;
    }

    /** {@code animation-name} の列が {@code keyframes} のどれかを挙げるか。 */
    public boolean namesAny(Set<String> keyframes) {
        for (Object item : items) if (item instanceof Name n && n.value != null && keyframes.contains(n.value)) return true;
        return false;
    }

    public static float count(MotionList l, int i) {
        return at(l, i) instanceof Float f ? f : 1f;
    }

    public static AnimationSpec.Direction direction(MotionList l, int i) {
        return at(l, i) instanceof AnimationSpec.Direction d ? d : AnimationSpec.Direction.NORMAL;
    }

    public static AnimationSpec.FillMode fill(MotionList l, int i) {
        return at(l, i) instanceof AnimationSpec.FillMode f ? f : AnimationSpec.FillMode.NONE;
    }

    public static boolean paused(MotionList l, int i) {
        return Boolean.TRUE.equals(at(l, i));
    }

    // ---- 字句 ----

    private static String css(Object item) {
        if (item instanceof Integer ms) return java.math.BigDecimal.valueOf(ms, 3).stripTrailingZeros().toPlainString() + "s";
        if (item instanceof EasingFunction e) return e.text();
        if (item instanceof Name n) return n.css;
        if (item instanceof Float f) return Float.isInfinite(f) ? "infinite" : CssNumbers.trimmed(f, 4);
        if (item instanceof Boolean paused) return paused ? "paused" : "running";
        return item instanceof Enum<?> word ? word.name().toLowerCase(Locale.ROOT).replace('_', '-') : item.toString();
    }

    /** 算出値の書き方（時間は秒、緩急と語は正準の書き方）。 */
    public String cssText() {
        return text;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof MotionList l) || !text.equals(l.text)) return false;
        for (int i = 0; i < items.length; i++) { // 字句が同じでも、付いた規則の値は要素ごとに違う
            if (items[i] instanceof Name n && !java.util.Objects.equals(n.rule, ((Name) l.items[i]).rule)) return false;
        }
        return true;
    }

    @Override
    public int hashCode() {
        return text.hashCode();
    }

    @Override
    public String toString() {
        return text;
    }
}
