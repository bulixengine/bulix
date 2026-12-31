package io.github.bulixengine.core.l1_base.media;

import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoSource;
import io.github.bulixengine.platform.media.UnsupportedVideoException;
import io.github.bulixengine.core.l1_base.resource_access.MediaUrls;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.web.MediaError;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import org.jetbrains.annotations.Nullable;

/**
 * {@code <video>} の 1 本の再生。復号の口 {@link VideoSource}（ホストの公開 SPI を {@code core.l5_host.host_media.VideoDecoderBridge} が写したもの）だけを読み（計画書 §3.8 BX-261）、フレームを {@link Pixmap} に書く。
 *
 * <p>開く（取得と復号の準備）のと閉じるのは {@code executor} で行い、描画スレッドは {@link #update()} を呼んで新しいフレームを取り込む。
 * 流れへの呼び出しは全て 1 つのロックで直列にする（{@link VideoFeed} の約束）。開く前に受けた {@code loop}・一時停止・速さ・
 * 位置の移動は覚えておき、開いたときに流れへ渡す。
 *
 * <p>音声は鳴らすホスト（MOD）が {@link #readAudio} で読む。鳴らさないホスト（単体の窓）は {@code drainAudio} にして、
 * 復号器が音声の空きを待って止まらないよう {@link #update()} が読み捨てる。
 */
public final class VideoPlayer implements AutoCloseable {

    private static final int DRAIN_BYTES = 16384;

    private final String url;
    @Nullable
    private final MediaPlayback playback;
    private final Runnable settled;
    private final boolean drainAudio;
    private final Executor executor;
    private final Object lock = new Object();

    private VideoFeed stream;
    private Pixmap frame;
    private ByteBuffer drain;
    private boolean hasAudio;
    private boolean attributesApplied;
    private boolean looping;
    private boolean paused;
    private double speed = 1;
    /** 開く前に頼まれた位置の移動（無ければ −1）と、最後に受けた移動の番号（{@link MediaPlayback} の頼みを 1 度だけ行う）。 */
    private long pendingSeek = -1, seekSerial;

    private volatile int width;
    private volatile int height;
    private volatile boolean initialized;
    private volatile boolean failed;
    private volatile boolean unsupported;
    private volatile boolean closed;

    /**
     * @param drainAudio 音声を鳴らさず {@link #update()} で読み捨てるか
     * @param executor   開く・閉じる仕事を走らせる先（ネットワークの I/O を含むので描画スレッドでも論理のスレッドでもない所）
     */
    public VideoPlayer(VideoSource decoder, String url, boolean drainAudio, Executor executor) {
        this(decoder, url, drainAudio, executor, null, () -> { });
    }

    /**
     * @param playback 開いた結果を書く先（要素の再生。無ければ null。BX-397）
     * @param settled  結果を書いた後に、開いたスレッドで呼ぶ口（論理の側を起こす）
     */
    public VideoPlayer(VideoSource decoder, String url, boolean drainAudio, Executor executor, @Nullable MediaPlayback playback, Runnable settled) {
        this.playback = playback;
        this.settled = settled;
        this.url = url;
        this.drainAudio = drainAudio;
        this.executor = executor;
        if (decoder == null || !decoder.supported()) {
            failed = true;
            settle("開けない指定: " + url);
            return;
        }
        executor.execute(() -> open(decoder));
    }

    /**
     * 復号器へ渡す形: 共有の URL を直接の取得の URL にする（BX-367B で末尾の {@code @…} を「同じ動画を別々に流す印」として外すのをやめた。
     * 再生は要素ごとに別々で、{@code @} を含む URL を別の URL に替えていた）。
     */
    static String target(String url) {
        if (url.regionMatches(true, 0, "file:", 0, 5)) return url; // ローカルのファイル（ホストが線引きした実パス）はそのまま
        return MediaUrls.convertToDirectLink(url);
    }

    /** 開いた結果を要素の再生（あれば）へ書いて知らせる（{@code problem} が null なら開けた）。 */
    private void settle(@Nullable String problem) {
        if (playback != null) playback.finish(problem == null ? MediaOutcome.OPENED : new MediaOutcome(MediaError.MEDIA_ERR_SRC_NOT_SUPPORTED, problem));
        settled.run(); // 要素の再生の無い GIF の画像も、<img> が結果を待っている
    }

