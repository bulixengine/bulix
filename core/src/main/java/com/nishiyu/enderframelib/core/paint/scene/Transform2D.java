package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.TransformList;
import com.nishiyu.enderframelib.core.css.VisualStyle;
import com.nishiyu.enderframelib.core.paint.model.Transforms;

/**
 * {@link SceneLayer} の静的な 2D 変形（アニメーション中の上書きは {@link PropertyTrees} が持つ）。
 * 変形が無ければ {@code null} を返し、通常の節での確保を省く。M9-3B ② でエンジン独自の属性 {@code data-pan-x}・{@code data-pan-y}・
 * {@code data-zoom}（描くたびに属性の文字を数へ読み直した）を消した（決定 CH。動かすのは CSS の {@code transform}）。
 */
public record Transform2D(
        float tx,
        float ty,
        float sx,
        float sy,
        float rotate,
        float skew,
        float originX,
        float originY
) {
    /**
     * スタイルから変形を解く。恒等変換（変形も原点指定も無い）なら {@code null}。
     */
    public static Transform2D parse(Style st, float w, float h, int vw, int vh) {
        VisualStyle v = st.visual;
        TransformList tr = v.translate, rot = v.rotate, sc = v.scale, tf = v.transform;
        boolean hasCssTransform = !TransformList.isNone(tr) || !TransformList.isNone(rot) || !TransformList.isNone(sc) || !TransformList.isNone(tf);
        if (!hasCssTransform && v.transformOrigin == null) return null;

        float tx = 0f, ty = 0f, sx = 1f, sy = 1f, rotateDeg = 0f, skewDeg = 0f;
        if (hasCssTransform) {
            Transforms.Context ctx = new Transforms.Context(w, h, vw, vh, st.inherited.fontSize, st.inherited.rootFontSizePx);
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
            float[] origin = v.transformOrigin.fractions(w, h, vw, vh, st.inherited.fontSize, st.inherited.rootFontSizePx);
            ox = origin[0];
            oy = origin[1];
        }
        if (tx == 0f && ty == 0f && sx == 1f && sy == 1f && rotateDeg == 0f && skewDeg == 0f && ox == 0.5f && oy == 0.5f) {
            return null;
        }
        return new Transform2D(tx, ty, sx, sy, rotateDeg, skewDeg, ox, oy);
    }
}
