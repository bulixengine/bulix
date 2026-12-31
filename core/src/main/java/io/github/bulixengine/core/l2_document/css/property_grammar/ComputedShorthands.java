package io.github.bulixengine.core.l2_document.css.property_grammar;

import io.github.bulixengine.core.l2_document.css.css_syntax.CssSyntax;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * ショートハンドの算出値（{@code getComputedStyle} の {@code margin}・{@code inset-block}・{@code border-inline-start} など）を、ロングハンドの
 * 算出値から組む（CSSOM §6.7.2「ショートハンドの直列化」。BX-318A）。組める形:
 * <ul>
 *   <li>辺の 1〜4 値（{@code margin}・{@code border-width} ほか）と角の 1〜4 値の横と縦（{@code border-radius}。縦が横と同じなら省く）</li>
 *   <li>始めと終わりの 1〜2 値（{@code margin-inline} ほか）・枠線の辺（{@code border-top}・{@code border-inline-start}）・両端の枠線
 *       （{@code border-inline}。両端が同じときだけ）</li>
 *   <li>宣言の表の文法から読む形: 2 値の対（{@code <'a'>{1,2}}・{@code <'a'> <'b'>?}。{@code overflow}・{@code gap}・{@code place-*}。同じなら
 *       1 つ）と、順不同の組（{@code ||}。{@code flex-flow}・{@code columns}・{@code column-rule}・{@code outline}・{@code list-style}。文法の
 *       順に、初期値の成分を省く〔CSSOM の最も短い直列化。全部が初期値なら最初の成分〕）</li>
 *   <li>{@code flex}（係数 2 つと basis の 3 値）・{@code position-try}（{@code normal} の順は省く）・層の並び（{@code mask}・
 *       {@code background}。層ごとに初期値の成分を省く）・ロングハンド 1 つの別名</li>
 * </ul>
 * BX-325 ③で文法から読む形と残りの形（{@code font}・{@code grid}・{@code border}・{@code border-image}・{@code container} ほか。
 * {@link ComputedShorthandForms}）を足し、算出値を組まないショートハンドは無くなった（{@code ComputedShorthandsTest} が見張る）。
 * ショートハンドで書けない組み合わせ（{@code font-variant: all-small-caps}・辺ごとに違う {@code border} ほか）は空の文字列。
 */
public final class ComputedShorthands {
    private ComputedShorthands() {}

    private static final List<String> FLEX = List.of("flex-grow", "flex-shrink", "flex-basis");
    private static final List<String> POSITION_TRY = List.of("position-try-order", "position-try-fallbacks");

    /**
     * ショートハンド {@code name} の算出値。{@code longhand} はロングハンドの算出値を読む関数。組めない形・ロングハンドのどれかが空なら
     * 空の文字列、ショートハンドでないか組まない形なら null。
     */
    public static String value(String name, UnaryOperator<String> longhand) {
        PropertyRegistry.Property p = PropertyRegistry.get(name);
        if (p == null || !p.isShorthand() || p.expander() == null) return null;
        List<String> subs = p.longhands();
        // ロングハンド 1 つだけの別名（grid-row-gap・-webkit-mask-image ほか）はロングハンドの値
        if (subs.size() == 1) return longhand.apply(subs.getFirst());
        if (subs.size() == 4 && sides(subs)) {
            String t = longhand.apply(subs.get(0)), r = longhand.apply(subs.get(1));
            String b = longhand.apply(subs.get(2)), l = longhand.apply(subs.get(3));
            if (t.isEmpty() || r.isEmpty() || b.isEmpty() || l.isEmpty()) return "";
            return fourValues(t, r, b, l);
        }
        if (subs.size() == 4 && subs.getFirst().endsWith("-radius")) return radius(subs, longhand);
        if (subs.equals(FLEX)) return joinAll(subs, longhand);
        if (subs.equals(POSITION_TRY)) {
            String order = longhand.apply(subs.get(0)), fallbacks = longhand.apply(subs.get(1));
            if (order.isEmpty() || fallbacks.isEmpty()) return "";
            return order.equalsIgnoreCase("normal") ? fallbacks : order + " " + fallbacks;
        }
        if (subs.contains(LayerShorthands.MASK.image())) return ComputedShorthandForms.layers(LayerShorthands.MASK, longhand);
        if (subs.contains(LayerShorthands.BACKGROUND.image())) return ComputedShorthandForms.layers(LayerShorthands.BACKGROUND, longhand);
        switch (name) {
            case "border" -> { return ComputedShorthandForms.border(longhand); }
            case "border-image", "-webkit-border-image" -> { return ComputedShorthandForms.borderImage(longhand); }
            case "font" -> { return ComputedShorthandForms.font(longhand); }
            case "grid-template" -> { return ComputedShorthandForms.gridTemplate(longhand); }
            case "grid" -> { return ComputedShorthandForms.grid(longhand); }
            case "transition" -> { return MotionShorthands.TRANSITION.css(longhand); }
            case "animation" -> { return MotionShorthands.ANIMATION.css(longhand); }
            case "container" -> { return ComputedShorthandForms.container(longhand); }
            case "white-space" -> { return ComputedShorthandForms.whiteSpace(longhand); }
            default -> { }
        }
        if (subs.size() == 2 && subs.get(0).contains("-start") && subs.get(1).contains("-end")) {
            boolean nested = PropertyRegistry.get(subs.get(0)).isShorthand(); // border-inline は辺のショートハンドが同じときだけ
            String a = nested ? value(subs.get(0), longhand) : longhand.apply(subs.get(0));
            String b = nested ? value(subs.get(1), longhand) : longhand.apply(subs.get(1));
            if (a == null || b == null || a.isEmpty() || b.isEmpty()) return "";
            return a.equals(b) ? a : nested ? "" : a + " " + b;
        }
        if (subs.size() == 3 && name.startsWith("border-") && subs.get(0).endsWith("-width") && subs.get(1).endsWith("-style")
                && subs.get(2).endsWith("-color")) {
            return joinAll(subs, longhand);
        }
        ValueGrammar.Node root = p.grammar() != null ? p.grammar().root() : null;
        if (subs.size() == 2 && root != null && pair(root)) {
            String a = longhand.apply(subs.get(0)), b = longhand.apply(subs.get(1));
            if (a.isEmpty() || b.isEmpty()) return "";
            return a.equals(b) ? a : a + " " + b;
        }
        if (root instanceof ValueGrammar.AnyOrder any && any.items().size() == subs.size()) return anyOrder(any, subs, longhand);
        return null;
    }

