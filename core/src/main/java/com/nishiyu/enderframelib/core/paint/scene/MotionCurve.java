package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.css.AnimationTiming;
import com.nishiyu.enderframelib.core.css.PropertyRegistry;
import com.nishiyu.enderframelib.core.css.model.AnimationSpec;
import com.nishiyu.enderframelib.core.css.model.EasingFunction;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.PoseScratch;
import com.nishiyu.enderframelib.core.paint.model.TransformValue;

import java.util.List;

/**
 * 1 つの節の補間の不変の曲線（M3d-5・M3d-6。計画書 §3.5a）: 遷移の始点と目標（算出値）・時刻・長さ・イージングと、キーフレームの開始時刻。
 * 時刻を与えると値が決まる純粋な関数で、スタイルが変わるたびに新しい曲線に替える（書き換えない）。
 *
 * <p><b>算出値で持つ</b>（M3d-6）: 曲線はスタイルの解決の段の新旧の {@code Style} から作るので、箱の大きさを知らない。変形は 4 つのプロパティの
 * 関数の列のまま持ち（{@link TransformValue}）、引くときに読み手が渡す箱の大きさで解いて関数ごとに補間する（CSS Transforms 1 §9。M9-4 ⑤。
 * 以前は移動・回転・拡大・せん断の 6 つの数〈平行移動は箱の大きさ 3 通りで解いた 1 次式〉へ潰して数ごとに補間した）。</p>
 *
 * <p><b>引き方</b>: 遷移は「静的な値 +（今の値 − 目標）」で引く（{@link #sampleAnchor}・{@link #sampleItem}）。静的な値は読み手の錨・項目が持つ
 * ので、終わった時刻には静的な値そのものになる。キーフレームの値は、読み手の錨・項目が持つ解決済みの {@link AnimationSpec}（箱の大きさで解いた
 * 値）を、この曲線の開始時刻で引く。読み手（走査器・当たり判定・CSSOM）はそれぞれの時刻で同じ曲線を引く。</p>
 */
public final class MotionCurve {
    /** 値の受け手（不透明度・変形の 6 つ・文字色・背景色）。 */
    @FunctionalInterface
    public interface Sink {
        void set(float opacity, float tx, float ty, float sx, float sy, float rotateDeg, float skewDeg, int color, int bgColor);

        /** 変形を掛け合わせる作業域（走査の受け手は 1 つを持ち回す。既定は引くたびに作る）。 */
        default PoseScratch scratch() {
            return new PoseScratch();
        }
    }

    /** 全部のチャネル（{@code transition-property} の既定）。 */
    public static final int ALL_CHANNELS = AnimationSpec.CH_OPACITY | AnimationSpec.CH_TRANSFORM | AnimationSpec.CH_COLOR
            | AnimationSpec.CH_BG_COLOR;

    /**
     * 補間するプロパティの算出値（不変）。変形は 4 つのプロパティの関数の列のまま持ち（{@link TransformValue}。M9-4 ⑤）、引くときに箱の大きさで
     * 解いて関数ごとに補間する。
     */
    public static final class Values {
        public final float opacity;
        public final TransformValue transform;
        public final int color, bgColor;

        public Values(float opacity, TransformValue transform, int color, int bgColor) {
            this.opacity = opacity;
            this.transform = transform != null ? transform : TransformValue.NONE;
            this.color = color;
            this.bgColor = bgColor;
        }

        /** 補間する値が全部同じか。 */
        public boolean same(Values o) {
            return Float.compare(opacity, o.opacity) == 0 && transform.sameAs(o.transform) && color == o.color && bgColor == o.bgColor;
        }

        /** {@code a} から {@code b} へ {@code t}（0〜1）だけ進んだ値。{@code mask} に無いチャネルは {@code b}。 */
        static Values mix(Values a, Values b, float t, int mask) {
            if (a == b || t >= 1f) return b;
            return new Values((mask & AnimationSpec.CH_OPACITY) != 0 ? lerp(a.opacity, b.opacity, t) : b.opacity,
                    (mask & AnimationSpec.CH_TRANSFORM) != 0 ? TransformValue.between(a.transform, b.transform, t) : b.transform,
                    (mask & AnimationSpec.CH_COLOR) != 0 ? lerpColor(a.color, b.color, t) : b.color,
                    (mask & AnimationSpec.CH_BG_COLOR) != 0 ? lerpColor(a.bgColor, b.bgColor, t) : b.bgColor);
        }
    }

