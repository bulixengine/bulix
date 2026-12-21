package io.github.bulixengine.core.media;

import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.media.demux.MediaFormatException;
import io.github.bulixengine.core.media.demux.MediaReader;
import io.github.bulixengine.core.raster.GifAnimation;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.Objects;

/**
 * GIF を動画の流れとして時計で進める（M6f-7H-7）。取得をホストに任せた面（{@code View.Builder#videos}。MOD）では、遠くの GIF
 * （{@code <img src="https://….gif">}）がエンジンの取得を通らず復号の口へ動画として渡るので、公式の OS のデコーダは先頭が GIF なら
 * OS のデコーダを呼ばずにこれで流す（純 Java。どの OS でも同じ）。音は無い。映像は不透明の約束なので、透けた画素は黒になる。
 */
public final class GifFeed implements VideoFeed {
    /** 1 本の GIF で読む上限（画像の口の符号化した中身と同じ 20 MiB）。 */
    static final int MAX_BYTES = 20 << 20;

    private final GifAnimation anim;
    private final Clock clock;
    /** 再生の頭の時刻（ms。最初のフレームを読んだ時に決める）。 */
    private long startMs = Long.MIN_VALUE;
    /** 止めた時刻（止めていなければ −1）。 */
    private long pausedAt = -1;
    private int shown = -1;
    private boolean loop = true;

    GifFeed(GifAnimation anim, Clock clock) {
        this.anim = Objects.requireNonNull(anim);
        this.clock = Objects.requireNonNull(clock);
    }

    /** {@code r} の先頭が GIF（{@code GIF8}）か。 */
    public static boolean isGif(MediaReader r) throws IOException {
        return r.has(5) && r.u8(0) == 'G' && r.u8(1) == 'I' && r.u8(2) == 'F' && r.u8(3) == '8';
    }

    /** {@code r} の全体を GIF として読む。大きさが分からない・上限を越える・壊れていれば {@link MediaFormatException}。 */
    public static GifFeed open(MediaReader r, Clock clock) throws IOException {
        long length = r.length();
        if (length < 0) throw new MediaFormatException("GIF の大きさが分からない");
        GifAnimation anim = GifAnimation.decode(r.bytes(0, length, MAX_BYTES, "GIF"));
        if (anim == null) throw new MediaFormatException("GIF を読めない");
        return new GifFeed(anim, clock);
    }

    @Override
    public int width() {
        return anim.width();
    }

    @Override
    public int height() {
        return anim.height();
    }

    @Override
    public boolean readFrame(int[] argb) {
        long now = pausedAt >= 0 ? pausedAt : clock.millis();
        if (startMs == Long.MIN_VALUE) startMs = now;
        int index = anim.frameIndexAt(now - startMs, loop);
        if (index == shown) return false;
        int[] px = anim.frame(index).pixels(); // 事前乗算: 黒の上に置いた色は不透明にするだけ
        for (int i = 0, n = Math.min(px.length, argb.length); i < n; i++) argb[i] = px[i] | 0xFF000000;
        shown = index;
        return true;
    }

    @Override
    public boolean hasAudio() {
        return false;
    }

    @Override
    public int audioSampleRate() {
        return 0;
    }

    @Override
    public int audioChannels() {
        return 0;
    }

    @Override
    public int readAudio(ByteBuffer dst, int maxBytes) {
        return 0;
    }

    @Override
    public void clearAudio() {}

    @Override
    public void setLoop(boolean loop) {
        this.loop = loop;
    }

    @Override
    public void setPaused(boolean paused) {
        if (paused == (pausedAt >= 0)) return;
        long now = clock.millis();
        if (paused) {
            pausedAt = now;
        } else {
            if (startMs != Long.MIN_VALUE) startMs += now - pausedAt; // 止めていた間は進めない
            pausedAt = -1;
        }
    }

    @Override
    public void seek(long micros) {
        long now = pausedAt >= 0 ? pausedAt : clock.millis();
        startMs = now - Math.max(0, micros) / 1000;
        shown = -1;
    }

    @Override
    public long positionMicros() {
        if (startMs == Long.MIN_VALUE) return 0;
        long elapsed = (pausedAt >= 0 ? pausedAt : clock.millis()) - startMs;
        long total = anim.durationMs();
        if (total <= 0) return 0;
        return (loop ? elapsed % total : Math.min(elapsed, total)) * 1000;
    }

    @Override
    public long durationMicros() {
        return anim.durationMs() * 1000;
    }

    @Override
    public boolean isEnded() {
        return !loop && startMs != Long.MIN_VALUE && anim.frameCount() > 1
                && (pausedAt >= 0 ? pausedAt : clock.millis()) - startMs >= anim.durationMs();
    }

    @Override
    public void close() {}
}