    private void open(VideoSource decoder) {
        VideoFeed s = null;
        String problem = null;
        boolean adopted = false;
        try {
            s = decoder.open(target(url));
            adopted = s != null && adoptUnlessClosed(s);
        } catch (UnsupportedVideoException e) {
            unsupported = true; // 取得できたが、この環境では解けない形式
            problem = e.getMessage();
        } catch (IOException | RuntimeException | LinkageError e) {
            // 取得・復号の失敗（ネイティブの復号器が読めないことを含む）は開けなかったのと同じ
            problem = e.getMessage();
        } finally {
            if (!adopted) {
                failed = !closed;
                if (s != null) s.close(); // 開いている間に閉じられた・寸法を読めなかった
            }
            if (!closed) settle(adopted ? null : problem != null ? problem : "開けない: " + url); // 閉じた再生は、開き直したときに知らせる
        }
    }

    private boolean adoptUnlessClosed(VideoFeed s) {
        synchronized (lock) {
            if (closed) return false;
            adopt(s);
            return true;
        }
    }

    /** 開いた流れを持ち、覚えていた {@code loop} を渡す。ロックの中で呼ぶ。 */
    private void adopt(VideoFeed s) {
        s.setLoop(looping);
        if (paused) s.setPaused(true);
        if (speed != 1) s.setSpeed(speed);
        if (pendingSeek >= 0) s.seek(pendingSeek);
        pendingSeek = -1;
        int w = s.width(), h = s.height();
        hasAudio = s.hasAudio();
        boolean video = w > 0 && h > 0 && w <= Pixmap.MAX_DIMENSION && h <= Pixmap.MAX_DIMENSION;
        if (!video && !hasAudio) throw new IllegalStateException("映像も音声も無い動画: " + w + "x" + h);
        if (video) {
            frame = new Pixmap(w, h);
            width = w;
            height = h;
            initialized = true;
        }
        stream = s;
    }

    /** 映像の寸法が分かり、フレームを描ける。 */
    public boolean isInitialized() {
        return initialized;
    }

    public boolean isFailed() {
        return failed;
    }

    /** 開けなかった理由が「この環境では解けない形式」（{@link UnsupportedVideoException}）。要素には「再生できない」の画を描く。 */
    public boolean isUnsupported() {
        return unsupported;
    }

    public boolean isClosed() {
        return closed;
    }