    private final Values start, target;
    private final long startTime;
    private final int durationMs, delayMs, mask;
    private final String easing;
    /** {@link #easing} の制御点（作るときに 1 度だけ読む。{@link EasingFunction#controlPoints}）。 */
    private final float[] easingPoints;
    /** キーフレームの時間の指定（無ければ null）と、その出所（{@code @keyframes} の実体。別の実体になれば始め直す）と開始時刻。 */
    private final AnimationTiming anim;
    private final Object animSource;
    private final long animStartTime;
    /** キーフレームを止めた時刻（{@code animation-play-state: paused}）。動いていれば {@link #RUNNING}。止めている間の経過は止めた時刻の経過のまま。 */
    private final long animPausedAt;
    /** {@link #animPausedAt} の、止めていない印。 */
    public static final long RUNNING = Long.MIN_VALUE;
    /** この時刻より前は動いている（遅延の間を含む。{@link #activeAt}）。動かない曲線は {@link Long#MIN_VALUE}。 */
    private final long until;
    /** 遷移・キーフレームのそれぞれが走っている（遅延の間を含む）終わりの時刻（無ければ {@link Long#MIN_VALUE}。{@link #stacksAt}）。 */
    private final long transitionEnd, animEnd;
    /** 遷移が実際に値を動かすチャネル（始点と目標が違う。{@code AnimationSpec.CH_*} の和。{@link #stacksAt}）。 */
    private final int moving;

    private MotionCurve(Values start, Values target, long startTime, int durationMs, int delayMs, int mask, String easing,
                        AnimationTiming anim, Object animSource, long animStartTime, long animPausedAt) {
        this.start = start;
        this.target = target;
        this.startTime = startTime;
        this.durationMs = durationMs;
        this.delayMs = delayMs;
        this.mask = mask;
        this.easing = easing != null ? easing : EasingFunction.DEFAULT_EASING;
        this.easingPoints = EasingFunction.controlPoints(this.easing);
        this.anim = anim;
        this.animSource = animSource;
        this.animStartTime = animStartTime;
        this.animPausedAt = animPausedAt;
        long tEnd = Long.MIN_VALUE, aEnd = Long.MIN_VALUE;
        if (durationMs > 0 && mask != 0 && start != target) tEnd = startTime + delayMs + durationMs;
        if (anim != null && animPausedAt == RUNNING) { // 止めているキーフレームは動かない（値は止めた時刻のまま。holdsAfterEnd）
            double e = Float.isInfinite(anim.iterationCount()) ? Double.POSITIVE_INFINITY
                    : (double) animStartTime + anim.delayMs() + (double) Math.max(1, anim.durationMs()) * anim.iterationCount();
            aEnd = e >= (double) Long.MAX_VALUE ? Long.MAX_VALUE : (long) Math.ceil(e);
        }
        this.transitionEnd = tEnd;
        this.animEnd = aEnd;
        this.until = Math.max(tEnd, aEnd);
        this.moving = tEnd == Long.MIN_VALUE ? 0 : movingChannels(start, target, mask);
    }

    /**
     * 目標 {@code target} へ、今の値 {@code current} から時刻 {@code now} に始める曲線。遷移の対象のチャネルは {@code mask}
     * （{@link #transitionMask}）で、対象でないチャネルはすぐ目標。キーフレームは {@code anim}（無ければ null。出所 {@code animSource}・開始時刻
     * {@code animStartTime}）。遷移する値もキーフレームも無ければ null（目標に止まる）。
     */
    public static MotionCurve of(Values current, Values target, long now, int durationMs, int delayMs, int mask, String easing,
                                 AnimationTiming anim, Object animSource, long animStartTime) {
        return of(current, target, now, durationMs, delayMs, mask, easing, anim, animSource, animStartTime, RUNNING);
    }

    /** {@link #of} の、キーフレームを時刻 {@code animPausedAt} から止めている（{@link #RUNNING} なら動いている）版。 */
    public static MotionCurve of(Values current, Values target, long now, int durationMs, int delayMs, int mask, String easing,
                                 AnimationTiming anim, Object animSource, long animStartTime, long animPausedAt) {
        boolean runs = durationMs > 0 && mask != 0 && current != null && !runsNothing(current, target, mask);
        if (!runs && anim == null) return null;
        return new MotionCurve(runs ? current : target, target, now, runs ? durationMs : 0, runs ? delayMs : 0, runs ? mask : 0, easing,
                anim, animSource, animStartTime, anim != null ? animPausedAt : RUNNING);
    }

