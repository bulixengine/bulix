package io.github.bulixengine.core.l4_paint.item;

import io.github.bulixengine.core.l2_document.css.motion.AnimationTiming;
import io.github.bulixengine.core.l2_document.css.model.EasingFunction;
import io.github.bulixengine.core.l2_document.css.model.AnimationSpec;
import io.github.bulixengine.core.l4_paint.model.ElementType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 補間の値（{@link io.github.bulixengine.core.l2_document.css.motion.MotionCurve#sample} の受け手）。 */
import io.github.bulixengine.core.l4_paint.model.CircleBorderSpec;
import io.github.bulixengine.core.l4_paint.model.Corners;
import io.github.bulixengine.core.l4_paint.model.ElementType;
import io.github.bulixengine.core.l4_paint.model.PaintItem;

public class AnimatedValues implements io.github.bulixengine.core.l2_document.css.motion.MotionCurve.Sink {
    public float[] clipData;
    public float[] radiusData;
    public float circleThickness;
    public int[] circleColors;
    private float opacity, tx, ty, sx, sy, rot, skew;
    private int color, bgColor;
    private final float[] radiusBuf = new float[4];
    private final int[] circleBuf = new int[4];
    /** 補間の変形を掛け合わせる作業域（走査のたびに使い回す。BX-329 ⑤）。 */
    private final io.github.bulixengine.core.l2_document.css.motion.PoseScratch scratch = new io.github.bulixengine.core.l2_document.css.motion.PoseScratch();

    @Override
    public io.github.bulixengine.core.l2_document.css.motion.PoseScratch scratch() {
        return scratch;
    }

    /**
     * 項目 {@code el} の、描くときに読むスタイルの写し（角丸・円の枠線）を書く。補間の値ではないが、描画器が補間の値と一緒に読む
     * （BX-282。以前は項目ごとの補間の状態が持ち、文字かイベントが変わったときだけ書き直した）。
     */
    public void style(PaintItem el) {
        clipData = null; // クリップは項目の値（{@code clipRect()}）を描画器が直接読む
        Corners radii = el.borderRadii();
        if (radii != null) {
            radiusBuf[0] = radii.topLeft(); radiusBuf[1] = radii.topRight(); radiusBuf[2] = radii.bottomRight(); radiusBuf[3] = radii.bottomLeft();
        } else {
            radiusBuf[0] = radiusBuf[1] = radiusBuf[2] = radiusBuf[3] = el.radius();
        }
        radiusData = radiusBuf;
        ElementType type = el.type();
        if (type == ElementType.CIRCLE_BORDER) {
            CircleBorderSpec cb = el.circleBorder();
            if (cb != null) {
                circleThickness = cb.thickness();
                circleBuf[0] = cb.colorTop(); circleBuf[1] = cb.colorRight(); circleBuf[2] = cb.colorBottom(); circleBuf[3] = cb.colorLeft();
                circleColors = circleBuf;
            } else {
                circleThickness = 0f;
                circleColors = null;
            }
        }
    }

    public void set(float op, float tx, float ty, float sx, float sy, float rot, int col, int bgCol) {
        this.opacity = op;
        this.tx = tx;
        this.ty = ty;
        this.sx = sx;
        this.sy = sy;
        this.rot = rot;
        this.color = col;
        this.bgColor = bgCol;
        this.skew = 0f;
    }

    /** {@link #set(float, float, float, float, float, float, int, int)} に skewX（度）を足したもの。 */
    @Override
    public void set(float op, float tx, float ty, float sx, float sy, float rot, float skew, int col, int bgCol) {
        set(op, tx, ty, sx, sy, rot, col, bgCol);
        this.skew = skew;
    }

    public float opacity() { return opacity; }
    public float tx() { return tx; }
    public float ty() { return ty; }
    public float sx() { return sx; }
    public float sy() { return sy; }
    public float rot() { return rot; }
    /** skewX の角度（度）。 */
    public float skew() { return skew; }
    public int color() { return color; }
    public int bgColor() { return bgColor; }
}
