package io.github.bulixengine.core.l3_layout.flow_placement;

import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.constraint_space.Edges;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;

/**
 * 論理の座標から物理の座標への写し（BX-307。計画書 §3.4 の出力境界）。レイアウトの断片は箱の書字方向の論理の軸で持つ: x は行の左
 * （line-left）から、y はブロックの始め（block-start）から、幅はインラインの寸法、高さはブロックの寸法。描画への出口
 * （{@code SceneEmitter}）がこの写しで物理の矩形にする。状態を持たない関数だけ。
 *
 * <p>容器の論理の大きさを {@code (inline, block)} とすると、物理の大きさは横書きで {@code (inline, block)}・縦書きで {@code (block, inline)}。
 * 論理の矩形 {@code (x, y, w, h)} の物理の左上は:</p>
 * <ul>
 *   <li>横書き: {@code (x, y)}</li>
 *   <li>{@code vertical-rl}・{@code sideways-rl}（行は右から左へ積む・行の左は上）: {@code (block - y - h, x)}</li>
 *   <li>{@code vertical-lr}（行は左から右へ積む・行の左は上）: {@code (y, x)}</li>
 *   <li>{@code sideways-lr}（行は左から右へ積む・行の左は下）: {@code (y, inline - x - w)}</li>
 * </ul>
 */
public final class WritingModeConverter {
    private WritingModeConverter() { }

    /** 論理の矩形の物理の左端（{@code inline}・{@code block} は容器の論理の大きさ）。 */
    public static float x(int wm, float x, float y, float w, float h, float inline, float block) {
        return switch (WritingModes.coordinates(wm)) {
            case WritingModes.VERTICAL_RL -> block - y - h;
            case WritingModes.VERTICAL_LR, WritingModes.SIDEWAYS_LR -> y;
            default -> x;
        };
    }

    /** 論理の矩形の物理の上端。 */
    public static float y(int wm, float x, float y, float w, float h, float inline, float block) {
        return switch (WritingModes.coordinates(wm)) {
            case WritingModes.VERTICAL_RL, WritingModes.VERTICAL_LR -> x;
            case WritingModes.SIDEWAYS_LR -> inline - x - w;
            default -> y;
        };
    }

    /** 論理の大きさ {@code (w, h)} の物理の幅。 */
    public static float width(int wm, float w, float h) {
        return WritingModes.isVertical(wm) ? h : w;
    }

    /** 論理の大きさ {@code (w, h)} の物理の高さ。 */
    public static float height(int wm, float w, float h) {
        return WritingModes.isVertical(wm) ? w : h;
    }

    /** 物理の矩形 {@code (px, py, pw, ph)} の論理の x（行の左から。{@link #x} の逆）。 */
    public static float logicalX(int wm, float px, float py, float pw, float ph, float inline, float block) {
        return switch (WritingModes.coordinates(wm)) {
            case WritingModes.VERTICAL_RL, WritingModes.VERTICAL_LR -> py;
            case WritingModes.SIDEWAYS_LR -> inline - py - ph;
            default -> px;
        };
    }

    /** 物理の矩形の論理の y（ブロックの始めから。{@link #y} の逆）。 */
    public static float logicalY(int wm, float px, float py, float pw, float ph, float inline, float block) {
        return switch (WritingModes.coordinates(wm)) {
            case WritingModes.VERTICAL_RL -> block - px - pw;
            case WritingModes.VERTICAL_LR, WritingModes.SIDEWAYS_LR -> px;
            default -> py;
        };
    }

    /**
     * 書字方向 {@code from} の論理の矩形を、同じ物理の箱を書字方向 {@code to} で見た論理の矩形 {x, y, w, h} にする（書字方向の根の
     * 中身から外の流れへ渡すとき）。{@code (inline, block)} は箱の {@code from} の論理の大きさ。
     */
    public static float[] between(int from, int to, float x, float y, float w, float h, float inline, float block) {
        float px = x(from, x, y, w, h, inline, block), py = y(from, x, y, w, h, inline, block);
        float pw = width(from, w, h), ph = height(from, w, h);
        float pW = width(from, inline, block), pH = height(from, inline, block); // 箱の物理の大きさ
        float tIn = WritingModes.isVertical(to) ? pH : pW, tBl = WritingModes.isVertical(to) ? pW : pH;
        return new float[]{logicalX(to, px, py, pw, ph, tIn, tBl), logicalY(to, px, py, pw, ph, tIn, tBl),
                WritingModes.isVertical(to) ? ph : pw, WritingModes.isVertical(to) ? pw : ph};
    }

    /**
     * 描く断片: 書字方向の根の外の断片（親の軸。縁を持たず、根の軸の中の断片 1 つを {@code (0, 0)} に持つ）なら中の断片、それ以外は
     * {@code f}。外の断片と中の断片は同じ物理の箱なので、出口は外の断片の位置に中の断片の層を作る。
     */
    public static LayoutFragment content(LayoutFragment f) {
        return f.isOuter() ? f.inner() : f;
    }

    /** 論理の辺の値 {@code (top, right, bottom, left)} を物理の辺の値 {上, 右, 下, 左} へ並べ替える。 */
    public static float[] physicalEdges(int wm, float top, float right, float bottom, float left) {
        float[] logical = {top, right, bottom, left}, out = new float[4];
        for (int side = 0; side < 4; side++) out[LogicalBox.physicalSide(wm, side)] = logical[side];
        return out;
    }

    /** 論理の辺の組 {@code e} の物理の辺の組（横書きと、全て 0 の組はそのまま）。 */
    public static Edges physical(int wm, Edges e) {
        if (wm == 0 || e == Edges.ZERO) return e;
        float[] p = physicalEdges(wm, e.top(), e.right(), e.bottom(), e.left());
        return new Edges(p[0], p[1], p[2], p[3]);
    }

    /** 論理の縁 {@code e} の物理の縁（横書きと、縁の無い箱はそのまま）。 */
    public static UsedEdges physical(int wm, UsedEdges e) {
        return e.physical(wm);
    }

    /** 論理の矩形 {@code (x, y, w, h)}（容器の論理の大きさ {@code (inline, block)}）の物理の矩形 {x, y, w, h}。 */
    public static float[] rect(int wm, float x, float y, float w, float h, float inline, float block) {
        return new float[]{x(wm, x, y, w, h, inline, block), y(wm, x, y, w, h, inline, block), width(wm, w, h), height(wm, w, h)};
    }
}
