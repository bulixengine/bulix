package io.github.bulixengine.core.l1_base.media.os_decoder;

import io.github.bulixengine.core.l1_base.primitives.Clock;

/**
 * 1 本の動画の再生の時刻（µs。計画書 §3.8 BX-216 ③⑤）。注入された {@link Clock} の進みに速さを掛けて進め、一時停止の間は止める。
 * 始まる前・位置の移動の後は、最初のフレームが揃って {@link #start} されるまで錨の時刻のまま。呼び手（{@link DemuxFeed}）のロックの中で使う。
 */
final class PlaybackClock {
    private final Clock clock;
    private boolean started, paused;
    private long anchorNanos, anchorMicros;
    private double speed = 1;

    PlaybackClock(Clock clock) {
        this.clock = clock;
    }

    boolean started() {
        return started;
    }

    boolean paused() {
        return paused;
    }

    double speed() {
        return speed;
    }

    /** 錨の時刻から進め始める（最初のフレームが揃った）。 */
    void start() {
        if (started) return;
        started = true;
        anchorNanos = clock.nanos();
    }

    /** 今の時刻。始まる前・止めている間は錨の時刻。 */
    long micros() {
        if (!started || paused) return anchorMicros;
        long elapsed = clock.nanos() - anchorNanos;
        return anchorMicros + (speed == 1 ? elapsed / 1000 : (long) (elapsed / 1000.0 * speed));
    }

    /** 時刻が {@code limit} を越えていれば {@code limit} で止め直す（復号を待つ間）。 */
    long clampTo(long limit) {
        long t = micros();
        if (t <= limit) return t;
        anchorMicros = limit;
        anchorNanos = clock.nanos();
        return limit;
    }

    void setPaused(boolean p) {
        if (p == paused) return;
        anchorMicros = micros();
        anchorNanos = clock.nanos();
        paused = p;
    }

    void setSpeed(double s) {
        if (s == speed) return;
        anchorMicros = micros();
        anchorNanos = clock.nanos();
        speed = s;
    }

    /** 位置の移動: 時刻を {@code micros} にし、次の {@link #start} まで進めない。 */
    void restartAt(long micros) {
        anchorMicros = micros;
        started = false;
    }
}
