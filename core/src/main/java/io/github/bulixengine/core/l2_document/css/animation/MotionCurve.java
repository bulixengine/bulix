package io.github.bulixengine.core.l2_document.css.animation;

import io.github.bulixengine.core.l2_document.css.keyword_types.AnimationSpec;
import io.github.bulixengine.core.l2_document.css.keyword_types.EasingFunction;

import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.css.property_values.transform_and_filter.TransitionTiming;
import java.util.List;

/**
 * 1 つの節の描画の側のチャネル（不透明度・変形・文字色・背景色）の補間の不変の曲線（BX-281・BX-282。計画書 §3.5a）: 遷移の始点と目標（算出値）と、
 * チャネルごとの遷移（{@link Track}: 始めた時刻・長さ・遅れ・緩急。BX-329 ①）と、キーフレームの開始時刻。時刻を与えると値が決まる純粋な関数で、
 * スタイルが変わるたびに新しい曲線に替える（書き換えない）。作るのは補間の書き手 {@link StyleAnimator} の 1 つで（{@link ChannelCurves}。
 * 表 {@link MotionTable} に載せて公開する。BX-329 ⑦）、遷移を始めるか・どの組で動かすかは他のプロパティと同じ 1 か所（{@link TransitionStarts}）が
 * 決め、色は他のプロパティと同じ式（{@link ColorParser#SRGB}。アルファを掛けて混ぜる）で混ぜる。
 *
 * <p><b>算出値で持つ</b>（BX-282）: 曲線はスタイルの解決の段の新旧の {@code Style} から作るので、箱の大きさを知らない。変形は 4 つのプロパティの
 * 関数の列のまま持ち（{@link TransformValue}）、引くときに読み手が渡す箱の大きさで解いて関数ごとに補間する（CSS Transforms 1 §9。BX-329 ⑤。
 * 以前は移動・回転・拡大・せん断の 6 つの数〈平行移動は箱の大きさ 3 通りで解いた 1 次式〉へ潰して数ごとに補間した）。</p>
 *
 * <p><b>引き方</b>: 遷移は「静的な値 +（今の値 − 目標）」で引く（{@link #sample}・{@link #sampleItem}）。静的な値は読み手の錨・項目が持つ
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

    /** チャネルの添字（{@link #tracks}）: 不透明度・変形・文字色・背景色。 */
    public static final int OPACITY = 0, TRANSFORM = 1, COLOR = 2, BG_COLOR = 3;
    /** 添字ごとのチャネルのビット（{@code AnimationSpec.CH_*}）。 */
    private static final int[] BITS = {AnimationSpec.CH_OPACITY, AnimationSpec.CH_TRANSFORM, AnimationSpec.CH_COLOR, AnimationSpec.CH_BG_COLOR};

    /** 添字 {@code c} のチャネルのビット。 */
    public static int bit(int c) {
        return BITS[c];
    }

    /**
     * 補間するプロパティの算出値（不変）。変形は 4 つのプロパティの関数の列のまま持ち（{@link TransformValue}。BX-329 ⑤）、引くときに箱の大きさで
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

        /** 添字 {@code c} のチャネルの値が {@code o} と同じか。 */
        public boolean same(Values o, int c) {
            return switch (c) {
                case OPACITY -> Float.compare(opacity, o.opacity) == 0;
                case TRANSFORM -> transform.sameAs(o.transform);
                case COLOR -> color == o.color;
                default -> bgColor == o.bgColor;
            };
        }
    }

    /**
     * 1 つのチャネルの遷移（不変。BX-329 ①）: 始めた時刻・長さ・遅れ・緩急。遅れが負なら始めた時刻に途中から進む（CSS Transitions 1 §3。以前は 0 に
     * 丸めた）。チャネルごとに持つので、別のチャネルの変化が走っている遷移の時計を始め直さない（以前は 4 つのチャネルで 1 つの時計を持ち、色が
     * 変わると不透明度の遷移も今の値から全部の長さでやり直した）。
     */
    public static final class Track {
        final double startTime;
        final int durationMs, delayMs;
        /** 緩急（スタイルの側が 1 度だけ読んだ型付きの値。BX-329 ③）。 */
        final EasingFunction easing;

        public Track(double startTime, int durationMs, int delayMs, EasingFunction easing) {
            this.startTime = startTime;
            this.durationMs = Math.max(0, durationMs);
            this.delayMs = delayMs;
            this.easing = easing != null ? easing : EasingFunction.EASE;
        }

        /** 値が目標に着く時刻。 */
        double end() {
            return startTime + delayMs + durationMs;
        }

        /** 目標までの残り（1 = 始点〈遅れの間〉、0 = 目標）。 */
        float remaining(double now) {
            double begin = startTime + delayMs;
            if (now < begin) return 1f;
            if (now >= begin + durationMs) return 0f;
            return 1f - easing.apply((float) (now - begin) / durationMs);
        }
    }

    /** 遷移の始点（チャネルごとに、そのチャネルの遷移を始めたときの値。遷移の無いチャネルは目標）と目標。 */
    private final Values start, target;
    /** チャネルごとの遷移（添字は {@link #OPACITY} ほか。無いチャネルは null）。 */
    private final Track[] tracks;
    /** 遷移を持つチャネル（{@code AnimationSpec.CH_*} の和）。 */
    private final int transitionMask;
    /** キーフレームの時間の指定（無ければ null）と、その出所（{@code @keyframes} の実体。別の実体になれば始め直す）と開始時刻。 */
    private final AnimationTiming anim;
    private final Object animSource;
    private final double animStartTime;
    /** キーフレームを止めた時刻（{@code animation-play-state: paused}）。動いていれば {@link #RUNNING}。止めている間の経過は止めた時刻の経過のまま。 */
    private final double animPausedAt;
    /** {@link #animPausedAt} の、止めていない印。 */
    public static final double RUNNING = Double.NEGATIVE_INFINITY;
    /** この時刻より前は動いている（遅延の間を含む。{@link #activeAt}）。動かない曲線は {@code Double#NEGATIVE_INFINITY}。 */
    private final double until;
    /** 遷移・キーフレームのそれぞれが走っている（遅延の間を含む）終わりの時刻（無ければ {@code Double#NEGATIVE_INFINITY}。{@link #stacksAt}）。 */
    private final double transitionEnd, animEnd;
    /** 不透明度か変形の遷移が走っている終わりの時刻（無ければ {@code Double#NEGATIVE_INFINITY}。{@link #stacksAt}）。 */
    private final double stackingEnd;

    private MotionCurve(Values start, Values target, Track[] tracks, AnimationTiming anim, Object animSource, double animStartTime,
                        double animPausedAt) {
        this.start = start;
        this.target = target;
        this.tracks = tracks;
        this.anim = anim;
        this.animSource = animSource;
        this.animStartTime = animStartTime;
        this.animPausedAt = animPausedAt;
        double tEnd = Double.NEGATIVE_INFINITY, aEnd = Double.NEGATIVE_INFINITY, sEnd = Double.NEGATIVE_INFINITY;
        int m = 0;
        for (int c = 0; c < 4; c++) {
            Track t = tracks[c];
            if (t == null) continue;
            m |= BITS[c];
            tEnd = Math.max(tEnd, t.end());
            if (c == OPACITY || c == TRANSFORM) sEnd = Math.max(sEnd, t.end());
        }
        if (anim != null && animPausedAt == RUNNING) { // 止めているキーフレームは動かない（値は止めた時刻のまま。holdsAfterEnd）
            aEnd = Float.isInfinite(anim.iterationCount()) ? Double.POSITIVE_INFINITY
                    : animStartTime + anim.delayMs() + (double) Math.max(1, anim.durationMs()) * anim.iterationCount();
        }
        this.transitionMask = m;
        this.transitionEnd = tEnd;
        this.animEnd = aEnd;
        this.stackingEnd = sEnd;
        this.until = Math.max(tEnd, aEnd);
    }

    /**
     * 目標 {@code target} へ、今の値 {@code current} から時刻 {@code now} に始める曲線（{@code mask} のチャネルが同じ長さ・遅れ・緩急で動く。試験の
     * 道具と、全部のチャネルを 1 つの時間で動かす呼び手の口）。キーフレームは {@code anim}（無ければ null。出所 {@code animSource}・開始時刻
     * {@code animStartTime}）。遷移する値もキーフレームも無ければ null（目標に止まる）。
     */
    public static MotionCurve of(Values current, Values target, double now, int durationMs, int delayMs, int mask, EasingFunction easing,
                                 AnimationTiming anim, Object animSource, double animStartTime) {
        Track[] tracks = new Track[4];
        if (durationMs > 0 && current != null) {
            Track t = new Track(now, durationMs, delayMs, easing);
            for (int c = 0; c < 4; c++) if ((mask & BITS[c]) != 0) tracks[c] = t;
        }
        return of(current != null ? current : target, target, tracks, anim, animSource, animStartTime, RUNNING);
    }

    /**
     * 始点 {@code start}・目標 {@code target}・チャネルごとの遷移 {@code tracks}（長さ 4。無いチャネルは null。始点と目標が同じチャネルの遷移は
     * 捨てる）とキーフレーム {@code anim}（時刻 {@code animPausedAt} から止めている。{@link #RUNNING} なら動いている）の曲線。遷移する値も
     * キーフレームも無ければ null（目標に止まる）。
     */
    public static MotionCurve of(Values start, Values target, Track[] tracks, AnimationTiming anim, Object animSource, double animStartTime,
                                 double animPausedAt) {
        Track[] kept = new Track[4];
        boolean any = false;
        for (int c = 0; c < 4; c++) {
            if (tracks[c] != null && !start.same(target, c)) {
                kept[c] = tracks[c];
                any = true;
            }
        }
        if (!any && anim == null) return null;
        return new MotionCurve(any ? start : target, target, kept, anim, animSource, animStartTime, anim != null ? animPausedAt : RUNNING);
    }

    /**
     * スタイルが変わったときの次の曲線（BX-329 ①。遷移の始動判定は {@code core.l2_document.css.animation.TransitionStarts} の 1 か所）: 値の変わったチャネル
     * {@code changed}（{@code CH_*} の和）は、今の値（前の曲線 {@code prev} の遷移の値。前の曲線が無ければ変化の前の値 {@code before}）から時刻
     * {@code now} に {@code specs[c]} の遷移で始め（null なら すぐ目標。{@code specs} が null なら全て null）、変わらないチャネルは前の曲線の走っている遷移を、{@code specs[c]} が
     * まだ掛かる（{@code transition-property} が挙げる）間だけ続ける（CSS Transitions 1 §3）。
     */
    public static MotionCurve next(MotionCurve prev, Values before, Values target, double now, int changed, TransitionTiming[] specs,
                                   AnimationTiming anim, Object animSource, double animStartTime, double animPausedAt) {
        Values current = prev != null ? prev.valuesAt(now) : before;
        Track[] tracks = new Track[4];
        float o = target.opacity;
        TransformValue tf = target.transform;
        int col = target.color, bg = target.bgColor;
        for (int c = 0; c < 4; c++) {
            TransitionTiming spec = specs != null ? specs[c] : null;
            Values from;
            if ((changed & BITS[c]) != 0) {
                if (spec == null || current == null) continue;
                tracks[c] = new Track(now, spec.durationMs(), spec.delayMs(), spec.easing());
                from = current;
            } else {
                Track running = prev != null ? prev.tracks[c] : null;
                if (running == null || spec == null || running.end() <= now) continue;
                tracks[c] = running;
                from = prev.start;
            }
            switch (c) {
                case OPACITY -> o = from.opacity;
                case TRANSFORM -> tf = from.transform;
                case COLOR -> col = from.color;
                default -> bg = from.bgColor;
            }
        }
        return of(new Values(o, tf, col, bg), target, tracks, anim, animSource, animStartTime, animPausedAt);
    }

    /**
     * 時刻 {@code at} に始めた遷移・キーフレームを時刻 {@code now} に始めたものに替えた曲線（止めた時刻も同じだけずらす。替えるものが無ければ
     * この曲線）。フレームの外の組み立てが始めた補間を次のフレームの時刻に始める保留の開始（{@link StyleAnimator}）と、1 回だけのフレームが
     * 組み立ての時刻に始めた補間を描く時刻に始めたものにする口（{@code FrameRender}）が使う（BX-329 ⑦）。
     */
    public MotionCurve rebased(double at, double now) {
        return rebased(at, now, null);
    }

    /** {@link #rebased(double, double)} のうち、前の曲線 {@code prior}（無ければ null）から走っていた遷移・キーフレームは替えないもの（保留の開始）。 */
    public MotionCurve rebased(double at, double now, MotionCurve prior) {
        if (at == now) return this;
        Track[] moved = new Track[4];
        boolean any = false;
        for (int c = 0; c < 4; c++) {
            Track t = tracks[c];
            if (t != null && t.startTime == at && (prior == null || prior.tracks[c] != t)) {
                moved[c] = new Track(now, t.durationMs, t.delayMs, t.easing);
                any = true;
            } else {
                moved[c] = t;
            }
        }
        double as = animStartTime, ap = animPausedAt;
        boolean ran = anim != null && prior != null && prior.anim != null && prior.anim.name().equals(anim.name()) && prior.animStartTime == animStartTime;
        if (anim != null && animStartTime == at && !ran) {
            as = now;
            if (ap != RUNNING) ap += now - at;
            any = true;
        }
        return any ? new MotionCurve(start, target, moved, anim, animSource, as, ap) : this;
    }

    /** 遷移の走っているチャネルがあるか。 */
    public boolean transitioning() {
        return transitionMask != 0;
    }

    /** 添字 {@code c} のチャネルの遷移（無ければ null）。 */
    public Track track(int c) {
        return tracks[c];
    }

    /** 目標の算出値。 */
    public Values target() {
        return target;
    }

    /** 時刻 {@code now} の遷移の算出値（キーフレームは含めない。途中で目標が変わったときの次の曲線の始点）。 */
    public Values valuesAt(double now) {
        if (transitionMask == 0) return target;
        float ko = remaining(OPACITY, now), kt = remaining(TRANSFORM, now), kc = remaining(COLOR, now), kb = remaining(BG_COLOR, now);
        if (ko <= 0f && kt <= 0f && kc <= 0f && kb <= 0f) return target;
        return new Values(ko > 0f ? lerp(start.opacity, target.opacity, 1f - ko) : target.opacity,
                kt > 0f ? TransformValue.between(start.transform, target.transform, 1f - kt) : target.transform,
                kc > 0f ? ColorParser.SRGB.mix(start.color, target.color, 1f - kc) : target.color,
                kb > 0f ? ColorParser.SRGB.mix(start.bgColor, target.bgColor, 1f - kb) : target.bgColor);
    }

    /**
     * 時刻 {@code now} に補間の値が効いているチャネル（{@code AnimationSpec.CH_*} の和）: 遷移の途中（遅延の間を含む）の対象と、キーフレーム
     * {@code spec}（節の錨の解決済みの値。無ければ null）が値を出している間の、宣言されたチャネル。CSSOM の算出値（{@code getComputedStyle}）が、
     * 止まった値の代わりに補間の値を返すプロパティを決める。
     */
    public int channelsAt(double now, AnimationSpec spec) {
        int ch = 0;
        for (int c = 0; c < 4; c++) if (remaining(c, now) > 0f) ch |= BITS[c];
        if (anim != null && spec != null && spec.animatedChannels() != 0 && !spec.frames().isEmpty()
                && !Float.isNaN(AnimationTiming.progressPct(spec.durationMs(), spec.delayMs(), spec.iterationCount(), spec.direction(),
                spec.fillMode(), animElapsed(now)))) ch |= spec.animatedChannels();
        return ch;
    }

    /**
     * 曲線が動かしうるチャネル（{@code AnimationSpec.CH_*} の和。時刻に依らない）: 遷移の対象と、キーフレーム {@code spec}（節の錨の解決済みの
     * 値。無ければ null）が宣言したチャネル。層割り（{@link Layerization}。BX-298）が合成の理由を決める。
     */
    public int channels(AnimationSpec spec) {
        int ch = transitionMask;
        if (anim != null && spec != null && !spec.isEmpty()) ch |= spec.animatedChannels();
        return ch;
    }

    /**
     * 曲線が変形に取らせうる拡大率の絶対値の最大（遷移の始点と目標・キーフレーム {@code spec} の値。変形を動かさなければ 0）。層を画素にする倍率は
     * 補間の最大の拡大で決める（Chrome と同じ。拡大した途中で画素が粗くならない。BX-298）。
     */
    public float maxScale(AnimationSpec spec) {
        float m = 0f;
        if (tracks[TRANSFORM] != null) m = Math.max(start.transform.maxScale(), target.transform.maxScale());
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
     * 変形の値が補間の全部の時刻に取りうる範囲（BX-301 ②。保つ層の動く範囲を見積もる。時刻に依らない値）: 静的な値（{@code tx}〜{@code skew}。
     * {@code w}・{@code h} は箱の大きさ）と、遷移とキーフレーム {@code spec} の姿勢を、緩急の行き過ぎ（{@code cubic-bezier} の y が 0〜1 を出る分）
     * まで含めて覆う。{@code out} へ {@code {txLo, txHi, tyLo, tyHi, sxLo, sxHi, syLo, syHi, rotLo, rotHi, skewLo, skewHi}} を書く。
     * {@code ps} は掛け合わせの作業域（走査器が持ち回す）。
     *
     * <p>関数ごとの補間（BX-329 ⑤）では途中の姿勢が両端の値の間に収まらない（{@code rotate(0→360deg) translateX(100px)} の平行移動は ±100px を
     * 回る）ので、進みを区間ごとに {@link #REACH_STEPS} に刻んで姿勢を引き、刻みの間の分だけ広げる。</p>
     */
    public void reach(AnimationSpec spec, float tx, float ty, float sx, float sy, float rot, float skew, float w, float h, PoseScratch ps,
                      float[] out) {
        still(tx, ty, sx, sy, rot, skew, out);
        boolean moves = false;
        Track tt = tracks[TRANSFORM];
        if (tt != null && start.transform != target.transform) {
            float[] e = tt.easing.outputRange(); // 進みは 緩急の値（0〜1 を出うる）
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
            EasingFunction cp = spec.easing();
            widenKeyframe(out, k, 0f, cp, ps);
            widenKnots(out, k, cp, ps);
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

    /**
     * {@code linear()} の折れる点（{@link EasingFunction#knots}）の姿勢を足す: 点の間は直線なので、行き過ぎの頂点は点の上にある。刻み
     * （{@link #REACH_STEPS}）の間の尖った点を落とさない。同じ位置に 2 つの出力を書いた点は、左からの値も取る（BX-323B）。
     */
    private static void widenKnots(float[] out, AnimationSpec.TransformTrack k, EasingFunction own, PoseScratch ps) {
        for (int p = 0; p < 4; p++) {
            float[] pcts = k.pcts()[p];
            for (int i = 0; i < pcts.length - 1; i++) {
                EasingFunction e = k.easings()[p][i];
                for (float knot : (e != null ? e : own).knots()) {
                    if (knot < 0f || knot > 1f) continue;
                    float at = pcts[i] + (pcts[i + 1] - pcts[i]) * knot;
                    widenKeyframe(out, k, at, own, ps);
                    widenKeyframe(out, k, Math.max(0f, Math.nextDown(at)), own, ps);
                }
            }
        }
    }

    private static void widenKeyframe(float[] out, AnimationSpec.TransformTrack k, float pct, EasingFunction easing, PoseScratch ps) {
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
     * 時刻 {@code now} に {@code transform}・{@code opacity} を動かす補間が current か in effect か（BX-306。走っている補間の重ねの文脈）:
     * 遷移が値を動かす変形・不透明度を遅延の間を含めて走らせているか、変形・不透明度を宣言したキーフレーム（{@code keyframesStack}。
     * {@code @keyframes} の宣言から呼び手が決める）が走っている（遅延の間を含む）か、終わった・止めた値に止まっている（{@link #holdsAfterEnd}）。
     * 色だけの遷移、{@code transition: all} で値の変わらない変形は数えない。
     */
    public boolean stacksAt(double now, boolean keyframesStack) {
        if (now < stackingEnd) return true;
        return anim != null && keyframesStack && (now < animEnd || holdsAfterEnd());
    }

    /** {@link #stacksAt} の答えが {@code now} の後に変わりうる最初の時刻（無ければ {@code Double#POSITIVE_INFINITY}）。 */
    public double stackingChangeAfter(double now) {
        double t = Double.POSITIVE_INFINITY;
        if (transitionEnd > now) t = transitionEnd;
        if (animEnd > now && animEnd < t) t = animEnd;
        return t;
    }

    /** このフレームの前の値（時刻 {@code now}）で動いているか（遅延の間を含む）。 */
    public boolean activeAt(double now) {
        return now < until;
    }

    /** この時刻より前は動いている（動かない曲線は {@code Double#NEGATIVE_INFINITY}）。 */
    public double until() {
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
    public double animStartTime() {
        return animStartTime;
    }

    /** キーフレームを止めた時刻（動いていれば {@link #RUNNING}）。 */
    public double animPausedAt() {
        return animPausedAt;
    }

    /** 時刻 {@code now} のキーフレームの経過（止めている間は止めた時刻の経過）。 */
    private double animElapsed(double now) {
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

    /** チャネル {@code c} の目標までの残り（1 = 始点、0 = 目標。遷移が無い・終わったら 0）。 */
    private float remaining(int c, double now) {
        Track t = tracks[c];
        return t == null ? 0f : t.remaining(now);
    }

    /**
     * 節の部品（背景・文字など。静的な値は {@code op}〜{@code bg}、{@code w}・{@code h} は箱の大きさ、{@code spec} は解決済みのキーフレーム）の
     * 時刻 {@code now} の値を {@code out} へ渡す。遷移は色だけ（不透明度と変形は節の錨が持つ）で、部品が遷移を受ける（{@code transitions}）
     * ときだけ足す。{@code inherited} なら、この曲線は文字が色を継いだ祖先のもので、文字色の遷移とキーフレーム（{@code spec} は祖先の文字色の
     * キーフレーム）だけを引く（背景色・不透明度・変形は継がない。BX-329 ②）。
     */
    public void sampleItem(double now, float op, float tx, float ty, float sx, float sy, float rot, float skew, int col, int bg, float w, float h,
                           AnimationSpec spec, boolean inherited, boolean transitions, Sink out) {
        if (inherited) {
            float k = remaining(COLOR, now);
            if (k > 0f) col = offsetColor(col, start.color, target.color, k);
        }
        sample(now, op, tx, ty, sx, sy, rot, skew, col, bg, w, h, spec, false, !inherited && transitions, out);
    }

    /**
     * 静的な値（{@code op}〜{@code bg}。{@code w}・{@code h} は箱の大きさ）に遷移の残りを足し、キーフレーム {@code spec}（無ければ null）を重ねて
     * {@code out} へ渡す。{@code geometry} なら不透明度と変形の遷移を、{@code colors} なら色の遷移を足す。
     */
    public void sample(double now, float op, float tx, float ty, float sx, float sy, float rot, float skew, int col, int bg, float w, float h,
                       AnimationSpec spec, boolean geometry, boolean colors, Sink out) {
        sample(now, op, tx, ty, sx, sy, rot, skew, col, bg, w, h, spec, geometry, colors, out, null, out.scratch());
    }

    /**
     * 静的な姿勢に遷移の残りとキーフレーム {@code spec} を重ねた今の姿勢 {@code {tx, ty, sx, sy, rotateDeg, skewDeg}} を {@code out6} へ書く
     * （{@code ps} は変形を掛け合わせる作業域。当たり判定の作業域が持ち回す）。
     */
    public void pose(double now, float tx, float ty, float sx, float sy, float rot, float skew, float w, float h, AnimationSpec spec, float[] out6,
                     PoseScratch ps) {
        sample(now, 1f, tx, ty, sx, sy, rot, skew, 0, 0, w, h, spec, true, false, null, out6, ps);
    }

    private void sample(double now, float op, float tx, float ty, float sx, float sy, float rot, float skew, int col, int bg, float w, float h,
                        AnimationSpec spec, boolean geometry, boolean colors, Sink out, float[] out6, PoseScratch ps) {
        if (transitionMask != 0) {
            float k;
            if (geometry) {
                if ((k = remaining(OPACITY, now)) > 0f) op += (start.opacity - target.opacity) * k;
                if ((k = remaining(TRANSFORM, now)) > 0f && start.transform != target.transform) {
                    // 関数ごとに補間した今の姿勢と目標の姿勢の差（BX-329 ⑤。静的な値は目標の姿勢）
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
                if ((k = remaining(COLOR, now)) > 0f) col = offsetColor(col, start.color, target.color, k);
                if ((k = remaining(BG_COLOR, now)) > 0f) bg = offsetColor(bg, start.bgColor, target.bgColor, k);
            }
        }
        if (anim != null && spec != null && spec.animatedChannels() != 0 && !spec.frames().isEmpty()) {
            float pct = AnimationTiming.progressPct(spec.durationMs(), spec.delayMs(), spec.iterationCount(), spec.direction(), spec.fillMode(),
                    animElapsed(now));
            if (!Float.isNaN(pct)) {
                List<AnimationSpec.Keyframe> frames = spec.frames(); // 進行度の順（AnimationSpec が並べる）
                EasingFunction own = spec.easing();
                int ch = spec.animatedChannels();
                // @keyframes で宣言されたチャネルだけを上書きし、他のチャネルの遷移を潰さない。区間と緩急はチャネルごと（BX-323B）
                if ((ch & AnimationSpec.CH_OPACITY) != 0) {
                    int i = intervalStart(frames, AnimationSpec.CH_OPACITY, pct);
                    AnimationSpec.Keyframe a = frames.get(i), b = frames.get(intervalEnd(frames, AnimationSpec.CH_OPACITY, i));
                    op = lerp(a.op(), b.op(), eased(a.pct(), b.pct(), pct, a.easing(), own));
                }
                if ((ch & AnimationSpec.CH_TRANSFORM) != 0 && spec.transforms() != null) {
                    float[] p = keyframePose(spec.transforms(), pct, own, ps);
                    tx = p[0];
                    ty = p[1];
                    sx = p[2];
                    sy = p[3];
                    rot = p[4];
                    skew = p[5];
                }
                if ((ch & AnimationSpec.CH_COLOR) != 0) {
                    int i = intervalStart(frames, AnimationSpec.CH_COLOR, pct);
                    AnimationSpec.Keyframe a = frames.get(i), b = frames.get(intervalEnd(frames, AnimationSpec.CH_COLOR, i));
                    col = ColorParser.SRGB.mix(a.color(), b.color(), eased(a.pct(), b.pct(), pct, a.easing(), own));
                }
                if ((ch & AnimationSpec.CH_BG_COLOR) != 0) {
                    int i = intervalStart(frames, AnimationSpec.CH_BG_COLOR, pct);
                    AnimationSpec.Keyframe a = frames.get(i), b = frames.get(intervalEnd(frames, AnimationSpec.CH_BG_COLOR, i));
                    bg = ColorParser.SRGB.mix(a.bgColor(), b.bgColor(), eased(a.pct(), b.pct(), pct, a.easing(), own));
                }
            }
        }
        if (out6 != null) {
            out6[0] = tx; out6[1] = ty; out6[2] = sx; out6[3] = sy; out6[4] = rot; out6[5] = skew;
        } else {
            out.set(op, tx, ty, sx, sy, rot, skew, col, bg);
        }
    }

    /**
     * 変形のキーフレームの列 {@code k} の進行度 {@code pct}（0〜100）の姿勢: プロパティごとに、宣言したキーフレームの区間を、始まりの段の緩急
     * （書かなければ要素の緩急 {@code own}）で進め、関数ごとに補間して合成の順に {@code ps} へ掛ける（BX-329 ⑤）。返す配列は {@code ps} のもの。
     */
    static float[] keyframePose(AnimationSpec.TransformTrack k, float pct, EasingFunction own, PoseScratch ps) {
        ps.reset();
        for (int p = 0; p < 4; p++) {
            float[] pcts = k.pcts()[p];
            double[][] vs = k.values()[p];
            int n = pcts.length;
            if (n == 1) {
                ps.then(vs[0]);
                continue;
            }
            int i = 0;
            while (i < n - 2 && pct >= pcts[i + 1]) i++; // 段の時刻ちょうどは、その段から始まる区間
            float t = eased(pcts[i], pcts[i + 1], pct, k.easings()[p][i], own);
            if (t == 0f) ps.then(vs[i]);
            else if (t == 1f) ps.then(vs[i + 1]);
            else ps.thenMix(vs[i], vs[i + 1], t);
        }
        return ps.trs();
    }

    /**
     * 段の列 {@code frames}（進行度の順）でチャネル {@code ch} の {@code pct} を含む区間の始まりの段の位置: 進行度が {@code pct} 以下の、
     * チャネルを宣言した最後の段（段の時刻ちょうどは、その段から始まる区間。同じ進行度の段は後の宣言が勝つ）。100% は最後の区間の終わり。
     */
    private static int intervalStart(List<AnimationSpec.Keyframe> frames, int ch, float pct) {
        int start = -1;
        for (int i = 0, n = frames.size(); i < n; i++) {
            AnimationSpec.Keyframe f = frames.get(i);
            if (start >= 0 && (f.pct() > pct || f.pct() >= 100f)) break;
            if ((f.definedChannels() & ch) != 0) start = i;
        }
        return Math.max(start, 0);
    }

    /** 位置 {@code start} の段から始まるチャネル {@code ch} の区間の終わりの段の位置（次に宣言した段。同じ進行度は後の宣言）。無ければ {@code start}。 */
    private static int intervalEnd(List<AnimationSpec.Keyframe> frames, int ch, int start) {
        int end = start;
        for (int i = start + 1, n = frames.size(); i < n; i++) {
            AnimationSpec.Keyframe f = frames.get(i);
            if (end != start && f.pct() > frames.get(end).pct()) break;
            if ((f.definedChannels() & ch) != 0) end = i;
        }
        return end;
    }

    /**
     * 進行度 {@code from}〜{@code to} の区間の {@code pct} の進みに、始まりの段の緩急 {@code easing}（null は要素の緩急 {@code own}）を掛けた値。
     * 論理の側の補間（{@link MotionTable#valueAtPct}）も同じ式を使う。
     */
    static float eased(float from, float to, float pct, EasingFunction easing, EasingFunction own) {
        float span = to - from;
        return (easing != null ? easing : own).apply(span > 0f ? Math.clamp((pct - from) / span, 0f, 1f) : 0f);
    }

    private static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    /**
     * 静的な色 {@code base} に、遷移の残り {@code k} の分（アルファを掛けて混ぜた今の値 − 目標）を成分ごとに足す（静的な色が目標なら、混ぜた値
     * そのもの。BX-329 ②: 論理の側と同じ {@link ColorParser#SRGB}）。
     */
    private static int offsetColor(int base, int start, int target, float k) {
        if (start == target) return base;
        int mixed = ColorParser.SRGB.mix(start, target, 1f - k);
        if (base == target) return mixed;
        int out = 0;
        for (int shift = 0; shift < 32; shift += 8) {
            int b = (base >>> shift) & 0xFF, m = (mixed >>> shift) & 0xFF, t = (target >>> shift) & 0xFF;
            out |= Math.clamp(b + m - t, 0, 255) << shift;
        }
        return out;
    }
}
