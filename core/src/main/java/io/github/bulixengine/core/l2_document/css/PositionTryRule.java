package io.github.bulixengine.core.l2_document.css;

import io.github.bulixengine.core.l2_document.css.model.PositionAnchor;
import io.github.bulixengine.core.l2_document.css.model.PositionArea;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * {@code @position-try <dashed-ident> { ... }} 1 件分の宣言群（CSS Anchor Positioning 1 §5.1）。宣言はロングハンドのプロパティ名（小文字。
 * 論理の名前は当てる要素の向きで物理へ写すのでそのまま）の不変の表 {@link #declarations} と、規則を読んだときに 1 回だけ型にした
 * {@link #typed}（BX-326 ④。以前はレイアウトが当てるたびに名前と値の文字列を読み直していた）を持つ。
 */
public final class PositionTryRule {
    /** inset・margin の辺（物理）。値は {@code LogicalBox} の辺の番号と同じ。 */
    public static final int TOP = 0, RIGHT = 1, BOTTOM = 2, LEFT = 3;
    /** inset・margin の辺（要素の書字方向の論理）。 */
    public static final int BLOCK_START = 4, INLINE_END = 5, BLOCK_END = 6, INLINE_START = 7;
    /** 寸法の向き（物理の幅・高さ、要素の書字方向の論理のインライン・ブロック）。 */
    public static final int WIDTH = 0, HEIGHT = 1, INLINE_SIZE = 2, BLOCK_SIZE = 3;

    /** 宣言の行き先。 */
    public enum Target { INSET, MARGIN, SIZE, MIN_SIZE, MAX_SIZE, POSITION_ANCHOR, POSITION_AREA }

    /** 型にした値。 */
    public sealed interface Value permits Keyword, Length, Anchor, Area, Name { }

    /** 語の値（{@code min-content} などの内在の寸法は {@link #INTRINSIC}）。 */
    public enum Keyword implements Value { AUTO, NONE, INTRINSIC }

    /** 長さ・割合・式。 */
    public record Length(LengthResolver.CompiledLength length) implements Value { }

    /** {@code anchor()}・{@code anchor-size()}。 */
    public record Anchor(AnchorFunction function) implements Value { }

    /** {@code position-area}。 */
    public record Area(PositionArea area) implements Value { }

    /** {@code position-anchor}。 */
    public record Name(PositionAnchor anchor) implements Value { }

    /**
     * 型にした宣言 1 つ。
     *
     * @param target 行き先
     * @param slot   辺（{@link #TOP}〜{@link #INLINE_START}）か寸法の向き（{@link #WIDTH}〜{@link #BLOCK_SIZE}）
     * @param value  値
     */
    public record Declaration(Target target, int slot, Value value) { }

    private final String name;
    private final Map<String, String> declarations;
    private final List<Declaration> typed;
    private final int marks;

    public PositionTryRule(String name, Map<String, String> declarations) {
        this.name = name;
        // 宣言の順に当てる（後の宣言が勝つ）ので、順を保つ
        this.declarations = declarations == null ? Map.of() : java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(declarations));
        List<Declaration> out = new ArrayList<>(this.declarations.size());
        int marks = 0;
        for (Map.Entry<String, String> e : this.declarations.entrySet()) {
            marks |= NamedRules.referencesOf(e.getValue()) & NamedRules.VARIABLE; // 色を取る宣言は無い
            Declaration d = declaration(e.getKey(), e.getValue());
            if (d == null) continue;
            out.add(d);
            marks |= NamedRules.unitsOf(e.getValue());
        }
        this.typed = List.copyOf(out);
        this.marks = marks;
    }

    /** {@code --} で始まる識別子（大文字と小文字を区別する）。 */
    public String name() {
        return name;
    }

    /** 展開済みの宣言（{@code top}・{@code margin-top}・{@code inline-size}・{@code position-area} など）。 */
    public Map<String, String> declarations() {
        return declarations;
    }

    /** 型にした宣言（宣言の順。揃え〔{@code align-self} など〕は配置に使わないので含めない）。 */
    public List<Declaration> typed() {
        return typed;
    }

    /** 宣言が持つ、名指した要素の値で解くものの印（{@link NamedRules#UNITS} ほか。0 なら {@link #typed} がそのまま算出値）。 */
    int marks() {
        return marks;
    }

    /** 名指した要素 {@code element} の値で解いた規則（要素の算出の段が作る。{@link NamedRules}）。 */
    PositionTryRule computed(NamedRules element) {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        // var() のショートハンドは、置き換えて初めて分けられる（解けない値は unset で、辺の値にならず捨てられる）
        declarations.forEach((property, text) -> CssParser.CssRuleParser.putPositionTryDecl(property,
                ParsedValue.parse(element.value(property, text, true)), out));
        return new PositionTryRule(name, out);
    }

    private static Declaration declaration(String prop, String raw) {
        if (raw == null) return null;
        String v = raw.trim();
        switch (prop) {
            case "position-anchor": {
                PositionAnchor a = PositionAnchor.parse(v);
                return a == null ? null : new Declaration(Target.POSITION_ANCHOR, 0, new Name(a));
            }
            case "position-area": {
                PositionArea a = PositionArea.parse(v);
                return a == null ? null : new Declaration(Target.POSITION_AREA, 0, new Area(a));
            }
            default:
                break;
        }
        int edge = edge(prop.startsWith("margin-") ? prop.substring(7) : prop.startsWith("inset-") ? prop.substring(6) : prop);
        if (edge >= 0 && (prop.startsWith("margin-") || prop.startsWith("inset-") || edge < BLOCK_START)) {
            return new Declaration(prop.startsWith("margin-") ? Target.MARGIN : Target.INSET, edge, value(v));
        }
        Target t = prop.startsWith("min-") ? Target.MIN_SIZE : prop.startsWith("max-") ? Target.MAX_SIZE : Target.SIZE;
        int dim = switch (t == Target.SIZE ? prop : prop.substring(4)) {
            case "width" -> WIDTH;
            case "height" -> HEIGHT;
            case "inline-size" -> INLINE_SIZE;
            case "block-size" -> BLOCK_SIZE;
            default -> -1;
        };
        return dim < 0 ? null : new Declaration(t, dim, value(v));
    }

    private static int edge(String side) {
        return switch (side) {
            case "top" -> TOP;
            case "right" -> RIGHT;
            case "bottom" -> BOTTOM;
            case "left" -> LEFT;
            case "block-start" -> BLOCK_START;
            case "block-end" -> BLOCK_END;
            case "inline-start" -> INLINE_START;
            case "inline-end" -> INLINE_END;
            default -> -1;
        };
    }

    private static Value value(String v) {
        String lower = v.toLowerCase(Locale.ROOT);
        switch (lower) {
            case "auto": return Keyword.AUTO;
            case "none": return Keyword.NONE;
            case "min-content", "max-content", "fit-content", "stretch", "-webkit-fill-available": return Keyword.INTRINSIC;
            default: break;
        }
        if (lower.startsWith("fit-content(")) return Keyword.INTRINSIC;
        AnchorFunction f = AnchorFunction.parse(v);
        if (f != null) return new Anchor(f);
        return new Length(LengthResolver.compile(v));
    }

    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof PositionTryRule r && r.name.equals(name)
                && List.copyOf(r.declarations.entrySet()).equals(List.copyOf(declarations.entrySet()));
    }

    @Override
    public int hashCode() {
        return name.hashCode() * 31 + declarations.hashCode();
    }

    @Override
    public String toString() {
        return "PositionTryRule[" + name + " " + declarations + "]";
    }
}
