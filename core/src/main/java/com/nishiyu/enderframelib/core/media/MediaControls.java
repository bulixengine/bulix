package com.nishiyu.enderframelib.core.media;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 1 つのビューの {@code <video>}・{@code <audio>} の再生の操作と、再生の今の様子（計画書 §3.8 M6i ⑤）。鍵は要素の {@code src}
 * （同じ {@code src} の要素は 1 本の再生を共有する。ホストの再生の持ち方と同じ）。
 *
 * <p>ページの側（{@code Element#play}・{@code #pause}・{@code #setCurrentTime}・{@code #setPlaybackRate}。論理のスレッド）が操作を書き、
 * ホスト（単体の {@code ImageProvider}・MOD の {@code WebVideo}。描く拍）が {@link #sync} で再生へ写して、位置・長さ・終わったかを書き戻す。
 * 欄は揮発の値と同期した番号だけなので、どちらのスレッドから読み書きしてもよい。
 */
public final class MediaControls {
    /** 覚える {@code src} の数の上限（越えたら忘れて、操作の無い既定の再生に戻す。ページが {@code src} を替え続けても増え続けない）。 */
    static final int MAX_ENTRIES = 256;

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    /** {@code src} の操作の欄（無ければ作る）。 */
    public Entry entry(String src) {
        Entry e = entries.get(src);
        if (e != null) return e;
        if (entries.size() >= MAX_ENTRIES) entries.clear();
        return entries.computeIfAbsent(src, k -> new Entry());
    }

    /** {@code src} の操作の欄。まだ無ければ null。 */
    public Entry find(String src) {
        return entries.get(src);
    }

    /**
     * ページの側の操作を {@code player} へ写し、再生の今の様子を書き戻す（ホストが描く拍に呼ぶ）。
     *
     * @return 位置を動かしたら true（ホストは前に渡された音を捨てる）
     */
    public boolean sync(String src, VideoPlayer player) {
        Entry e = entry(src);
        boolean moved;
        long serial, target;
        synchronized (e) {
            serial = e.seekSerial;
            target = e.seekMicros;
        }
        moved = player.control(e.paused, e.speed, serial, target);
        long pos = player.positionMicros();
        if (pos >= 0) e.positionMicros = pos;
        e.durationMicros = player.durationMicros();
        e.ended = player.isEnded();
        return moved;
    }

    /**
     * {@code player} がまだ写していないページの側の操作（一時停止・再生・位置の移動）があるか（M6a-6。ホストは写すために描く。描き直しの起床の条件）。
     * 操作の欄が無ければ false。
     */
    public boolean pending(String src, VideoPlayer player) {
        Entry e = entries.get(src);
        return e != null && player.lags(e.paused, e.seekSerial());
    }

    /** 1 つの {@code src} の操作と様子。 */
    public static final class Entry {
        private volatile boolean paused;
        private volatile double speed = 1;
        private long seekSerial, seekMicros;
        private volatile long positionMicros, durationMicros = -1;
        private volatile boolean ended;

        Entry() {}

        public boolean paused() {
            return paused;
        }

        public void setPaused(boolean p) {
            paused = p;
        }

        /** 頼んだ速さ（再生は 0.25〜4 倍に収めて使う）。 */
        public double speed() {
            return speed;
        }

        public void setSpeed(double s) {
            speed = s;
        }

        /** 位置の移動を頼む。様子の位置はすぐに目当ての位置にする（{@code currentTime} は代入した値を返す）。 */
        public void seek(long micros) {
            synchronized (this) {
                seekSerial++;
                seekMicros = Math.max(0, micros);
            }
            positionMicros = Math.max(0, micros);
            ended = false;
        }

        public long positionMicros() {
            return positionMicros;
        }

        /** 位置の移動を頼んだ回数（再生がまだ写していない頼みがあるかを見る。M6a-6）。 */
        long seekSerial() {
            synchronized (this) {
                return seekSerial;
            }
        }

        /** 長さ（µs）。分からなければ −1。 */
        public long durationMicros() {
            return durationMicros;
        }

        public boolean ended() {
            return ended;
        }
    }
}
