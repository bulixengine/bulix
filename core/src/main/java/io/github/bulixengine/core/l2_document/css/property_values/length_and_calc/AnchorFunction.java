package io.github.bulixengine.core.l2_document.css.property_values.length_and_calc;

import io.github.bulixengine.core.l1_base.primitives.css_units.CssUnits;

import java.util.Locale;

/**
 * {@code anchor()}・{@code anchor-size()} の値（BX-326 ④。CSS Anchor Positioning 1 §2.2・§2.3）。式の表（{@link CssExprs}）と
 * {@code @position-try} の宣言（{@code PositionTryRule}）が読んだときに 1 回だけ作る（以前はレイアウトが置くたびに式の文字列を分け直し、
 * 反転のたびに文字列を書き換えていた）。
 */
public sealed interface AnchorFunction permits AnchorFunction.Edge, AnchorFunction.Size {
    /** アンカーの名前（{@code --} で始まる。省けば null で、{@code position-anchor} か暗黙のアンカー）。 */
    String name();

    /** アンカーが見つからないときの値（無ければ null）。 */
    LengthResolver.CompiledLength fallback();

    /** {@code anchor()} の辺の語。 */
    enum Side { LEFT, RIGHT, TOP, BOTTOM, START, END, SELF_START, SELF_END, INSIDE, OUTSIDE, CENTER, PERCENT }

    /** {@code anchor-size()} の寸法の語。 */
    enum Axis { WIDTH, HEIGHT, INLINE, BLOCK, SELF_INLINE, SELF_BLOCK }

    /** {@code anchor(<name>? <side>, <fallback>?)}（{@code percent} は {@link Side#PERCENT} のときの割合）。 */
    record Edge(String name, Side side, float percent, LengthResolver.CompiledLength fallback) implements AnchorFunction { }

    /** {@code anchor-size(<name>? <size>?, <fallback>?)}（{@code axis} は省けば null: 使うプロパティの軸）。 */
    record Size(String name, Axis axis, LengthResolver.CompiledLength fallback) implements AnchorFunction { }

    /** 式の原文 {@code raw} が {@code anchor()} か {@code anchor-size()} だけなら、その値（それ以外は null）。 */
    static AnchorFunction parse(String raw) {
        if (raw == null) return null;
        String v = raw.trim();
        String lower = v.toLowerCase(Locale.ROOT);
        boolean size = lower.startsWith("anchor-size(");
        if (!size && !lower.startsWith("anchor(")) return null;
        int open = v.indexOf('('), close = v.lastIndexOf(')');
        if (close != v.length() - 1) return null;
        String args = v.substring(open + 1, close);
        int comma = topLevelComma(args);
        String head = comma < 0 ? args : args.substring(0, comma);
        LengthResolver.CompiledLength fallback = null;
        if (comma >= 0) {
            String fb = args.substring(comma + 1).trim();
            if (!fb.isEmpty() && parse(fb) == null) fallback = LengthResolver.compile(fb);
        }
        String name = null, arg = null;
        for (String part : head.trim().split("\\s+")) {
            if (part.isEmpty()) continue;
            if (part.startsWith("--")) name = part;
            else if (arg == null) arg = part.toLowerCase(Locale.ROOT);
        }
        if (size) return new Size(name, arg == null ? null : axis(arg), fallback);
        if (arg == null) return null;
        Side side = side(arg);
        if (side != null) return new Edge(name, side, 0, fallback);
        float percent = (float) CssUnits.percent(arg);
        return Float.isNaN(percent) ? null : new Edge(name, Side.PERCENT, percent, fallback);
    }

    private static int topLevelComma(String s) {
        int depth = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '(') depth++;
            else if (c == ')' && depth > 0) depth--;
            else if (c == ',' && depth == 0) return i;
        }
        return -1;
    }

    private static Side side(String w) {
        return switch (w) {
            case "left" -> Side.LEFT;
            case "right" -> Side.RIGHT;
            case "top" -> Side.TOP;
            case "bottom" -> Side.BOTTOM;
            case "start" -> Side.START;
            case "end" -> Side.END;
            case "self-start" -> Side.SELF_START;
            case "self-end" -> Side.SELF_END;
            case "inside" -> Side.INSIDE;
            case "outside" -> Side.OUTSIDE;
            case "center" -> Side.CENTER;
            default -> null;
        };
    }

    private static Axis axis(String w) {
        return switch (w) {
            case "width" -> Axis.WIDTH;
            case "height" -> Axis.HEIGHT;
            case "inline" -> Axis.INLINE;
            case "block" -> Axis.BLOCK;
            case "self-inline" -> Axis.SELF_INLINE;
            case "self-block" -> Axis.SELF_BLOCK;
            default -> null;
        };
    }
}
