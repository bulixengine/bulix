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
import com.nishiyu.enderframelib.core.paint.model.CircleBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.Corners;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;

public class AnimatedValues implements com.nishiyu.enderframelib.core.paint.scene.MotionCurve.Sink {
    public float[] clipData;
    public float[] radiusData;
    public float rangeVal, rangeMin, rangeMax, circleThickness;
    public int[] circleColors;
    private float opacity, tx, ty, sx, sy, rot, skew;
    private int color, bgColor;
    private final float[] radiusBuf = new float[4];
    private final int[] circleBuf = new int[4];
    /** {@link #rangeVal} ほかを読んだ文字列（同じ実体なら読み直さない）。 */
    private String rangeText;

    /**
     * 項目 {@code el} の、描くときに読むスタイルの写し（角丸・レンジの値・円の枠線）を書く。補間の値ではないが、描画器が補間の値と一緒に読む
     * （M3d-6。以前は項目ごとの補間の状態が持ち、文字かイベントが変わったときだけ書き直した）。
     */
    void style(PaintItem el) {
        clipData = null; // クリップは項目の値（{@code clipRect()}）を描画器が直接読む
        Corners radii = el.borderRadii();
        if (radii != null) {
            radiusBuf[0] = radii.topLeft(); radiusBuf[1] = radii.topRight(); radiusBuf[2] = radii.bottomRight(); radiusBuf[3] = radii.bottomLeft();
        } else {
            radiusBuf[0] = radiusBuf[1] = radiusBuf[2] = radiusBuf[3] = el.radius();
        }
        radiusData = radiusBuf;
        ElementType type = el.type();
        if (type == ElementType.RANGE || type == ElementType.PROGRESS) {
            String text = el.text();
            if (text != rangeText) {
                rangeText = text;
                rangeVal = 50f; rangeMin = 0f; rangeMax = 100f;
                String[] parts = text != null ? text.split(":") : new String[0];
                if (parts.length >= 3) {
                    rangeVal = parseFloatSafe(parts[0], 50f);
                    rangeMin = parseFloatSafe(parts[1], 0f);
                    rangeMax = parseFloatSafe(parts[2], 100f);
                }
            }
        } else if (type == ElementType.CIRCLE_BORDER) {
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

    private static float parseFloatSafe(String s, float fallback) {
        if (s == null || s.isEmpty()) return fallback;
        try {
            return Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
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
