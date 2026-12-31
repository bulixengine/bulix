package io.github.bulixengine.core.l3_layout.absolute_position;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.AnchorFunction;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.at_rule_types.PositionTryRule;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.keyword_types.PositionArea;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;

/**
 * アンカー位置指定の入力を、包含ブロックの書字方向の論理の枠へ写す規則（BX-307B・BX-326 ④。CSS Anchor Positioning 1 と CSS Writing Modes 4 §6）。
 * 配置（{@link AnchorPlacement}）は包含ブロックの論理の座標（x は行の左から、y はブロックの始めから）で計算し、候補（{@link AnchorSpec}）の
 * 辺はこの枠の辺、寸法はインラインとブロックの寸法を持つ。型にした値（{@link AnchorFunction}・{@link PositionArea}・{@link PositionTryRule}）を
 * 読むだけで、文字列は読まない（BX-326 ④。旧は {@code anchor()} の文字列を割合の文字列へ書き換えていた）。
 *
 * <ul>
 *   <li>{@code anchor()} の辺の語: 軸の始めからの割合へ。物理の語は包含ブロックの書字方向で、{@code start}・{@code end}・割合はインラインの
 *       軸なら向き（rtl は行の右が始め）で、{@code self-*} は要素自身の向きで、{@code inside}・{@code outside} は inset の辺で決める。</li>
 *   <li>{@code position-area} の語: 論理の枠の x・y の領域へ（縦書きでは物理の横の語がブロックの軸、rtl ではインラインの始めが行の右）。</li>
 *   <li>{@code @position-try} の論理の辺・寸法: 要素の書字方向と向きで物理へ、物理から包含ブロックの論理の枠へ。</li>
 * </ul>
 */
final class AnchorLogical {
    private static final int TOP = LogicalBox.TOP, RIGHT = LogicalBox.RIGHT, BOTTOM = LogicalBox.BOTTOM, LEFT = LogicalBox.LEFT;

    private AnchorLogical() { }

    /**
     * 写しの文脈: 包含ブロックの書字方向 {@code wm} と向き {@code rtl}、要素自身の書字方向 {@code ownWm} と向き {@code ownRtl}。
     */
    record Frame(int wm, boolean rtl, int ownWm, boolean ownRtl) {
        static Frame of(Style st, int wm, boolean rtl) {
            return new Frame(wm, rtl, WritingModes.flowOf(st.inherited.writingMode), st.facts.rtl);
        }
    }

    /** inset か寸法のどれかが {@code anchor()}・{@code anchor-size()} か（向きに依らない「アンカーが関わるか」の問い）。 */
    static boolean anyAnchorFunction(Style st) {
        var b = st.box;
        var x = b.exprs;
        return x.anchor(b.left) != null || x.anchor(b.right) != null || x.anchor(b.top) != null || x.anchor(b.bottom) != null
                || x.anchor(b.width) instanceof AnchorFunction.Size || x.anchor(b.height) instanceof AnchorFunction.Size;
    }

    /** 物理の辺 {@code physical}（{@link LogicalBox#TOP} など）が、書字方向 {@code wm} で指す論理の辺。 */
    static int logicalSide(int wm, int physical) {
        for (int side = 0; side < 4; side++) if (LogicalBox.physicalSide(wm, side) == physical) return side;
        return physical;
    }

    // ---- スタイルの値

    /** スタイルの inset の長さ {@code len}（論理の辺 {@code side}）。 */
    static AnchorSpec.Value inset(Style st, long len, int side, Frame f) {
        if (CssLength.isAutoOrUndeclared(len)) return AnchorSpec.Keyword.AUTO;
        AnchorFunction fn = st.box.exprs.anchor(len);
        if (fn instanceof AnchorFunction.Edge e) return edge(e, side, f);
        return new AnchorSpec.StyleLength(len);
    }