    private static boolean runsNothing(Values a, Values b, int mask) {
        return Values.mix(a, b, 0f, mask).same(b);
    }

    /** 目標の算出値。 */
    public Values target() {
        return target;
    }

    /** 時刻 {@code now} の遷移の算出値（キーフレームは含めない。途中で目標が変わったときの次の曲線の始点）。 */
    public Values valuesAt(long now) {
        float k = remaining(now);
        return k <= 0f ? target : Values.mix(start, target, 1f - k, mask);
    }

    /**
     * 時刻 {@code now} に補間の値が効いているチャネル（{@code AnimationSpec.CH_*} の和）: 遷移の途中（遅延の間を含む）の対象と、キーフレーム
     * {@code spec}（節の錨の解決済みの値。無ければ null）が値を出している間の、宣言されたチャネル。CSSOM の算出値（{@code getComputedStyle}）が、
     * 止まった値の代わりに補間の値を返すプロパティを決める。
     */
    public int channelsAt(long now, AnimationSpec spec) {
        int ch = remaining(now) > 0f ? mask : 0;
        if (anim != null && spec != null && spec.animatedChannels() != 0 && !spec.frames().isEmpty()
                && !Float.isNaN(AnimationTiming.progressPct(spec.durationMs(), spec.delayMs(), spec.iterationCount(), spec.direction(),
                spec.fillMode(), animElapsed(now)))) ch |= spec.animatedChannels();
        return ch;
    }

    /**
     * 曲線が動かしうるチャネル（{@code AnimationSpec.CH_*} の和。時刻に依らない）: 遷移の対象と、キーフレーム {@code spec}（節の錨の解決済みの
     * 値。無ければ null）が宣言したチャネル。層割り（{@link Layerization}。M3g-1）が合成の理由を決める。
     */
    public int channels(AnimationSpec spec) {
        int ch = durationMs > 0 ? mask : 0;
        if (anim != null && spec != null && !spec.isEmpty()) ch |= spec.animatedChannels();
        return ch;
    }

    /**
     * 曲線が変形に取らせうる拡大率の絶対値の最大（遷移の始点と目標・キーフレーム {@code spec} の値。変形を動かさなければ 0）。層を画素にする倍率は
     * 補間の最大の拡大で決める（Chrome と同じ。拡大した途中で画素が粗くならない。M3g-1）。
     */
    public float maxScale(AnimationSpec spec) {
        float m = 0f;
        if (durationMs > 0 && (mask & AnimationSpec.CH_TRANSFORM) != 0) m = Math.max(start.transform.maxScale(), target.transform.maxScale());
        if (anim != null && spec != null && !spec.isEmpty() && spec.transforms() != null) {
            float product = 1f; // プロパティごとの最大の積（合成の拡大率の上の見積もり）
            PoseScratch ps = new PoseScratch();
            for (double[][] values : spec.transforms().values()) {
                float most = 0f;
                for (double[] v : values) most = Math.max(most, ps.reset().then(v).maxScale());
                product *= most;
            }
            m = Math.max(m, product);
        }
        return m;
    }

    /** {@link #reach} が補間の進みを刻む数（区間ごと）。刻みの間は 16 等分の 1 つ分（22.5° 回る弦）で、広げる 5% に収まる。 */
    private static final int REACH_STEPS = 16;

