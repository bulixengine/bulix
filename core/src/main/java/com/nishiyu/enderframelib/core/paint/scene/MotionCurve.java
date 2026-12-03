package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.AnimationTiming;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.css.model.EasingFunction;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 1 つの補間の不変の曲線（M3d-5。計画書 §3.5a）: 遷移の始点・目標・時刻・長さ・イージングと、キーフレームの列と開始時刻。時刻を与えると値が決まる
 * 純粋な関数（{@link #sample}）で、目標が変わるたびに新しい曲線に替える（書き換えない）。
 *
 * <p>補間の状態（{@code CssAnimator.AnimState}）は今の曲線を 1 つ持ち、property tree の動いている値（{@link MotionFrame}）は論理の側が
 * 目標を渡した曲線をそのまま持つ。描画の側（走査器）・当たり判定・CSSOM は、それぞれの時刻で同じ曲線を引くので、描くフレームの時刻を
 * 論理の側が先に知らなくてよい（ホストが描くときに時刻を決める）。</p>
 */
public final class MotionCurve {
    /** 値の受け手（不透明度・変形の 6 つ・文字色・背景色）。 */
    @FunctionalInterface
    public interface Sink {
        void set(float opacity, float tx, float ty, float sx, float sy, float rotateDeg, float skewDeg, int color, int bgColor);
    }

    /** 全部のチャネル（{@code transition-property} の既定）。 */
    public static final int ALL_CHANNELS = AnimationSpec.CH_OPACITY | AnimationSpec.CH_TRANSFORM | AnimationSpec.CH_COLOR
            | AnimationSpec.CH_BG_COLOR;

    /** 進行度順に並べ替えたキーフレーム列（{@link AnimationSpec} から作る。作った後は変えない）。 */
    public static final class Keyframes {
        final int durationMs;
        final int delayMs;
        final float iterationCount;
        final AnimationSpec.Direction direction;
        final AnimationSpec.FillMode fillMode;
        final String easing;
        final int animatedChannels;
        final List<AnimationSpec.Keyframe> frames;

        private Keyframes(AnimationSpec spec) {
            this.durationMs = spec.durationMs();
            this.delayMs = spec.delayMs();
            this.iterationCount = spec.iterationCount();
            this.direction = spec.direction();
            this.fillMode = spec.fillMode();
            this.easing = spec.easing();
            this.animatedChannels = spec.animatedChannels();
            List<AnimationSpec.Keyframe> f = new ArrayList<>(spec.frames());
            f.sort(Comparator.comparingDouble(AnimationSpec.Keyframe::pct));
            this.frames = List.copyOf(f);
        }

        boolean infinite() {
            return Float.isInfinite(iterationCount);
        }

        double totalActiveDurationMs() {
            return infinite() ? Double.POSITIVE_INFINITY : (double) durationMs * iterationCount;
        }
    }

    /** 宣言 {@code spec} のキーフレーム列（空なら null）。 */
    public static Keyframes keyframesOf(AnimationSpec spec) {
        return spec == null || spec.isEmpty() ? null : new Keyframes(spec);
    }

    private final float startOp, startTx, startTy, startSx, startSy, startRot, startSkew;
    private final float targetOp, targetTx, targetTy, targetSx, targetSy, targetRot, targetSkew;
    private final int startColor, targetColor, startBg, targetBg;
    private final long startTime;
    private final int durationMs, delayMs, mask;
    private final String easing;
    private final Keyframes keyframes;
    private final long animStartTime;
    /** この時刻より前は動いている（遅延の間を含む。{@link #activeAt}）。動かない曲線は {@link Long#MIN_VALUE}。 */
    private final long until;

    private MotionCurve(float[] s, float[] t, int startColor, int targetColor, int startBg, int targetBg, long startTime, int durationMs,
                        int delayMs, int mask, String easing, Keyframes keyframes, long animStartTime) {
        this.startOp = s[0]; this.startTx = s[1]; this.startTy = s[2]; this.startSx = s[3]; this.startSy = s[4]; this.startRot = s[5];
        this.startSkew = s[6];
        this.targetOp = t[0]; this.targetTx = t[1]; this.targetTy = t[2]; this.targetSx = t[3]; this.targetSy = t[4]; this.targetRot = t[5];
        this.targetSkew = t[6];
        this.startColor = startColor;
        this.targetColor = targetColor;
        this.startBg = startBg;
        this.targetBg = targetBg;
        this.startTime = startTime;
        this.durationMs = durationMs;
        this.delayMs = delayMs;
        this.mask = mask;
        this.easing = easing;
        this.keyframes = keyframes;
        this.animStartTime = animStartTime;
        long end = Long.MIN_VALUE;
        if (durationMs > 0) end = startTime + delayMs + durationMs;
        if (keyframes != null) {
            double animEnd = keyframes.infinite() ? Double.POSITIVE_INFINITY
                    : (double) animStartTime + keyframes.delayMs + keyframes.totalActiveDurationMs();
            end = Math.max(end, animEnd >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) Math.ceil(animEnd));
        }
        this.until = end;
    }

    private static float[] targetsOf(PaintItem el) {
        return new float[]{el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew()};
    }

    /**
     * 項目 {@code el} の値に止まったまま、キーフレーム列 {@code keyframes}（時刻 {@code animStartTime} に始まる）だけが動く曲線（補間の状態を
     * 作ったとき。遷移は無い）。キーフレームが無ければ null（動かない）。
     */
    public static MotionCurve still(PaintItem el, Keyframes keyframes, long animStartTime) {
        if (keyframes == null) return null;
        float[] t = targetsOf(el);
        return new MotionCurve(t, t, el.color(), el.color(), el.bgColor(), el.bgColor(), animStartTime, 0, 0, ALL_CHANNELS,
                EasingFunction.DEFAULT_EASING, keyframes, animStartTime);
    }

    /**
     * 目標が項目 {@code el} の値に変わった曲線: 遷移の対象のチャネル（{@code transition-property}）は今の値 {@code current}（{@link #sample} と同じ順の
     * 7 つ）と {@code currentColor}・{@code currentBg} から時刻 {@code now} に始め、対象でないチャネルはすぐ目標にする。キーフレーム列は
     * {@code keyframes}（時刻 {@code animStartTime} に始まる）。遷移もキーフレームも無ければ null（目標に止まる）。
     */
    public static MotionCurve retarget(PaintItem el, float[] current, int currentColor, int currentBg, Keyframes keyframes,
                                       long animStartTime, long now) {
        int mask = transitionMask(el.transitionProperty());
        int duration = mask == 0 ? 0 : el.transitionDuration();
        if (duration <= 0 && keyframes == null) return null;
        float[] t = targetsOf(el);
        float[] s = t.clone();
        if ((mask & AnimationSpec.CH_OPACITY) != 0) s[0] = current[0];
        if ((mask & AnimationSpec.CH_TRANSFORM) != 0) System.arraycopy(current, 1, s, 1, 6);
        int sc = (mask & AnimationSpec.CH_COLOR) != 0 ? currentColor : el.color();
        int sb = (mask & AnimationSpec.CH_BG_COLOR) != 0 ? currentBg : el.bgColor();
        String easing = el.transitionEasing() != null ? el.transitionEasing() : EasingFunction.DEFAULT_EASING;
        return new MotionCurve(s, t, sc, el.color(), sb, el.bgColor(), now, duration, el.transitionDelayMs(), mask, easing, keyframes,
                animStartTime);
    }

    /** このフレームの前の値（時刻 {@code now}）で動いているか（遅延の間を含む）。 */
    public boolean activeAt(long now) {
        return now < until;
    }

    /** この時刻より前は動いている（動かない曲線は {@link Long#MIN_VALUE}）。 */
    public long until() {
        return until;
    }

    /** キーフレーム列（無ければ null）。 */
    public Keyframes keyframes() {
        return keyframes;
    }

    /** キーフレーム列の開始時刻。 */
    public long animStartTime() {
        return animStartTime;
    }

    /** 終わった後も目標と違う値に止まるか（キーフレームの {@code animation-fill-mode: forwards / both}）。 */
    public boolean holdsAfterEnd() {
        return keyframes != null && keyframes.animatedChannels != 0 && !keyframes.frames.isEmpty()
                && (keyframes.fillMode == AnimationSpec.FillMode.FORWARDS || keyframes.fillMode == AnimationSpec.FillMode.BOTH);
    }

    /** 時刻 {@code now} の値を {@code out} へ渡す。 */
    public void sample(long now, Sink out) {
        float op, tx, ty, sx, sy, rot, skew;
        int col, bg;
        if (durationMs <= 0 || mask == 0 || now >= startTime + delayMs + durationMs) {
            op = targetOp; tx = targetTx; ty = targetTy; sx = targetSx; sy = targetSy; rot = targetRot; skew = targetSkew;
            col = targetColor; bg = targetBg;
        } else if (now < startTime + delayMs) {
            op = startOp; tx = startTx; ty = startTy; sx = startSx; sy = startSy; rot = startRot; skew = startSkew;
            col = startColor; bg = startBg;
        } else {
            float t = EasingFunction.apply((float) (now - (startTime + delayMs)) / durationMs, easing);
            op = lerp(startOp, targetOp, t);
            tx = lerp(startTx, targetTx, t);
            ty = lerp(startTy, targetTy, t);
            sx = lerp(startSx, targetSx, t);
            sy = lerp(startSy, targetSy, t);
            rot = lerp(startRot, targetRot, t);
            skew = lerp(startSkew, targetSkew, t);
            col = lerpColor(startColor, targetColor, t);
            bg = lerpColor(startBg, targetBg, t);
        }
        Keyframes k = keyframes;
        if (k != null && !k.frames.isEmpty() && k.animatedChannels != 0) {
            float pct = AnimationTiming.progressPct(k.durationMs, k.delayMs, k.iterationCount, k.direction, k.fillMode, now - animStartTime);
            if (!Float.isNaN(pct)) {
                AnimationSpec.Keyframe f0 = k.frames.getFirst(), f1 = k.frames.getLast();
                for (int i = 0; i < k.frames.size() - 1; i++) {
                    AnimationSpec.Keyframe cur = k.frames.get(i), next = k.frames.get(i + 1);
                    if (pct >= cur.pct() && pct <= next.pct()) {
                        f0 = cur;
                        f1 = next;
                        break;
                    }
                }
                float span = f1.pct() - f0.pct();
                float t = EasingFunction.apply(span > 0f ? Math.clamp((pct - f0.pct()) / span, 0f, 1f) : 0f, k.easing);
                // @keyframes で宣言されたチャネルだけを上書きし、他のチャネルの遷移を潰さない
                if ((k.animatedChannels & AnimationSpec.CH_OPACITY) != 0) op = lerp(f0.op(), f1.op(), t);
                if ((k.animatedChannels & AnimationSpec.CH_TRANSFORM) != 0) {
                    tx = lerp(f0.tx(), f1.tx(), t);
                    ty = lerp(f0.ty(), f1.ty(), t);
                    sx = lerp(f0.sx(), f1.sx(), t);
                    sy = lerp(f0.sy(), f1.sy(), t);
                    rot = lerp(f0.rot(), f1.rot(), t);
                    skew = lerp(f0.skew(), f1.skew(), t);
                }
                if ((k.animatedChannels & AnimationSpec.CH_COLOR) != 0) col = lerpColor(f0.color(), f1.color(), t);
                if ((k.animatedChannels & AnimationSpec.CH_BG_COLOR) != 0) bg = lerpColor(f0.bgColor(), f1.bgColor(), t);
            }
        }
        out.set(op, tx, ty, sx, sy, rot, skew, col, bg);
    }

    /** {@code transition-property} の指定をチャネルのビットにする（null・空は全部。{@code none} は 0）。 */
    public static int transitionMask(String propSpec) {
        if (propSpec == null) return ALL_CHANNELS;
        int len = propSpec.length();
        int i = 0;
        while (i < len && (propSpec.charAt(i) == ',' || Character.isWhitespace(propSpec.charAt(i)))) i++;
        if (i == len) return ALL_CHANNELS;
        int mask = 0;
        while (i < len) {
            int start = i;
            while (i < len) {
                char c = propSpec.charAt(i);
                if (c == ',' || Character.isWhitespace(c)) break;
                i++;
            }
            int tokLen = i - start;
            if (tokLen == 4 && propSpec.regionMatches(true, start, "none", 0, 4)) return 0;
            if (tokLen == 3 && propSpec.regionMatches(true, start, "all", 0, 3)) return ALL_CHANNELS;
            mask |= channelOf(propSpec, start, tokLen);
            while (i < len && (propSpec.charAt(i) == ',' || Character.isWhitespace(propSpec.charAt(i)))) i++;
        }
        return mask;
    }

    private static int channelOf(String s, int start, int len) {
        return switch (len) {
            case 5 -> s.regionMatches(true, start, "color", 0, 5) ? AnimationSpec.CH_COLOR
                    : (s.regionMatches(true, start, "scale", 0, 5) ? AnimationSpec.CH_TRANSFORM : 0);
            case 6 -> (s.regionMatches(true, start, "border", 0, 6)) ? AnimationSpec.CH_BG_COLOR
                    : (s.regionMatches(true, start, "rotate", 0, 6) ? AnimationSpec.CH_TRANSFORM : 0);
            case 7 -> s.regionMatches(true, start, "opacity", 0, 7) ? AnimationSpec.CH_OPACITY : 0;
            case 9 -> (s.regionMatches(true, start, "transform", 0, 9) || s.regionMatches(true, start, "translate", 0, 9))
                    ? AnimationSpec.CH_TRANSFORM : 0;
            case 10 -> s.regionMatches(true, start, "background", 0, 10) ? AnimationSpec.CH_BG_COLOR : 0;
            case 12 -> s.regionMatches(true, start, "border-color", 0, 12) ? AnimationSpec.CH_BG_COLOR : 0;
            case 16 -> (s.regionMatches(true, start, "background-color", 0, 16)
                    || s.regionMatches(true, start, "border-top-color", 0, 16)) ? AnimationSpec.CH_BG_COLOR : 0;
            case 17 -> s.regionMatches(true, start, "border-left-color", 0, 17) ? AnimationSpec.CH_BG_COLOR : 0;
            case 18 -> s.regionMatches(true, start, "border-right-color", 0, 18) ? AnimationSpec.CH_BG_COLOR : 0;
            case 19 -> s.regionMatches(true, start, "border-bottom-color", 0, 19) ? AnimationSpec.CH_BG_COLOR : 0;
            default -> 0;
        };
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    private static int lerpColor(int c1, int c2, float t) {
        if (c1 == c2) return c1;
        float a1 = ((c1 >>> 24) & 0xFF) / 255f, r1 = ((c1 >>> 16) & 0xFF) / 255f, g1 = ((c1 >>> 8) & 0xFF) / 255f, b1 = (c1 & 0xFF) / 255f;
        float a2 = ((c2 >>> 24) & 0xFF) / 255f, r2 = ((c2 >>> 16) & 0xFF) / 255f, g2 = ((c2 >>> 8) & 0xFF) / 255f, b2 = (c2 & 0xFF) / 255f;
        int a = Math.round(lerp(a1, a2, t) * 255f) & 0xFF;
        int r = Math.round(lerp(r1, r2, t) * 255f) & 0xFF;
        int g = Math.round(lerp(g1, g2, t) * 255f) & 0xFF;
        int b = Math.round(lerp(b1, b2, t) * 255f) & 0xFF;
        return (a << 24) | (r << 16) | (g << 8) | b;
    }
}
