package io.github.bulixengine.core.l1_base.media;

import io.github.bulixengine.platform.media.AudioOutput;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Supplier;

/**
 * 1 本の再生（{@link VideoPlayer}）の音をホストの出口（公開の {@link AudioOutput}。BX-366C）へ流す。ビューの描く拍ごとに、動画の箱が
 * 見えているかに依らず {@link #pump} を呼ぶ（頁を開いている間は画面の外の動画も鳴り続ける。Chrome と同じ。BX-368 の実機の操作）。箱を描いた拍は
 * {@link #note} で要素の {@code muted} と位置の移動を知らせる:
 * 音の形が分かったら出口を開き、ページの一時停止を出口の停止に、位置の移動を出口の音の捨てに写し、出口が待たずに受ける分だけを読んで渡す。
 * 出口を開けない・{@code muted} の間は、復号が音の空きを待って止まらないよう読み捨てる。長く描かれなかった後（画面の外・閉じた画面）は
 * 溜まった古い音を捨ててから続ける（映像だけが先へ進んで音が遅れないように。以前は MOD の {@code WebVideo} が持っていた規則）。
 */
public final class VideoAudio implements AutoCloseable {
    private static final int CHUNK = 16384;
    /** これより長く描かれなかったら、溜まった音を捨てる（ms）。 */
    static final long STALL_MS = 500;

    private final Supplier<? extends AudioOutput> outputs;
    private AudioOutput sink;
    private boolean silent;
    private boolean paused;
    private boolean muted;
    private int frameBytes;
    private ByteBuffer buffer;
    private byte[] bytes;
    private double lastPump = Double.NEGATIVE_INFINITY;
    /** 要素の {@code muted}（箱を描いた拍・シーンが変わった拍に知らせる。描くスレッドが違ってもよい）。 */
    private volatile boolean muteAttr;
    /** 箱を描いた拍が位置を動かした（次の {@link #pump} で前に渡した音を捨てる）。 */
    private final java.util.concurrent.atomic.AtomicBoolean movedPending = new java.util.concurrent.atomic.AtomicBoolean();

    /** @param outputs 出口を作る（音を持つ動画が開いたときに 1 度だけ呼ぶ。null を返せば鳴らさない） */
    public VideoAudio(Supplier<? extends AudioOutput> outputs) {
        this.outputs = outputs;
    }

    /** 箱を描いた拍の知らせ: 位置を動かしたか（{@code MediaPlayback#sync} の戻り値）と要素の {@code muted}。 */
    public void note(boolean moved, boolean mute) {
        muteAttr = mute;
        if (moved) movedPending.set(true);
    }

    /** 要素の {@code muted}（画面の外の要素の値はシーンから。{@link #note} と同じ欄）。 */
    public void mute(boolean mute) {
        muteAttr = mute;
    }

    /**
     * @param moved {@code player} の位置を今の拍で動かしたか（{@code MediaPlayback#sync} の戻り値。{@link #note} の知らせと合わせる）
     * @param now   描く拍の時刻（ms。前の拍から {@link #STALL_MS} より空いたら溜まった音を捨てる。ビューが描かれなかった間）
     */
    public void pump(VideoPlayer player, boolean moved, double now) {
        moved |= movedPending.getAndSet(false);
        boolean mute = muteAttr;
        if (!player.hasAudio()) return;
        boolean stalled = lastPump != Double.NEGATIVE_INFINITY && now - lastPump > STALL_MS;
        lastPump = now;
        if (buffer == null) {
            buffer = ByteBuffer.allocateDirect(CHUNK).order(ByteOrder.nativeOrder());
            bytes = new byte[CHUNK];
        }
        if (stalled) player.clearAudio();
        if (sink == null && !silent) open(player);
        if (silent) {
            drain(player);
            return;
        }
        if (moved || stalled || (mute && !muted)) sink.flush();
        muted = mute;
        boolean p = player.isPaused();
        if (p != paused) {
            paused = p;
            sink.pause(p);
        }
        if (paused) return;
        if (muted) {
            drain(player);
            return;
        }
        while (true) {
            int room = sink.available();
            room -= room % frameBytes;
            if (room <= 0) return;
            buffer.clear();
            int n = player.readAudio(buffer, Math.min(room, CHUNK));
            if (n <= 0) return;
            n -= n % frameBytes;
            buffer.get(0, bytes, 0, n);
            sink.write(bytes, 0, n);
        }
    }

    /** 出口を 1 度だけ開く。開けなければ（投げても）出口を閉じ、以後は読み捨てる。 */
    private void open(VideoPlayer player) {
        silent = true;
        int rate = player.audioSampleRate(), channels = player.audioChannels();
        AudioOutput s = rate > 0 && channels > 0 ? outputs.get() : null;
        if (s == null) return;
        try {
            silent = !s.open(rate, channels);
        } finally {
            if (silent) s.close();
        }
        if (silent) return;
        sink = s;
        frameBytes = 2 * channels;
    }

    private void drain(VideoPlayer player) {
        while (true) {
            buffer.clear();
            if (player.readAudio(buffer, CHUNK) <= 0) return;
        }
    }

    /** 出口を開けずに読み捨てているか。 */
    public boolean silent() {
        return silent;
    }

    /** 出口を閉じる。閉じた後に {@link #pump} されても、開き直さずに読み捨てる。 */
    @Override
    public void close() {
        AudioOutput s = sink;
        sink = null;
        silent = true;
        if (s != null) s.close();
    }
}
