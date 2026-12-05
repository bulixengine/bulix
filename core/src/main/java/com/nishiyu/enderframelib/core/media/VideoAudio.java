package com.nishiyu.enderframelib.core.media;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.function.Supplier;

/**
 * 1 本の再生（{@link VideoPlayer}）の音をホストの出口（{@link AudioSink}）へ流す（計画書 §3.8 M6i。単体アプリの音）。描く拍ごとに
 * {@link #pump} を呼ぶ: 音の形が分かったら出口を開き、ページの一時停止を出口の停止に、位置の移動を出口の音の捨てに写し、出口が待たずに
 * 受ける分だけを読んで渡す。出口を開けなければ、復号が音の空きを待って止まらないよう読み捨てる。
 */
public final class VideoAudio implements AutoCloseable {
    private static final int CHUNK = 16384;

    private final Supplier<AudioSink> sinks;
    private AudioSink sink;
    private boolean silent;
    private boolean paused;
    private int frameBytes;
    private ByteBuffer buffer;
    private byte[] bytes;

    /** @param sinks 出口を作る（音を持つ動画が開いたときに 1 度だけ呼ぶ。null を返せば鳴らさない） */
    public VideoAudio(Supplier<AudioSink> sinks) {
        this.sinks = sinks;
    }

    /**
     * @param moved {@code player} の位置を今の拍で動かしたか（{@code MediaControls#sync} の戻り値）
     */
    public void pump(VideoPlayer player, boolean moved) {
        if (!player.hasAudio()) return;
        if (buffer == null) {
            buffer = ByteBuffer.allocateDirect(CHUNK).order(ByteOrder.nativeOrder());
            bytes = new byte[CHUNK];
        }
        if (sink == null && !silent) open(player);
        if (silent) {
            drain(player);
            return;
        }
        if (moved) sink.flush();
        boolean p = player.isPaused();
        if (p != paused) {
            paused = p;
            sink.pause(p);
        }
        if (paused) return;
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
        AudioSink s = rate > 0 && channels > 0 ? sinks.get() : null;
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
