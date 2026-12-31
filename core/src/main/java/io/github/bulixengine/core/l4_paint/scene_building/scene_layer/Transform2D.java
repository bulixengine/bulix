package io.github.bulixengine.core.l4_paint.scene_building.scene_layer;

import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransformList;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.Transforms;

/**
 * {@link SceneLayer} の静的な 2D 変形（アニメーション中の上書きは {@code PropertyTrees} が持つ）と、変形の参照の箱（{@code transform-box}。
 * CSS Transforms 1 §6.2）。スタイルの変形・原点を箱の大きさで解く所はここだけで、描く項目・当たり判定・CSSOM の矩形・描き直す範囲は
 * この値を読む（BX-323B。以前は描く項目が同じ計算を別に持った）。変形が無ければ {@code null} を返し、通常の節での確保を省く。BX-323B ② でエンジン独自の属性 {@code data-pan-x}・{@code data-pan-y}・
 * {@code data-zoom}（描くたびに属性の文字を数へ読み直した）を消した（決定 CH。動かすのは CSS の {@code transform}）。
 *
 * @param originX 原点の横の位置（境界の箱の幅に対する割合。参照の箱が内容の箱でも境界の箱の座標で持つ）
 * @param originY 原点の縦の位置（境界の箱の高さに対する割合）
 * @param refW    参照の箱の幅（割合の移動の基準。補間の途中の値も同じ大きさで解く）
 * @param refH    参照の箱の高さ
 */
public record Transform2D(
        float tx,
        float ty,
        float sx,
        float sy,
        float rotate,
        float skew,
        float originX,
        float originY,
        float refW,
        float refH
) {
    /** 層 {@code l} の変形の参照の箱の幅（{@link #refW}。変形の無い層は境界の箱の幅）。 */
    public static float refW(SceneLayer l) {
        return l.transform() != null ? l.transform().refW : l.w;
    }

    /** 層 {@code l} の変形の参照の箱の高さ（{@link #refH}）。 */
    public static float refH(SceneLayer l) {
        return l.transform() != null ? l.transform().refH : l.h;
    }

    /** 命令を作る箱 {@code b} の変形の参照の箱の幅（{@link #refW(SceneLayer)} と同じ値）。 */
    public static float refW(BoxPaint b) {
        return b.transform != null ? b.transform.refW : b.w;
    }

    /** 命令を作る箱 {@code b} の変形の参照の箱の高さ。 */
    public static float refH(BoxPaint b) {
        return b.transform != null ? b.transform.refH : b.h;
    }

    /**
     * スタイルから変形を解く。{@code w × h} は境界の箱、{@code left}〜{@code bottom} は枠と余白の幅の和（内容の箱までの距離）。恒等変換（変形が
     * 無く、原点も参照の箱も境界の箱の中心・大きさのまま）なら {@code null}。
     */
    public static Transform2D parse(Style st, float w, float h, float left, float top, float right, float bottom) {
        VisualStyle v = st.visual;
        TransformList tr = v.translate, rot = v.rotate, sc = v.scale, tf = v.transform;
        boolean hasCssTransform = !TransformList.isNone(tr) || !TransformList.isNone(rot) || !TransformList.isNone(sc) || !TransformList.isNone(tf);
        boolean contentBox = v.transformBox.contentOfCssBox();
        if (!hasCssTransform && v.transformOrigin == null && !contentBox) return null;
        float x0 = 0f, y0 = 0f, rw = w, rh = h; // 参照の箱（境界の箱の座標）
        if (contentBox) {
            x0 = left;
            y0 = top;
            rw = Math.max(0f, w - left - right);
            rh = Math.max(0f, h - top - bottom);
        }

        float tx = 0f, ty = 0f, sx = 1f, sy = 1f, rotateDeg = 0f, skewDeg = 0f;
        if (hasCssTransform) {
            Transforms.Context ctx = new Transforms.Context(rw, rh);
            float[] trs = Transforms.toTrs(Transforms.compose(tr, rot, sc, tf, ctx));
            tx = trs[0];
            ty = trs[1];
            sx = trs[2];
            sy = trs[3];
            rotateDeg = trs[4];
            skewDeg = trs[5];
        }
        float ox = 0.5f, oy = 0.5f;
        if (v.transformOrigin != null) {
            float[] origin = v.transformOrigin.fractions(rw, rh);
            ox = origin[0];
            oy = origin[1];
        }
        if (contentBox) { // 参照の箱の中の割合を、境界の箱の割合へ直す
            ox = w > 0f ? (x0 + rw * ox) / w : 0f;
            oy = h > 0f ? (y0 + rh * oy) / h : 0f;
        }
        if (tx == 0f && ty == 0f && sx == 1f && sy == 1f && rotateDeg == 0f && skewDeg == 0f && ox == 0.5f && oy == 0.5f
                && rw == w && rh == h) {
            return null;
        }
        return new Transform2D(tx, ty, sx, sy, rotateDeg, skewDeg, ox, oy, rw, rh);
    }
}