    /** 辺・角の 4 値を、後ろから省ける値を省いて（左 = 右・下 = 上・右 = 上の順）並べる。 */
    private static String fourValues(String t, String r, String b, String l) {
        if (!l.equals(r)) return t + " " + r + " " + b + " " + l;
        if (!b.equals(t)) return t + " " + r + " " + b;
        return r.equals(t) ? t : t + " " + r;
    }

    /** ロングハンドを全て空白で並べる（どれかが空なら空）。 */
    private static String joinAll(List<String> subs, UnaryOperator<String> longhand) {
        StringBuilder out = new StringBuilder();
        for (String s : subs) {
            String v = longhand.apply(s);
            if (v.isEmpty()) return "";
            if (!out.isEmpty()) out.append(' ');
            out.append(v);
        }
        return out.toString();
    }

    /** {@code border-radius}: 角（左上・右上・右下・左下）の横の半径の 4 値と、横と違えば {@code / } の後に縦の 4 値（CSS Backgrounds 3 §5.1）。 */
    private static String radius(List<String> corners, UnaryOperator<String> longhand) {
        String[] h = new String[4], v = new String[4];
        for (int i = 0; i < 4; i++) {
            String c = longhand.apply(corners.get(i));
            if (c.isEmpty()) return "";
            List<String> parts = CssSyntax.words(c);
            if (parts.isEmpty() || parts.size() > 2) return "";
            h[i] = parts.getFirst();
            v[i] = parts.getLast();
        }
        String horizontal = fourValues(h[0], h[1], h[2], h[3]), vertical = fourValues(v[0], v[1], v[2], v[3]);
        return horizontal.equals(vertical) ? horizontal : horizontal + " / " + vertical;
    }

    /**
     * 順不同の組（{@code ||}）: 文法の順に、初期値の成分を省いて並べる（全部が初期値なら最初の成分）。CSSOM の最も短い直列化
     * （{@code column-rule: 0px none red} は {@code 0px rgb(255, 0, 0)}、{@code columns: 10px auto} は {@code 10px}）。項がロングハンドの
     * 参照でなければ（{@code -webkit-text-stroke: <line-width> || <color>}）項の順のロングハンド。
     */
    private static String anyOrder(ValueGrammar.AnyOrder any, List<String> subs, UnaryOperator<String> longhand) {
        List<String> out = new ArrayList<>(subs.size());
        String first = null;
        for (int i = 0; i < any.items().size(); i++) {
            String sub = any.items().get(i) instanceof ValueGrammar.TypeRef t && t.property() ? t.name() : subs.get(i);
            if (!subs.contains(sub)) return null;
            String v = longhand.apply(sub);
            if (v.isEmpty()) return "";
            if (first == null) first = v;
            if (!ComputedShorthandForms.isInitial(sub, v)) out.add(v);
        }
        return out.isEmpty() ? first : String.join(" ", out);
    }

    /** 2 値の対の文法（{@code <'a'>{1,2}}・{@code [ … ]{1,2}}・{@code <'a'> <'b'>?}）か。2 つ目を省くと 1 つ目と同じ値。 */
    private static boolean pair(ValueGrammar.Node root) {
        if (root instanceof ValueGrammar.Repeat r) return r.min() == 1 && r.max() == 2 && !r.comma();
        return root instanceof ValueGrammar.Seq seq && seq.items().size() == 2
                && seq.items().get(0) instanceof ValueGrammar.TypeRef first && first.property()
                && seq.items().get(1) instanceof ValueGrammar.Repeat opt && opt.min() == 0 && opt.max() == 1
                && opt.item() instanceof ValueGrammar.TypeRef second && second.property();
    }

    /** ロングハンドが上・右・下・左の辺の順か（角の丸みは除く）。 */
    private static boolean sides(List<String> subs) {
        String[] want = {"top", "right", "bottom", "left"};
        for (int i = 0; i < 4; i++) {
            String s = subs.get(i);
            if (s.contains("radius") || !(s.equals(want[i]) || s.contains("-" + want[i]))) return false;
        }
        return true;
    }
}