    /** 開いて、映像か音声を持つ（音声だけの動画を含む）。 */
    public boolean isOpen() {
        synchronized (lock) {
            return stream != null;
        }
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public boolean hasAudio() {
        synchronized (lock) {
            return stream != null && hasAudio;
        }
    }

    public int audioSampleRate() {
        synchronized (lock) {
            return stream != null && hasAudio ? stream.audioSampleRate() : 0;
        }
    }

    public int audioChannels() {
        synchronized (lock) {
            return stream != null && hasAudio ? stream.audioChannels() : 0;
        }
    }

    /** HTML の {@code loop}。変わったときだけ流れへ伝える（毎フレーム呼ばれる）。 */
    public void applyAttributes(boolean loop) {
        synchronized (lock) {
            if (attributesApplied && looping == loop) return;
            attributesApplied = true;
            looping = loop;
            if (stream != null) stream.setLoop(loop);
        }
    }

    /** 一時停止（{@link VideoFeed#setPaused}）。止めている間、ホストは渡した音の再生も止める。 */
    public void setPaused(boolean p) {
        synchronized (lock) {
            if (paused == p) return;
            paused = p;
            if (stream != null) stream.setPaused(p);
        }
    }

    public boolean isPaused() {
        synchronized (lock) {
            return paused;
        }
    }

    /** 位置の移動（流れの頭からの µs）。ホストは前に渡された音を捨てる。 */
    public void seek(long micros) {
        synchronized (lock) {
            if (stream != null) stream.seek(Math.max(0, micros));
            else pendingSeek = Math.max(0, micros);
        }
    }

    /** 再生の速さ（1 が等速）。 */
    public void setSpeed(double s) {
        synchronized (lock) {
            if (speed == s) return;
            speed = s;
            if (stream != null) stream.setSpeed(s);
        }
    }

    /**
     * ページの側の操作（{@link MediaPlayback}）を写す。描く拍ごとに呼ぶ。位置の移動は番号が変わったときだけ行う。
     *
     * @return 位置を動かしたら true（ホストは前に渡された音を捨てる）
     */
    public boolean control(boolean pause, double rate, long serial, long seekMicros) {
        setPaused(pause);
        setSpeed(rate);
        synchronized (lock) {
            if (serial == seekSerial) return false;
            seekSerial = serial;
        }
        seek(seekMicros);
        return true;
    }

    /** 今の再生の位置（µs）。分からなければ −1。開く前に移動を頼まれていればその位置。 */
    public long positionMicros() {
        synchronized (lock) {
            if (stream == null) return pendingSeek;
            return stream.positionMicros();
        }
    }

    /** 流れの長さ（µs）。分からなければ −1。 */
    public long durationMicros() {
        synchronized (lock) {
            return stream == null ? -1 : stream.durationMicros();
        }
    }

    /**
     * 描き続ける要る再生か（BX-351。描き直しの起床の条件）: 開いている途中（取得待ち）か、開いて一時停止でも終わりでもない。失敗・閉じた・
     * 一時停止・繰り返さずに終わった再生は起こさない。
     */
    public boolean isActive() {
        if (failed || closed) return false;
        synchronized (lock) {
            return stream == null || (!paused && !stream.isEnded());
        }
    }

    /** ページの側の操作（一時停止・位置の移動の番号）をまだ写していないか（{@link #control} が次に変えるか）。 */
    public boolean lags(boolean pause, long serial) {
        synchronized (lock) {
            return pause != paused || serial != seekSerial;
        }
    }

    /** 繰り返さずに終わりまで再生した。 */
    public boolean isEnded() {
        synchronized (lock) {
            return stream != null && stream.isEnded();
        }
    }

    /** 音声を読む（{@link VideoFeed#readAudio} と同じ形）。開いていなければ 0。 */
    public int readAudio(ByteBuffer dst, int maxBytes) {
        synchronized (lock) {
            return stream != null && hasAudio ? stream.readAudio(dst, maxBytes) : 0;
        }
    }

    /** 溜まった音声を捨てる。 */
    public void clearAudio() {
        synchronized (lock) {
            if (stream != null && hasAudio) stream.clearAudio();
        }
    }

    /**
     * 新しいフレームが届いていれば取り込む。描画スレッドから毎フレーム呼ぶ。
     *
     * @return 表示用の画素（使い回し。書き換えたときは {@code markChanged()} 済み）。まだ映像が無ければ null
     */
    public Pixmap update() {
        synchronized (lock) {
            if (closed || stream == null) return null;
            drainLocked();
            if (!initialized) return null;
            if (stream.readFrame(frame.pixels())) frame.markChanged();
            return frame;
        }
    }

    /** 出口の無い再生の音を読み捨てる（箱を描かない拍も。復号器が音の空きを待って止まらないように）。出口があれば何もしない。 */
    public void drainAudio() {
        synchronized (lock) {
            if (!closed && stream != null) drainLocked();
        }
    }

    private void drainLocked() {
        if (!drainAudio || !hasAudio) return;
        if (drain == null) drain = ByteBuffer.allocateDirect(DRAIN_BYTES).order(ByteOrder.nativeOrder());
        // 音声は鳴らさないが、復号器が音声の空きを待って止まらないよう読み捨てる
        while (true) {
            drain.clear();
            if (stream.readAudio(drain, DRAIN_BYTES) <= 0) break;
        }
    }

    /** 閉じる。流れは {@code executor} で閉じる（復号器の後始末が描画スレッドを止めない）。何度呼んでもよい。 */
    @Override
    public void close() {
        VideoFeed s;
        synchronized (lock) {
            if (closed) return;
            closed = true;
            s = stream;
            stream = null;
        }
        if (s == null) return;
        try {
            executor.execute(s::close);
        } catch (RejectedExecutionException e) {
            s.close(); // 実行器が止まっていれば、ここで閉じる
        }
    }
}