    /** スタイルの寸法の長さ（{@code width}・{@code height}。{@code horizontal} は論理の枠の x の寸法か）。 */
    static AnchorSpec.Value size(Style st, long len, boolean horizontal, Frame f) {
        if (!CssLength.isDeclared(len) || CssLength.isAuto(len)) return AnchorSpec.Keyword.AUTO;
        if (CssLength.isIntrinsicSize(len, st.box.exprs)) return AnchorSpec.Keyword.INTRINSIC;
        AnchorFunction fn = st.box.exprs.anchor(len);
        if (fn instanceof AnchorFunction.Size s) return anchorSize(s, f);
        return new AnchorSpec.StyleLength(len);
    }

    /** スタイルの最小・最大の寸法の長さ（効かない値は none）。 */
    static AnchorSpec.Value limit(Style st, long len, boolean max) {
        boolean ignored = !CssLength.isDeclared(len) || (max ? CssLength.isKeyword(len, CssLength.KW_NONE) : CssLength.isAuto(len))
                || CssLength.isIntrinsicSize(len, st.box.exprs);
        return ignored ? AnchorSpec.Keyword.NONE : new AnchorSpec.StyleLength(len);
    }

    // ---- @position-try の値

    /** 規則の辺 {@code slot}（{@link PositionTryRule#TOP}〜{@link PositionTryRule#INLINE_START}）が指す論理の枠の辺。 */
    static int ruleSide(int slot, Frame f) {
        int phys = switch (slot) {
            case PositionTryRule.BLOCK_START -> LogicalBox.physicalSide(f.ownWm, TOP);
            case PositionTryRule.BLOCK_END -> LogicalBox.physicalSide(f.ownWm, BOTTOM);
            case PositionTryRule.INLINE_START -> LogicalBox.physicalSide(f.ownWm, f.ownRtl ? RIGHT : LEFT);
            case PositionTryRule.INLINE_END -> LogicalBox.physicalSide(f.ownWm, f.ownRtl ? LEFT : RIGHT);
            default -> slot;
        };
        return logicalSide(f.wm, phys);
    }

    /** 規則の寸法の向き {@code slot}（{@link PositionTryRule#WIDTH}〜{@link PositionTryRule#BLOCK_SIZE}）が論理の枠の x の寸法か。 */
    static boolean ruleHorizontal(int slot, Frame f) {
        boolean physicalWidth = switch (slot) {
            case PositionTryRule.INLINE_SIZE -> !WritingModes.isVertical(f.ownWm);
            case PositionTryRule.BLOCK_SIZE -> WritingModes.isVertical(f.ownWm);
            default -> slot == PositionTryRule.WIDTH;
        };
        return physicalWidth != WritingModes.isVertical(f.wm);
    }

    /** 規則の値 {@code v}（inset なら辺 {@code side}、寸法なら -1）。 */
    static AnchorSpec.Value rule(PositionTryRule.Value v, int side, Frame f) {
        if (v instanceof PositionTryRule.Length l) return new AnchorSpec.RuleLength(l.length());
        if (v instanceof PositionTryRule.Anchor a) {
            if (a.function() instanceof AnchorFunction.Edge e && side >= 0) return edge(e, side, f);
            if (a.function() instanceof AnchorFunction.Size s && side < 0) return anchorSize(s, f);
            return AnchorSpec.Keyword.AUTO;
        }
        if (v == PositionTryRule.Keyword.INTRINSIC) return AnchorSpec.Keyword.INTRINSIC;
        return v == PositionTryRule.Keyword.NONE ? AnchorSpec.Keyword.NONE : AnchorSpec.Keyword.AUTO;
    }

    // ---- anchor()・anchor-size()

    /** inset の辺 {@code side} の {@code anchor()}: 軸の始めからの割合へ。 */
    static AnchorSpec.AnchorEdge edge(AnchorFunction.Edge e, int side, Frame f) {
        return new AnchorSpec.AnchorEdge(e.name(), frac(e, side, f), e.fallback());
    }

