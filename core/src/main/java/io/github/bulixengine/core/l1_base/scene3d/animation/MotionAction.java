package io.github.bulixengine.core.l1_base.scene3d.animation;

import io.github.bulixengine.core.l1_base.scene3d.scene_settings.MotionClip;

/**
 * 1 つの動き {@link MotionClip} を 1 つの {@link MotionMixer} の木で再生する状態（時刻・重み・速さ・繰り返し）。時刻は
 * {@link MotionMixer#update} だけが進める。
 *
 * <p>終わりまで再生した動きと、消え切った動きは効かなくなる（{@link #reset} で初めからに戻す）。</p>
 */
public final class MotionAction {
    /** 繰り返し方。 */
    enum Loop { ONCE, REPEAT, PING_PONG }

    private final MotionMixer mixer;
    private final MotionClip clip;
    /** キーの列ごとの、動かす成分（{@link MotionMixer} の番号。ノードが見つからなければ -1）。 */
    final int[] targets;

    private boolean playing, enabled = true, paused, clamp;
    private double time, timeScale = 1, weight = 1;
    private Loop loop = Loop.REPEAT;
    private double repetitions = Double.POSITIVE_INFINITY;
    private int loops;
    /** 重みの移り変わり: {@code from} から {@code to} へ {@code fadeLength} 秒（0 なら移り変わっていない）。 */
    private double fade = 1, fadeFrom, fadeTo, fadeAt, fadeLength;

    MotionAction(MotionMixer mixer, MotionClip clip, int[] targets) {
        this.mixer = mixer;
        this.clip = clip;
        this.targets = targets;
    }

    public MotionClip clip() { return clip; }

    public void play() {
        if (playing) return;
        playing = true;
        mixer.started(this);
    }

    /** やめて初めへ戻す。ほかに動かす動きの無い成分は、動かす前の姿勢へすぐ戻る。 */
    public void stop() {
        if (playing) {
            playing = false;
            mixer.stopped(this);
        }
        reset();
    }

    /** 時刻・繰り返し・重みの移り変わりを初めへ戻す（再生しているかは変えない）。 */
    public void reset() {
        paused = false;
        enabled = true;
        time = 0;
        loops = 0;
        fade = 1;
        fadeLength = 0;
    }

    boolean playing() { return playing; }

    /** 今、時刻が進んでいるか。 */
    public boolean isRunning() { return playing && enabled && !paused && timeScale != 0; }

    public boolean isPaused() { return paused; }

    public void setPaused(boolean paused) { this.paused = paused; }

    public double getTime() { return time; }

    public void setTime(double seconds) { time = Math.min(clip.duration(), Math.max(0, seconds)); }

    public double getTimeScale() { return timeScale; }

    public void setTimeScale(double scale) { timeScale = scale; }

    public double getWeight() { return weight; }

    public void setWeight(double weight) { this.weight = weight; }

    public void loopOnce() { loop(Loop.ONCE, 1); }

    public void loopRepeat(double times) { loop(Loop.REPEAT, times); }

    public void loopPingPong(double times) { loop(Loop.PING_PONG, times); }

    private void loop(Loop loop, double times) {
        this.loop = loop;
        this.repetitions = times;
    }

    public boolean isClampWhenFinished() { return clamp; }

    public void setClampWhenFinished(boolean clamp) { this.clamp = clamp; }

    /** 重みを {@code seconds} 秒で 0 から 1 へ（{@code in}）・今の値から 0 へ移す。 */
    public void fade(boolean in, double seconds) {
        fadeFrom = in ? 0 : fade;
        fadeTo = in ? 1 : 0;
        fadeAt = 0;
        fadeLength = seconds;
        fade = seconds > 0 ? fadeFrom : fadeTo;
        if (seconds <= 0) {
            fadeLength = 0;
            if (!in) enabled = false;
        }
    }

    /** 今の重み（効いていなければ 0）。 */
    public double effectiveWeight() { return playing && enabled ? Math.max(0, weight * fade) : 0; }

    /** {@code dt} 秒進めて、読む時刻を返す（効いていなければ負）。 */
    double advance(double dt) {
        if (!enabled) return -1;
        if (fadeLength > 0) {
            fadeAt += Math.abs(dt);
            if (fadeAt >= fadeLength) {
                fade = fadeTo;
                fadeLength = 0;
                if (fade == 0) {
                    enabled = false;
                    return -1;
                }
            } else {
                fade = fadeFrom + (fadeTo - fadeFrom) * fadeAt / fadeLength;
            }
        }
        double step = paused ? 0 : dt * timeScale;
        double length = clip.duration();
        if (step != 0) {
            time += step;
            if (length <= 0) {
                time = 0;
                if (loop == Loop.ONCE) finish();
            } else if (loop == Loop.ONCE) {
                if (time >= length || time < 0) {
                    time = time < 0 ? 0 : length;
                    finish();
                }
            } else if (time >= length || time < 0) {
                double passed = Math.floor(time / length);
                if (loops + Math.abs(passed) >= repetitions) { // 最後の回の終わりに留まる
                    loops = (int) Math.max(0, Math.ceil(repetitions) - 1);
                    time = step > 0 ? length : 0;
                    finish();
                } else {
                    time -= passed * length;
                    loops = (int) ((loops + (long) Math.abs(passed)) & 0x3FFFFFFF);
                }
            }
        }
        if (!enabled) return -1;
        return loop == Loop.PING_PONG && (loops & 1) == 1 ? length - time : time;
    }

    private void finish() {
        if (clamp) paused = true;
        else enabled = false;
    }
}
