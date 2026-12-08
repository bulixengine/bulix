package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.css.BoxGeomStyle;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.WritingModes;

/**
 * アンカー位置指定の入力を、包含ブロックの書字方向の論理の枠へ写す規則（M8-2b。CSS Anchor Positioning 1 と CSS Writing Modes 4 §6）。
 * 配置（{@link AnchorPlacement}）は包含ブロックの論理の座標（x は行の左から、y はブロックの始めから）で計算し、候補（{@link AnchorTry.Spec}）
 * の {@code left}・{@code right}・{@code top}・{@code bottom} は行の左・行の右・ブロックの始め・ブロックの終わり、幅と高さはインラインと
 * ブロックの寸法を持つ。物理の名前で書かれた値はここで写す。横書きでは何も変えない（論理の枠と物理の枠が同じ）。
 *
 * <ul>
 *   <li>物理の辺（inset・余白）: 論理の辺へ（{@link LogicalBox#physicalSide} の逆）。</li>
 *   <li>{@code anchor()} の物理の語（{@code left} など）: 論理の軸の始めからの割合（{@code 0%}・{@code 100%}）へ。反転（{@link AnchorTry} の
 *       {@code flip-*}）は割合を裏返すので、論理の軸のまま正しく効く。軸の合わない語はそのまま（仕様では無効）。</li>
 *   <li>{@code position-area} の物理の語: 論理の軸の {@code start}・{@code end} へ（縦書きでは物理の横の語がブロックの軸）。</li>
 * </ul>
 */
final class AnchorLogical {
    private AnchorLogical() { }

    /** inset か寸法のどれかが {@code anchor()}・{@code anchor-size()} か（向きに依らない「アンカーが関わるか」の問い）。 */
    static boolean anyAnchorFunction(Style st) {
        BoxGeomStyle b = st.box;
        return AnchorTry.isAnchorFn(AnchorTry.rawOrNull(st, b.left)) || AnchorTry.isAnchorFn(AnchorTry.rawOrNull(st, b.right))
                || AnchorTry.isAnchorFn(AnchorTry.rawOrNull(st, b.top)) || AnchorTry.isAnchorFn(AnchorTry.rawOrNull(st, b.bottom))
                || AnchorTry.isAnchorSizeFn(AnchorTry.rawOrNull(st, b.width)) || AnchorTry.isAnchorSizeFn(AnchorTry.rawOrNull(st, b.height));
    }

    /** 物理の辺 {@code physical}（{@link LogicalBox#TOP} など）が、書字方向 {@code wm} で指す論理の辺。 */
    static int logicalSide(int wm, int physical) {
        for (int side = 0; side < 4; side++) if (LogicalBox.physicalSide(wm, side) == physical) return side;
        return physical;
    }

    /** 物理の辺の名前（{@code left} など。辺でなければ -1）。 */
    static int physicalSide(String name) {
        return switch (name) {
            case "top" -> LogicalBox.TOP;
            case "right" -> LogicalBox.RIGHT;
            case "bottom" -> LogicalBox.BOTTOM;
            case "left" -> LogicalBox.LEFT;
            default -> -1;
        };
    }

    /**
     * 論理の辺 {@code side} の inset の値 {@code raw} の {@code anchor()} の物理の語を、論理の軸の始めからの割合へ写す（縦書きの包含ブロック
     * だけ。それ以外・{@code anchor()} でない値はそのまま）。
     */
    static String anchor(String raw, int side, int wm) {
        if (!WritingModes.isVertical(wm) || !AnchorTry.isAnchorFn(raw)) return raw;
        String[] ns = AnchorTry.nameAndArg(raw, 7);
        if (ns == null || ns[1] == null) return raw;
        boolean inline = side == LogicalBox.LEFT || side == LogicalBox.RIGHT;
        String k = ns[1];
        float pct;
        if (k.equals("left") || k.equals("right")) { // 物理の横の軸＝ブロックの軸（vertical-rl は右がブロックの始め）
            if (inline) return raw;
            boolean fromRight = WritingModes.blockFromRight(wm);
            pct = k.equals("left") == fromRight ? 100 : 0;
        } else if (k.equals("top") || k.equals("bottom")) { // 物理の縦の軸＝インラインの軸（sideways-lr は下が行の左）
            if (!inline) return raw;
            boolean fromBottom = WritingModes.coordinates(wm) == WritingModes.SIDEWAYS_LR;
            pct = k.equals("top") == fromBottom ? 100 : 0;
        } else {
            return raw;
        }
        return "anchor(" + (ns[0] != null ? ns[0] + " " : "") + (int) pct + "%)";
    }

    /** 寸法の物理の名前（{@code width}・{@code min-height} など）を論理の枠の名前へ（縦書きなら幅と高さを入れ替える）。 */
    static String dimension(String name, int wm) {
        if (!WritingModes.isVertical(wm)) return name;
        return switch (name) {
            case "width" -> "height";
            case "height" -> "width";
            case "min-width" -> "min-height";
            case "min-height" -> "min-width";
            case "max-width" -> "max-height";
            case "max-height" -> "max-width";
            default -> name;
        };
    }

    /**
     * {@code position-area} の {x の語, y の語}（物理の枠。{@link AnchorTry#parseArea}）を論理の枠の {インラインの語, ブロックの語} へ。
     * 両方とも軸を持たない語（{@code start end} など）なら既に {インライン, ブロック} の順なのでそのまま。
     */
    static String[] area(String[] a, int wm) {
        if (a == null || !WritingModes.isVertical(wm)) return a;
        if (AnchorTry.isAreaNeutral(a[0]) && AnchorTry.isAreaNeutral(a[1])) return a;
        return new String[]{vertical(a[1], WritingModes.coordinates(wm) == WritingModes.SIDEWAYS_LR),
                horizontal(a[0], WritingModes.blockFromRight(wm))};
    }

    /** 物理の横の語をブロックの軸の語へ（{@code fromRight} なら右がブロックの始め）。 */
    private static String horizontal(String t, boolean fromRight) {
        return switch (t) {
            case "left" -> fromRight ? "end" : "start";
            case "right" -> fromRight ? "start" : "end";
            case "span-left" -> fromRight ? "span-end" : "span-start";
            case "span-right" -> fromRight ? "span-start" : "span-end";
            case "x-start" -> "start";
            case "x-end" -> "end";
            case "x-self-start" -> "self-start";
            case "x-self-end" -> "self-end";
            case "span-x-start" -> "span-start";
            case "span-x-end" -> "span-end";
            default -> t;
        };
    }

    /** 物理の縦の語をインラインの軸の語へ（{@code fromBottom} なら下が行の左）。 */
    private static String vertical(String t, boolean fromBottom) {
        return switch (t) {
            case "top" -> fromBottom ? "end" : "start";
            case "bottom" -> fromBottom ? "start" : "end";
            case "span-top" -> fromBottom ? "span-end" : "span-start";
            case "span-bottom" -> fromBottom ? "span-start" : "span-end";
            case "y-start" -> "start";
            case "y-end" -> "end";
            case "y-self-start" -> "self-start";
            case "y-self-end" -> "self-end";
            case "span-y-start" -> "span-start";
            case "span-y-end" -> "span-end";
            default -> t;
        };
    }
}
