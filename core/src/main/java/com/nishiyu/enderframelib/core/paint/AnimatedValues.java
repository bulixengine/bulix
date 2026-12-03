package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.AnimationTiming;
import com.nishiyu.enderframelib.core.css.model.EasingFunction;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/** 補間の値（{@link com.nishiyu.enderframelib.core.paint.scene.MotionCurve#sample} の受け手）。 */
public class AnimatedValues implements com.nishiyu.enderframelib.core.paint.scene.MotionCurve.Sink {
    public float[] clipData;
    public float[] radiusData;
    public float rangeVal, rangeMin, rangeMax, circleThickness;
    public int[] circleColors;
    private float opacity, tx, ty, sx, sy, rot, skew;
    private int color, bgColor;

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
