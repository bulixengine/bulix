package io.github.bulixengine.core.media;

import io.github.bulixengine.platform.media.AudioOutput;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Supplier;

/**
 * 1 本の再生（{@link VideoPlayer}）の音をホストの出口（公開の {@link AudioOutput}。M6f-7G-3）へ流す。描く拍ごとに {@link #pump} を呼ぶ:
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
    private long lastPump = Long.MIN_VALUE;

    /** @param outputs 出口を作る（音を持つ動画が開いたときに 1 度だけ呼ぶ。null を返せば鳴らさない） */
    public VideoAudio(Supplier<? extends AudioOutput> outputs) {
        this.outputs = outputs;
    }

    /**
     * @param moved {@code player} の位置を今の拍で動かしたか（{@code MediaControls#sync} の戻り値）
     * @param mute  要素の {@code muted}（鳴らさずに読み捨てる）
     * @param now   描く拍の時刻（ms。前の拍から {@link #STALL_MS} より空いたら溜まった音を捨てる）
     */
    public void pump(VideoPlayer player, boolean moved, boolean mute, long now) {
        if (!player.hasAudio()) return;
        boolean stalled = lastPump != Long.MIN_VALUE && now - lastPump > STALL_MS;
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

    private void open(VideoPlayer player) {
        int rate = player.audioSampleRate(), channels = player.audioChannels();
        AudioOutput s = rate > 0 && channels > 0 ? outputs.get() : null;
        if (s == null || !s.open(rate, channels)) {
            if (s != null) s.close();
            silent = true;
            return;
        }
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

    @Override
    public void close() {
        if (sink != null) sink.close();
        sink = null;
    }
}
