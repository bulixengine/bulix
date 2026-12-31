package io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssExprs;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;

/**
 * {@code position: sticky} の貼り付き制約（BX-196）。スクロール量に依らない静的な値だけを保持し、
 * 実際のずれは走査時に {@code PropertyTrees} から計算する。
 */
public final class StickyConstraint {
    public final long top, right, bottom, left;
    public final CssExprs exprs;
    public final float mT, mR, mB, mL;

    public StickyConstraint(long top, long right, long bottom, long left, CssExprs exprs,
                            float mT, float mR, float mB, float mL) {
        this.top = top;
        this.right = right;
        this.bottom = bottom;
        this.left = left;
        this.exprs = exprs;
        this.mT = mT;
        this.mR = mR;
        this.mB = mB;
        this.mL = mL;
    }

    /** {@code style} が {@code position: sticky} なら制約を作る。そうでなければ {@code null}。 */
    public static StickyConstraint of(Style style, UsedEdges edges) {
        if (style == null || style.box.position != Position.STICKY) return null;
        return new StickyConstraint(
                style.box.top, style.box.right, style.box.bottom, style.box.left, style.box.exprs,
                edges.mT(), edges.mR(), edges.mB(), edges.mL());
    }

    /** 上の inset だけを持つ単純な sticky か（中身を 1 つの節にまとめたスクロールコンテナの中の sticky。走査の {@code WalkSupport#scrollsAsOneNode}）。 */
    public boolean isTopOnly() {
        return !CssLength.isAutoOrUndeclared(top)
                && CssLength.isAutoOrUndeclared(bottom)
                && CssLength.isAutoOrUndeclared(left)
                && CssLength.isAutoOrUndeclared(right);
    }

    /** 上の inset の解決済み px 値。 */
    public float topPx(float portH) {
        return CssLength.resolve(top, exprs, portH);
    }

    /**
     * 上の inset の貼り付きのずれ: 貼り付く前の上端 {@code y} が上の限界 {@code limit} より上なら限界まで下げ、包含ブロックの下端
     * {@code cbBottom} より下へは出さない（箱の高さ {@code h}・下の余白 {@code marginBottom}）。
     */
    public static float topDy(float y, float limit, float cbBottom, float h, float marginBottom) {
        return y < limit ? Math.max(0f, Math.min(limit - y, cbBottom - (y + h + marginBottom))) : 0f;
    }

    /**
     * スクロールポートと包含ブロックの内容ボックスから貼り付きのずれ {@code {dx, dy}} を返す。ずれが無ければ {@code null}。
     */
    public float[] offset(float bx, float by, float w, float h,
                          float portX, float portY, float portW, float portH,
                          float cbLeft, float cbTop, float cbRight, float cbBottom) {
        float dx = 0f, dy = 0f;
        if (!CssLength.isAutoOrUndeclared(top)) {
            float limit = portY + CssLength.resolve(top, exprs, portH);
            dy = topDy(by, limit, cbBottom, h, mB);
        } else if (!CssLength.isAutoOrUndeclared(bottom)) {
            float limit = portY + portH - CssLength.resolve(bottom, exprs, portH);
            if (by + h > limit) dy = -Math.max(0f, Math.min(by + h - limit, by - mT - cbTop));
        }
        if (!CssLength.isAutoOrUndeclared(left)) {
            float limit = portX + CssLength.resolve(left, exprs, portW);
            if (bx < limit) dx = Math.max(0f, Math.min(limit - bx, cbRight - (bx + w + mR)));
        } else if (!CssLength.isAutoOrUndeclared(right)) {
            float limit = portX + portW - CssLength.resolve(right, exprs, portW);
            if (bx + w > limit) dx = -Math.max(0f, Math.min(bx + w - limit, bx - mL - cbLeft));
        }
        return dx == 0f && dy == 0f ? null : new float[]{dx, dy};
    }
}
