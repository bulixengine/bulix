package com.nishiyu.enderframelib.core.media;

import com.nishiyu.enderframelib.core.net.MediaUrls;
import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * {@code <video>} の 1 本の再生。復号の口 {@link VideoSource}（ホストの公開 SPI を {@code common.VideoDecoderBridge} が写したもの）だけを読み（計画書 §3.8 M6e）、フレームを {@link Pixmap} に書く。
 *
 * <p>開く（取得と復号の準備）のと閉じるのは {@code executor} で行い、描画スレッドは {@link #update()} を呼んで新しいフレームを取り込む。
 * 流れへの呼び出しは全て 1 つのロックで直列にする（{@link VideoFeed} の約束）。開く前に受けた {@code loop} は
 * 覚えておき、開いたときに流れへ渡す。
 *
 * <p>音声は鳴らすホスト（MOD）が {@link #readAudio} で読む。鳴らさないホスト（単体の窓）は {@code drainAudio} にして、
 * 復号器が音声の空きを待って止まらないよう {@link #update()} が読み捨てる。
 */
public final class VideoPlayer implements AutoCloseable {

    private static final int DRAIN_BYTES = 16384;

    private final String url;
    private final boolean drainAudio;
    private final Executor executor;
    private final Object lock = new Object();

    private VideoFeed stream;
    private Pixmap frame;
    private ByteBuffer drain;
    private boolean hasAudio;
    private boolean attributesApplied;
    private boolean looping;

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
        this.url = url;
        this.drainAudio = drainAudio;
        this.executor = executor;
        if (decoder == null || !decoder.supported()) {
            failed = true;
            return;
        }
        executor.execute(() -> open(decoder));
    }

    /** 復号器へ渡す形: 末尾の {@code @…}（同じ動画を別々に流すための印）を外し、共有の URL を直接の取得の URL にする。 */
    static String target(String url) {
        int at = url.lastIndexOf('@');
        return MediaUrls.convertToDirectLink(at == -1 ? url : url.substring(0, at));
    }

    private void open(VideoSource decoder) {
        VideoFeed s;
        try {
            s = decoder.open(target(url));
        } catch (UnsupportedVideoException e) {
            unsupported = true; // 取得できたが、この環境では解けない形式
            s = null;
        } catch (IOException | RuntimeException | LinkageError e) {
            s = null; // 取得・復号の失敗（ネイティブの復号器が読めないことを含む）は開けなかったのと同じ
        }
        if (s == null) {
            failed = true;
            return;
        }
        synchronized (lock) {
            if (!closed) {
                try {
                    adopt(s);
                    return;
                } catch (RuntimeException e) {
                    failed = true;
                }
            }
        }
        s.close(); // 開いている間に閉じられた・寸法を読めなかった
    }

    /** 開いた流れを持ち、覚えていた {@code loop} を渡す。ロックの中で呼ぶ。 */
    private void adopt(VideoFeed s) {
        s.setLoop(looping);
        int w = s.width(), h = s.height();
        hasAudio = s.hasAudio();
        boolean video = w > 0 && h > 0 && w <= Pixmap.MAX_DIMENSION && h <= Pixmap.MAX_DIMENSION;
        if (!video && !hasAudio) throw new IllegalStateException("映像も音声も無い動画: " + w + "x" + h);
        stream = s;
        if (video) {
            frame = new Pixmap(w, h);
            width = w;
            height = h;
            initialized = true;
        }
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
            if (drainAudio && hasAudio) {
                if (drain == null) drain = ByteBuffer.allocateDirect(DRAIN_BYTES).order(ByteOrder.nativeOrder());
                // 音声は鳴らさないが、復号器が音声の空きを待って止まらないよう読み捨てる
                while (true) {
                    drain.clear();
                    if (stream.readAudio(drain, DRAIN_BYTES) <= 0) break;
                }
            }
            if (!initialized) return null;
            if (stream.readFrame(frame.pixels())) frame.markChanged();
            return frame;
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
