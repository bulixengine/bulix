package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.paint.model.CircleBorderSpec;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.scene.MotionCurve;

import java.util.Map;
import java.util.Objects;

/**
 * 描く項目の前値→次値の汎用トランジション補間および {@code @keyframes} アニメーションの状態を進める。
 *
 * <p>状態がスタイル解決の入力になったので、再スタイル後の描く項目の目標値の変化をそのまま検知して補間する。値を決める式は不変の曲線
 * （{@link MotionCurve}。M3d-5）が持ち、状態は目標が変わるたびに曲線を替える。</p>
 */
public class CssAnimator {

    // 補間の状態は表 {@link AnimationStates} が持つ（M4-2a）。項目（背景・枠線・文字の色）の表は描画の側（{@link SceneSource#animations()}）、
    // 節の錨（変形・不透明度）の表は論理の側（{@link AnchorMotion}。M3d-5）が書く。

    /** 表 {@code states} で、時刻を明示して項目 {@code el} の補間値を引く（テストと時刻を握るホスト）。 */
    public static AnimatedValues getValuesAt(AnimationStates states, PaintItem el, long now) {
        return stateFor(states, el, now).getInterpolatedValues(now);
    }

    /**
     * 項目 {@code el} の補間状態（無ければ作り、項目が前回と変わっていれば目標を更新する）。同じシーンの間はこの状態を持ち回って
     * {@link AnimState#isActiveAt} で静止を見分ける。項目は組むたびの読み口なので（M3b-4.29）、実体の同一性で比べるのを飛ばさない。
     */
    public static AnimState stateFor(AnimationStates states, PaintItem el, long now) {
        AnimState state = states.getOrCreate(el, now);
        if (state.hasTargetChanged(el)) {
            state.updateTarget(el, now);
            states.targetChanged(el, state.animated()); // 動き出したか（M3b-4.26）
        }
        state.updateStyleCache(el);
        return state;
    }

