package com.nishiyu.enderframelib.core.css;

import java.util.List;
import java.util.function.UnaryOperator;

/**
 * ショートハンドの算出値（{@code getComputedStyle} の {@code margin}・{@code inset-block}・{@code border-inline-start} など）を、ロングハンドの
 * 算出値から組む（CSSOM §6.7.2「ショートハンドの直列化」。M7-3a）。組める形は辺の 1〜4 値（{@code margin}・{@code border-width} ほか）・
 * 始めと終わりの 1〜2 値（{@code margin-inline} ほか）・枠線の辺（{@code border-top}・{@code border-inline-start}）・両端の枠線
 * （{@code border-inline}。両端が同じときだけ）と、宣言の表の文法から読む 2 つの形: 2 値の対（{@code <'a'>{1,2}}・{@code <'a'> <'b'>?}。
 * {@code overflow}・{@code gap}・{@code place-*}。同じなら 1 つ）と、順不同の組（{@code ||}。{@code flex-flow}・{@code columns}・
 * {@code column-rule}・{@code list-style}。文法の順に全部）と、ロングハンド 1 つの別名。M8-4 ③で文法から読む形を足した。それ以外のショートハンドは null（読み手は空の
 * 文字列を返す）。
 */
public final class ComputedShorthands {
    private ComputedShorthands() {}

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
            if (!l.equals(r)) return t + " " + r + " " + b + " " + l;
            if (!b.equals(t)) return t + " " + r + " " + b;
            return r.equals(t) ? t : t + " " + r;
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
            String w = longhand.apply(subs.get(0)), s = longhand.apply(subs.get(1)), c = longhand.apply(subs.get(2));
            return w.isEmpty() || s.isEmpty() || c.isEmpty() ? "" : w + " " + s + " " + c;
        }
        ValueGrammar.Node root = p.grammar() != null ? p.grammar().root() : null;
        if (subs.size() == 2 && root != null && pair(root)) {
            String a = longhand.apply(subs.get(0)), b = longhand.apply(subs.get(1));
            if (a.isEmpty() || b.isEmpty()) return "";
            return a.equals(b) ? a : a + " " + b;
        }
        if (root instanceof ValueGrammar.AnyOrder any && any.items().size() == subs.size()) {
            StringBuilder out = new StringBuilder();
            for (ValueGrammar.Node item : any.items()) {
                if (!(item instanceof ValueGrammar.TypeRef t) || !t.property() || !subs.contains(t.name())) return null;
                String v = longhand.apply(t.name());
                if (v.isEmpty()) return "";
                if (!out.isEmpty()) out.append(' ');
                out.append(v);
            }
            return out.toString();
        }
        return null;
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