    private static float frac(AnchorFunction.Edge e, int side, Frame f) {
        boolean inline = side == LEFT || side == RIGHT;
        boolean startSide = side == LEFT || side == TOP;
        boolean reversed = inline && f.rtl; // インラインの軸の始めが行の右
        return switch (e.side()) {
            case LEFT, RIGHT, TOP, BOTTOM -> {
                int phys = switch (e.side()) {
                    case LEFT -> LEFT;
                    case RIGHT -> RIGHT;
                    case TOP -> TOP;
                    default -> BOTTOM;
                };
                int ls = logicalSide(f.wm, phys);
                // 軸の合わない語（仕様では無効）は、旧の読みどおり左・上を始めとして読む
                if ((ls == LEFT || ls == RIGHT) != inline) yield phys == LEFT || phys == TOP ? 0 : 1;
                yield ls == LEFT || ls == TOP ? 0 : 1;
            }
            case START -> reversed ? 1 : 0;
            case END -> reversed ? 0 : 1;
            case SELF_START -> inline && f.ownRtl ? 1 : 0;
            case SELF_END -> inline && f.ownRtl ? 0 : 1;
            case INSIDE -> startSide ? 0 : 1;
            case OUTSIDE -> startSide ? 1 : 0;
            case CENTER -> 0.5f;
            case PERCENT -> reversed ? 1 - e.percent() / 100f : e.percent() / 100f;
        };
    }

    /** {@code anchor-size()}: 寸法の語を論理の枠の軸へ。 */
    static AnchorSpec.AnchorSize anchorSize(AnchorFunction.Size s, Frame f) {
        boolean vertical = WritingModes.isVertical(f.wm);
        boolean crossed = WritingModes.isVertical(f.ownWm) != vertical; // 要素自身の軸が包含ブロックと直交する
        int axis = s.axis() == null ? -1 : switch (s.axis()) {
            case WIDTH -> vertical ? 1 : 0;
            case HEIGHT -> vertical ? 0 : 1;
            case INLINE -> 0;
            case BLOCK -> 1;
            case SELF_INLINE -> crossed ? 1 : 0;
            case SELF_BLOCK -> crossed ? 0 : 1;
        };
        return new AnchorSpec.AnchorSize(s.name(), axis, s.fallback());
    }

    // ---- position-area

    /** {@code position-area} を論理の枠の領域へ（none・無ければ null）。 */
    static AnchorSpec.Area area(PositionArea a, Frame f) {
        if (a == null || a.isNone()) return null;
        PositionArea.Region x = PositionArea.Region.SPAN_ALL, y = PositionArea.Region.SPAN_ALL;
        for (PositionArea.Slot s : new PositionArea.Slot[]{a.first(), a.second()}) {
            boolean onX = onFrameX(s, f);
            PositionArea.Region r = reversed(s, onX, f) ? s.region().mirror() : s.region();
            if (onX) x = r;
            else y = r;
        }
        return new AnchorSpec.Area(x, y);
    }

    /** 語の軸が論理の枠の x（インライン）か。 */
    private static boolean onFrameX(PositionArea.Slot s, Frame f) {
        boolean vertical = WritingModes.isVertical(f.wm);
        return switch (s.axis()) {
            case X -> !vertical;
            case Y -> vertical;
            case INLINE -> !s.self() || WritingModes.isVertical(f.ownWm) == vertical;
            case BLOCK -> s.self() && WritingModes.isVertical(f.ownWm) != vertical;
            case NEUTRAL -> false;
        };
    }

    /** 語の向きが論理の枠の向き（x は行の左から、y はブロックの始めから）と逆か。 */
    private static boolean reversed(PositionArea.Slot s, boolean onX, Frame f) {
        if (s.physical()) { // 物理の向きは左から右・上から下
            if (!onX) return WritingModes.blockFromRight(f.wm); // 縦書きのブロックの軸（物理の横）
            return WritingModes.isVertical(f.wm) && WritingModes.coordinates(f.wm) == WritingModes.SIDEWAYS_LR; // 物理の縦がインラインの軸
        }
        if (!onX) return false; // ブロックの軸は始めから
        return s.self() ? f.ownRtl : f.rtl;
    }
}