    /**
     * 変形の値が補間の全部の時刻に取りうる範囲（M3g-5 ②。保つ層の動く範囲を見積もる。時刻に依らない値）: 静的な値（{@code tx}〜{@code skew}。
     * {@code w}・{@code h} は箱の大きさ）と、遷移とキーフレーム {@code spec} の姿勢を、緩急の行き過ぎ（{@code cubic-bezier} の y が 0〜1 を出る分）
     * まで含めて覆う。{@code out} へ {@code {txLo, txHi, tyLo, tyHi, sxLo, sxHi, syLo, syHi, rotLo, rotHi, skewLo, skewHi}} を書く。
     * {@code ps} は掛け合わせの作業域（走査器が持ち回す）。
     *
     * <p>関数ごとの補間（M9-4 ⑤）では途中の姿勢が両端の値の間に収まらない（{@code rotate(0→360deg) translateX(100px)} の平行移動は ±100px を
     * 回る）ので、進みを区間ごとに {@link #REACH_STEPS} に刻んで姿勢を引き、刻みの間の分だけ広げる。</p>
     */
    public void reach(AnimationSpec spec, float tx, float ty, float sx, float sy, float rot, float skew, float w, float h, PoseScratch ps,
                      float[] out) {
        still(tx, ty, sx, sy, rot, skew, out);
        boolean moves = false;
        if (durationMs > 0 && (mask & AnimationSpec.CH_TRANSFORM) != 0 && start.transform != target.transform) {
            float[] e = EasingFunction.outputRange(easing); // 進みは 緩急の値（0〜1 を出うる）
            float lo = Math.min(0f, e[0]), hi = Math.max(1f, e[1]);
            float[] g = target.transform.applyTo(ps.reset(), w, h).trs();
            float g0 = g[0], g1 = g[1], g2 = g[2], g3 = g[3], g4 = g[4], g5 = g[5];
            for (int i = 0; i <= REACH_STEPS; i++) {
                TransformValue.mixInto(start.transform, target.transform, lo + (hi - lo) * i / REACH_STEPS, w, h, ps.reset());
                float[] cur = ps.trs();
                widenPose(out, tx + cur[0] - g0, ty + cur[1] - g1, sx + cur[2] - g2, sy + cur[3] - g3, rot + cur[4] - g4, skew + cur[5] - g5);
            }
            moves = true;
        }
        if (anim != null && spec != null && (spec.animatedChannels() & AnimationSpec.CH_TRANSFORM) != 0 && spec.transforms() != null) {
            AnimationSpec.TransformTrack k = spec.transforms();
            float[] cp = easingOf(spec);
            widenKeyframe(out, k, 0f, cp, ps);
            float cur = 0f;
            while (cur < 100f) { // 全てのプロパティの段の位置で区切った区間ごとに刻む（区間を作らずに次の段を探す）
                float next = 100f;
                for (float[] pcts : k.pcts()) for (float p : pcts) if (p > cur && p < next) next = p;
                for (int i = 1; i <= REACH_STEPS; i++) widenKeyframe(out, k, cur + (next - cur) * i / REACH_STEPS, cp, ps);
                cur = next;
            }
            moves = true; // 緩急の行き過ぎは刻んだ進みの緩急が通る
        }
        if (!moves) return;
        // 刻みの間の分（回る平行移動の弦と、緩急の行き過ぎ）だけ広げる
        for (int c = 0; c < 6; c++) {
            float lo = out[2 * c], hi = out[2 * c + 1];
            float pad = (hi - lo) * 0.05f + (c < 2 ? 0.5f : 0f);
            out[2 * c] = lo - pad;
            out[2 * c + 1] = hi + pad;
        }
    }

    /** キーフレーム {@code spec} の緩急の制御点（1 回の標本・見積もりで 1 度だけ読む。{@link EasingFunction#controlPoints}）。 */
    private static float[] easingOf(AnimationSpec spec) {
        return EasingFunction.controlPoints(spec.easing());
    }

    private static void widenKeyframe(float[] out, AnimationSpec.TransformTrack k, float pct, float[] easing, PoseScratch ps) {
        float[] p = keyframePose(k, pct, easing, ps);
        widenPose(out, p[0], p[1], p[2], p[3], p[4], p[5]);
    }

    /** 動かない変形の範囲（{@link #reach} の形。どの値も幅 0）。 */
    public static void still(float tx, float ty, float sx, float sy, float rot, float skew, float[] out) {
        out[0] = out[1] = tx;
        out[2] = out[3] = ty;
        out[4] = out[5] = sx;
        out[6] = out[7] = sy;
        out[8] = out[9] = rot;
        out[10] = out[11] = skew;
    }

    private static void widenPose(float[] out, float tx, float ty, float sx, float sy, float rot, float skew) {
        widen(out, 0, tx);
        widen(out, 1, ty);
        widen(out, 2, sx);
        widen(out, 3, sy);
        widen(out, 4, rot);
        widen(out, 5, skew);
    }