    private static float parseFloatSafe(String s, float fallback) {
        if (s == null || s.isEmpty()) return fallback;
        try {
            return Float.parseFloat(s.trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    /**
     * 1 つの項目の補間の状態: 今の目標（項目の値）と、目標を渡した曲線（{@link MotionCurve}。無ければ目標に止まっている）と、描くときに読む
     * スタイルの写し。
     */
    public static class AnimState {
        private final AnimatedValues cachedValues = new AnimatedValues();
        private final float[] current = new float[7];
        private float baseOpacity, baseTx, baseTy, baseSx, baseSy, baseRot, baseSkew;
        private int baseColor, baseBgColor;
        private AnimationSpec spec;
        /** 今の曲線（遷移もキーフレームも無ければ null: 目標に止まっている）。 */
        private MotionCurve curve;

        public String cachedText = null;
        public Map<String, String> cachedEvents = null;
        public float[] clipData = null;
        public float[] radiusData = null;
        public float rangeVal = 50, rangeMin = 0, rangeMax = 100, circleThickness = 0;
        public int[] circleColors = null;

        public AnimState(PaintItem el, long now) {
            syncBaseTargets(el);
            this.spec = el.animDef() != null ? el.animDef() : AnimationSpec.NONE;
            this.curve = MotionCurve.still(el, MotionCurve.keyframesOf(spec), now);
            updateStyleCache(el);
        }

        /** 今の曲線（無ければ null）。 */
        public MotionCurve curve() {
            return curve;
        }

        /** 遷移が走った・キーフレームを持つ（曲線がある。終わった後も残る）。 */
        public boolean animated() {
            return curve != null;
        }

        public boolean isActiveAt(long now) {
            return curve != null && curve.activeAt(now);
        }

        /** この時刻より前は動いている（動かない状態は {@link Long#MIN_VALUE}）。 */
        public long activeUntil() {
            return curve != null ? curve.until() : Long.MIN_VALUE;
        }

        public boolean hasTargetChanged(PaintItem el) {
            return Float.compare(baseOpacity, el.opacity()) != 0
                    || Float.compare(baseTx, el.translateX()) != 0
                    || Float.compare(baseTy, el.translateY()) != 0
                    || Float.compare(baseSx, el.scaleX()) != 0
                    || Float.compare(baseSy, el.scaleY()) != 0
                    || Float.compare(baseRot, el.rotate()) != 0
                    || Float.compare(baseSkew, el.skew()) != 0
                    || baseColor != el.color()
                    || baseBgColor != el.bgColor()
                    || !Objects.equals(el.animDef(), spec);
        }

        private void syncBaseTargets(PaintItem el) {
            this.baseOpacity = el.opacity();
            this.baseTx = el.translateX();
            this.baseTy = el.translateY();
            this.baseSx = el.scaleX();
            this.baseSy = el.scaleY();
            this.baseRot = el.rotate();
            this.baseSkew = el.skew();
            this.baseColor = el.color();
            this.baseBgColor = el.bgColor();
        }

        public void updateStyleCache(PaintItem el) {
            boolean textChanged = !Objects.equals(cachedText, el.text());
            boolean eventsChanged = !Objects.equals(cachedEvents, el.events());
            if (!textChanged && !eventsChanged) return;

            cachedText = el.text();
            cachedEvents = el.events();
            if (el.clipRect() != null) {
                clipData = el.clipRect().toArray();
            } else {
                clipData = null;
            }

            if (el.borderRadii() != null) {
                radiusData = el.borderRadii().toFloatArray();
            } else {
                radiusData = new float[]{el.radius(), el.radius(), el.radius(), el.radius()};
            }

            if (textChanged && el.text() != null) {
                if (el.type() == ElementType.RANGE || el.type() == ElementType.PROGRESS) {
                    String[] parts = el.text().split(":");
                    rangeVal = 50f; rangeMin = 0f; rangeMax = 100f;
                    if (parts.length >= 3) {
                        rangeVal = parseFloatSafe(parts[0], 50f);
                        rangeMin = parseFloatSafe(parts[1], 0f);
                        rangeMax = parseFloatSafe(parts[2], 100f);
                    }
                } else if (el.type() == ElementType.CIRCLE_BORDER) {
                    CircleBorderSpec cb = el.circleBorder();
                    if (cb != null) {
                        circleThickness = cb.thickness();
                        circleColors = new int[]{cb.colorTop(), cb.colorRight(), cb.colorBottom(), cb.colorLeft()};
                    } else {
                        circleThickness = 0f;
                        circleColors = null;
                    }
                }
            }
        }

        /** 目標を項目 {@code el} の値にし、今の値から始める新しい曲線に替える（{@code transition-property} に無いチャネルはすぐ目標）。 */
        public void updateTarget(PaintItem el, long now) {
            AnimatedValues cur = getInterpolatedValues(now);
            current[0] = cur.opacity(); current[1] = cur.tx(); current[2] = cur.ty(); current[3] = cur.sx(); current[4] = cur.sy();
            current[5] = cur.rot(); current[6] = cur.skew();
            MotionCurve.Keyframes keyframes;
            long animStart;
            if (!Objects.equals(el.animDef(), spec)) {
                spec = el.animDef() != null ? el.animDef() : AnimationSpec.NONE;
                keyframes = MotionCurve.keyframesOf(spec);
                animStart = now;
            } else {
                keyframes = curve != null ? curve.keyframes() : null;
                animStart = curve != null ? curve.animStartTime() : now;
            }
            syncBaseTargets(el);
            curve = MotionCurve.retarget(el, current, cur.color(), cur.bgColor(), keyframes, animStart, now);
        }

        public AnimatedValues getInterpolatedValues(long now) {
            if (curve != null) curve.sample(now, cachedValues);
            else cachedValues.set(baseOpacity, baseTx, baseTy, baseSx, baseSy, baseRot, baseSkew, baseColor, baseBgColor);
            cachedValues.clipData = this.clipData;
            cachedValues.radiusData = this.radiusData;
            cachedValues.rangeVal = this.rangeVal;
            cachedValues.rangeMin = this.rangeMin;
            cachedValues.rangeMax = this.rangeMax;
            cachedValues.circleThickness = this.circleThickness;
            cachedValues.circleColors = this.circleColors;
            return cachedValues;
        }
    }
}
