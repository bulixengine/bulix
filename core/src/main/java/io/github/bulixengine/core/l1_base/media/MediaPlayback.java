package io.github.bulixengine.core.l1_base.media;

/**
 * 1 つの {@code <video>}・{@code <audio>} 要素の、1 つの {@code src} の再生の操作と今の様子（BX-367B）。要素が持ち（{@code src} が替われば
 * 新しい実体に替わる）、箱を作るときに描画の値の写し（{@code DomValues#media}）へ、描画の命令（{@code VideoContent#playback}）とシーン
 * （{@code SceneVideo#playback}）へ参照のまま渡る。ホストの再生（{@link VideoPlayer}）・音の出口・保持はこの参照（{@code ==}）を鍵にする。
 * 同じ {@code src} の要素どうし・同じ {@code src} の別の文書の要素は別の実体なので、再生を分け合わない（以前は {@code src} の文字列を鍵にした
 * ビューの表 {@code MediaControls} で、同じ URL の要素が 1 本の再生を共有し、同じ URL の文書へ替えても古い再生が続いた）。
 *
 * <p>ページの側（{@code HTMLMediaElement#play}・{@code #pause}・{@code #setCurrentTime}・{@code #setPlaybackRate}。論理のスレッド）が操作を書き、
 * ホスト（{@code ImageProvider}。描く拍）が {@link #sync} で再生へ写して、位置・長さ・終わったかを書き戻す。欄は揮発の値と同期した番号だけ
 * なので、どちらのスレッドから読み書きしてもよい。</p>
 */
public final class MediaPlayback {
    private final String src;
    private final java.lang.ref.WeakReference<Object> element;
    private volatile boolean paused;
    private volatile double speed = 1;
    private long seekSerial, seekMicros;
    private volatile long positionMicros, durationMicros = -1;
    private volatile boolean ended;

    /** @param src 再生する中身の指定（要素の {@code src}。この実体が受け持つ値で、替われば要素は新しい実体を作る） */
    public MediaPlayback(String src) {
        this(src, null);
    }

    /** @param element 持ち主の要素（不透明な参照として弱く持つ。無ければ null） */
    public MediaPlayback(String src, Object element) {
        this.src = java.util.Objects.requireNonNull(src, "src");
        this.element = new java.lang.ref.WeakReference<>(element);
    }

    /** 持ち主の要素（ホストへ渡すハンドルを作るためだけの参照で、中身は読まない。無い・捨てられたなら null）。 */
    public Object element() {
        return element.get();
    }

    @org.jetbrains.annotations.Nullable
    private volatile MediaOutcome outcome;

    /** 開いた結果（まだなら null）。1 度決まれば変わらない（閉じて開き直しても、もう知らせない）。 */
    @org.jetbrains.annotations.Nullable
    public MediaOutcome outcome() {
        return outcome;
    }

    /** 失敗したか。 */
    public boolean failed() {
        MediaOutcome o = outcome;
        return o != null && o.code() != 0;
    }

    /** 開いた結果を書く（どのスレッドからでも。2 度目からは何もしない）。 */
    public synchronized void finish(MediaOutcome result) {
        if (outcome == null) outcome = result;
    }

    /** 受け持つ {@code src}。 */
    public String src() {
        return src;
    }

    /** ホストが読み替えた、開く中身の名前（まだ決めていなければ null）。 */
    @org.jetbrains.annotations.Nullable
    private volatile String name;

    /** 開く中身の名前: ホストが {@link #src} を読み替えた名前（{@code View.Builder#mediaNames}。BX-404）。決める前は {@link #src}。 */
    public String name() {
        String n = name;
        return n != null ? n : src;
    }

    /** 開く名前を決めたか。 */
    public boolean named() {
        return name != null;
    }

    /** 開く名前を決める（論理の側が、初めて箱を作るときに 1 度。再生が続く間は変えない）。 */
    public void name(String resolved) {
        if (name == null) name = java.util.Objects.requireNonNull(resolved, "name");
    }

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

    /** 長さ（µs）。分からなければ −1。 */
    public long durationMicros() {
        return durationMicros;
    }

    public boolean ended() {
        return ended;
    }

    /**
     * ホストがこの再生のために新しく開いた再生（{@link VideoPlayer}）を今の位置から続けさせる（要素を外して戻した・再生の数の上限で閉じた後に
     * 開き直したとき。頭から流し直さない）。次の {@link #sync} が位置の移動として写す。まだ進んでいない・終わった再生では何もしない。
     */
    public void reopened() {
        long at = positionMicros;
        if (at > 0 && !ended) seek(at);
    }

    /**
     * ページの側の操作を {@code player} へ写し、再生の今の様子を書き戻す（ホストが描く拍に呼ぶ）。
     *
     * @return 位置を動かしたら true（ホストは前に渡された音を捨てる）
     */
    public boolean sync(VideoPlayer player) {
        long serial, target;
        synchronized (this) {
            serial = seekSerial;
            target = seekMicros;
        }
        boolean moved = player.control(paused, speed, serial, target);
        long pos = player.positionMicros();
        if (pos >= 0) positionMicros = pos;
        durationMicros = player.durationMicros();
        ended = player.isEnded();
        return moved;
    }

    /**
     * {@code player} がまだ写していないページの側の操作（一時停止・再生・位置の移動）があるか（BX-351。ホストは写すために描く。描き直しの
     * 起床の条件）。
     */
    public boolean pending(VideoPlayer player) {
        long serial;
        synchronized (this) {
            serial = seekSerial;
        }
        return player.lags(paused, serial);
    }

    @Override
    public String toString() {
        return "MediaPlayback[" + src + "]";
    }
}