    private static void widen(float[] out, int c, float x) {
        out[2 * c] = Math.min(out[2 * c], x);
        out[2 * c + 1] = Math.max(out[2 * c + 1], x);
    }

    /**
     * 時刻 {@code now} に {@code transform}・{@code opacity} を動かす補間が current か in effect か（M3g-7。走っている補間の重ねの文脈）:
     * 遷移が値を動かす変形・不透明度を遅延の間を含めて走らせているか、変形・不透明度を宣言したキーフレーム（{@code keyframesStack}。
     * {@code @keyframes} の宣言から呼び手が決める）が走っている（遅延の間を含む）か、終わった・止めた値に止まっている（{@link #holdsAfterEnd}）。
     * 色だけの遷移、{@code transition: all} で値の変わらない変形は数えない。
     */
    public boolean stacksAt(long now, boolean keyframesStack) {
        if ((moving & (AnimationSpec.CH_TRANSFORM | AnimationSpec.CH_OPACITY)) != 0 && now < transitionEnd) return true;
        return anim != null && keyframesStack && (now < animEnd || holdsAfterEnd());
    }

    /** {@link #stacksAt} の答えが {@code now} の後に変わりうる最初の時刻（無ければ {@link Long#MAX_VALUE}）。 */
    public long stackingChangeAfter(long now) {
        long t = Long.MAX_VALUE;
        if (transitionEnd > now) t = transitionEnd;
        if (animEnd > now && animEnd < t) t = animEnd;
        return t;
    }

    /** 遷移 {@code mask} のうち、始点 {@code a} と目標 {@code b} で値が違うチャネル。 */
    private static int movingChannels(Values a, Values b, int mask) {
        int ch = 0;
        if ((mask & AnimationSpec.CH_OPACITY) != 0 && Float.compare(a.opacity, b.opacity) != 0) ch |= AnimationSpec.CH_OPACITY;
        if ((mask & AnimationSpec.CH_TRANSFORM) != 0 && !a.transform.sameAs(b.transform)) ch |= AnimationSpec.CH_TRANSFORM;
        if ((mask & AnimationSpec.CH_COLOR) != 0 && a.color != b.color) ch |= AnimationSpec.CH_COLOR;
        if ((mask & AnimationSpec.CH_BG_COLOR) != 0 && a.bgColor != b.bgColor) ch |= AnimationSpec.CH_BG_COLOR;
        return ch;
    }

    /** このフレームの前の値（時刻 {@code now}）で動いているか（遅延の間を含む）。 */
    public boolean activeAt(long now) {
        return now < until;
    }

    /** この時刻より前は動いている（動かない曲線は {@link Long#MIN_VALUE}）。 */
    public long until() {
        return until;
    }

    /** キーフレームの時間の指定（無ければ null）。 */
    public AnimationTiming animation() {
        return anim;
    }

    /** キーフレームの出所（{@code @keyframes} の実体。無ければ null）。 */
    public Object animationSource() {
        return animSource;
    }

    /** キーフレームの開始時刻（止めていた間の分だけ後ろへずらした時刻）。 */
    public long animStartTime() {
        return animStartTime;
    }

    /** キーフレームを止めた時刻（動いていれば {@link #RUNNING}）。 */
    public long animPausedAt() {
        return animPausedAt;
    }

    /** 時刻 {@code now} のキーフレームの経過（止めている間は止めた時刻の経過）。 */
    private long animElapsed(long now) {
        return (animPausedAt != RUNNING ? animPausedAt : now) - animStartTime;
    }

    /**
     * 動いていなくても目標と違う値に止まるか（キーフレームの {@code animation-fill-mode: forwards / both} の終わった後と、
     * {@code animation-play-state: paused} で止めている間）。
     */
    public boolean holdsAfterEnd() {
        return anim != null && (animPausedAt != RUNNING
                || anim.fillMode() == AnimationSpec.FillMode.FORWARDS || anim.fillMode() == AnimationSpec.FillMode.BOTH);
    }

    /** 目標までの残り（1 = 始点、0 = 目標。遷移が無い・終わったら 0）。 */
    private float remaining(long now) {
        if (durationMs <= 0 || mask == 0 || now >= startTime + delayMs + durationMs) return 0f;
        if (now < startTime + delayMs) return 1f;
        return 1f - EasingFunction.applyPoints((float) (now - (startTime + delayMs)) / durationMs, easingPoints);
    }

    /**
     * 節の錨 {@code el}（静的な不透明度・変形と、箱の大きさ・解決済みのキーフレームを持つ）の時刻 {@code now} の値を {@code out} へ渡す。
     * 色は錨の静的な値のまま。
     */
    public void sampleAnchor(long now, PaintItem el, Sink out) {
        sample(now, el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(), el.bgColor(),
                el.width(), el.height(), el.animDef(), true, false, out);
    }

    /**
     * 節の部品 {@code el}（背景・文字など）の時刻 {@code now} の値を {@code out} へ渡す。遷移は色だけ（不透明度と変形は節の錨が持つ）で、
     * 部品が遷移を受ける（{@code transitionDuration() > 0}）ときだけ足す。{@code keyframesOnly} なら遷移を足さない（祖先の曲線で文字色の
     * キーフレームだけを引く）。
     */
    public void sampleItem(long now, PaintItem el, boolean keyframesOnly, Sink out) {
        sample(now, el.opacity(), el.translateX(), el.translateY(), el.scaleX(), el.scaleY(), el.rotate(), el.skew(), el.color(), el.bgColor(),
                el.width(), el.height(), el.animDef(), false, !keyframesOnly && el.transitionDuration() > 0, out);
    }

    /**
     * 静的な値（{@code op}〜{@code bg}。{@code w}・{@code h} は箱の大きさ）に遷移の残りを足し、キーフレーム {@code spec}（無ければ null）を重ねて
     * {@code out} へ渡す。{@code geometry} なら不透明度と変形の遷移を、{@code colors} なら色の遷移を足す。
     */
    public void sample(long now, float op, float tx, float ty, float sx, float sy, float rot, float skew, int col, int bg, float w, float h,
                       AnimationSpec spec, boolean geometry, boolean colors, Sink out) {
        sample(now, op, tx, ty, sx, sy, rot, skew, col, bg, w, h, spec, geometry, colors, out, null, out.scratch());
    }

    /**
     * 静的な姿勢に遷移の残りとキーフレーム {@code spec} を重ねた今の姿勢 {@code {tx, ty, sx, sy, rotateDeg, skewDeg}} を {@code out6} へ書く
     * （{@code ps} は変形を掛け合わせる作業域。当たり判定の作業域が持ち回す）。
     */
    public void pose(long now, float tx, float ty, float sx, float sy, float rot, float skew, float w, float h, AnimationSpec spec, float[] out6,
                     PoseScratch ps) {
        sample(now, 1f, tx, ty, sx, sy, rot, skew, 0, 0, w, h, spec, true, false, null, out6, ps);
    }

    private void sample(long now, float op, float tx, float ty, float sx, float sy, float rot, float skew, int col, int bg, float w, float h,
                        AnimationSpec spec, boolean geometry, boolean colors, Sink out, float[] out6, PoseScratch ps) {
        float k = remaining(now);
        if (k > 0f) {
            if (geometry) {
                if ((mask & AnimationSpec.CH_OPACITY) != 0) op += (start.opacity - target.opacity) * k;
                if ((mask & AnimationSpec.CH_TRANSFORM) != 0 && start.transform != target.transform) {
                    // 関数ごとに補間した今の姿勢と目標の姿勢の差（M9-4 ⑤。静的な値は目標の姿勢）
                    float[] tgt = target.transform.applyTo(ps.reset(), w, h).trs();
                    tx -= tgt[0];
                    ty -= tgt[1];
                    sx -= tgt[2];
                    sy -= tgt[3];
                    rot -= tgt[4];
                    skew -= tgt[5];
                    TransformValue.mixInto(start.transform, target.transform, 1f - k, w, h, ps.reset());
                    float[] cur = ps.trs();
                    tx += cur[0];
                    ty += cur[1];
                    sx += cur[2];
                    sy += cur[3];
                    rot += cur[4];
                    skew += cur[5];
                }
            }
            if (colors) {
                if ((mask & AnimationSpec.CH_COLOR) != 0) col = offsetColor(col, start.color, target.color, k);
                if ((mask & AnimationSpec.CH_BG_COLOR) != 0) bg = offsetColor(bg, start.bgColor, target.bgColor, k);
            }
        }
        if (anim != null && spec != null && spec.animatedChannels() != 0 && !spec.frames().isEmpty()) {
            float pct = AnimationTiming.progressPct(spec.durationMs(), spec.delayMs(), spec.iterationCount(), spec.direction(), spec.fillMode(),
                    animElapsed(now));
            if (!Float.isNaN(pct)) {
                List<AnimationSpec.Keyframe> frames = spec.frames(); // 進行度の順（AnimationSpec が並べる）
                AnimationSpec.Keyframe f0 = frames.getFirst(), f1 = frames.getLast();
                for (int i = 0; i < frames.size() - 1; i++) {
                    AnimationSpec.Keyframe cur = frames.get(i), next = frames.get(i + 1);
                    if (pct >= cur.pct() && pct <= next.pct()) {
                        f0 = cur;
                        f1 = next;
                        break;
                    }
                }
                float span = f1.pct() - f0.pct();
                float[] cp = easingOf(spec);
                float t = EasingFunction.applyPoints(span > 0f ? Math.clamp((pct - f0.pct()) / span, 0f, 1f) : 0f, cp);
                int ch = spec.animatedChannels();
                // @keyframes で宣言されたチャネルだけを上書きし、他のチャネルの遷移を潰さない
                if ((ch & AnimationSpec.CH_OPACITY) != 0) op = lerp(f0.op(), f1.op(), t);
                if ((ch & AnimationSpec.CH_TRANSFORM) != 0 && spec.transforms() != null) {
                    float[] p = keyframePose(spec.transforms(), pct, cp, ps);
                    tx = p[0];
                    ty = p[1];
                    sx = p[2];
                    sy = p[3];
                    rot = p[4];
                    skew = p[5];
                }
                if ((ch & AnimationSpec.CH_COLOR) != 0) col = lerpColor(f0.color(), f1.color(), t);
                if ((ch & AnimationSpec.CH_BG_COLOR) != 0) bg = lerpColor(f0.bgColor(), f1.bgColor(), t);
            }
        }
        if (out6 != null) {
            out6[0] = tx; out6[1] = ty; out6[2] = sx; out6[3] = sy; out6[4] = rot; out6[5] = skew;
        } else {
            out.set(op, tx, ty, sx, sy, rot, skew, col, bg);
        }
    }

    /**
     * 変形のキーフレームの列 {@code k} の進行度 {@code pct}（0〜100）の姿勢: プロパティごとに、宣言したキーフレームの区間を緩急（制御点
     * {@code easing}。{@link EasingFunction#controlPoints}）で
     * 進め、関数ごとに補間して合成の順に {@code ps} へ掛ける（M9-4 ⑤）。返す配列は {@code ps} のもの。
     */
    static float[] keyframePose(AnimationSpec.TransformTrack k, float pct, float[] easing, PoseScratch ps) {
        ps.reset();
        for (int p = 0; p < 4; p++) {
            float[] pcts = k.pcts()[p];
            double[][] vs = k.values()[p];
            int n = pcts.length;
            if (n == 1 || pct <= pcts[0]) {
                ps.then(vs[0]);
                continue;
            }
            if (pct >= pcts[n - 1]) {
                ps.then(vs[n - 1]);
                continue;
            }
            int i = 0;
            while (i < n - 2 && pct > pcts[i + 1]) i++;
            float span = pcts[i + 1] - pcts[i];
            float t = EasingFunction.applyPoints(span > 0f ? Math.clamp((pct - pcts[i]) / span, 0f, 1f) : 0f, easing);
            ps.thenMix(vs[i], vs[i + 1], t);
        }
        return ps.trs();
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
            mask |= PropertyRegistry.motionChannel(propSpec, start, tokLen); // 宣言の表の .channel（M7-3b）
            while (i < len && (propSpec.charAt(i) == ',' || Character.isWhitespace(propSpec.charAt(i)))) i++;
        }
        return mask;
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /** 静的な色 {@code base} に、遷移の残り {@code k} の分（{@code start − target}）を成分ごとに足す。 */
    private static int offsetColor(int base, int start, int target, float k) {
        if (start == target) return base;
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int b = (base >>> shift) & 0xFF, s = (start >>> shift) & 0xFF, t = (target >>> shift) & 0xFF;
            int v = Math.clamp(b + Math.round((s - t) * k), 0, 255);
            out |= v << shift;
        }
        return out;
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
