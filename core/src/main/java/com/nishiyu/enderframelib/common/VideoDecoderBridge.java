package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.api.spi.VideoDecoder;
import com.nishiyu.enderframelib.api.spi.VideoStream;
import com.nishiyu.enderframelib.core.media.VideoFeed;
import com.nishiyu.enderframelib.core.media.VideoSource;

import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * 公開 SPI の動画の復号の口（{@link VideoDecoder}・{@link VideoStream}）を、エンジンの内側の口（{@link VideoSource}・
 * {@link VideoFeed}）へ写す（計画書 §3.8 M6e。{@code core} は {@code api.spi} を知らない。{@link ApiSpiBridge} と同じ向き）。
 */
public final class VideoDecoderBridge {

    private VideoDecoderBridge() {}

    /** {@code decoder} を内側の口にする。null と {@link VideoDecoder#UNSUPPORTED} は {@link VideoSource#NONE}。 */
    public static VideoSource adapt(VideoDecoder decoder) {
        if (decoder == null || decoder == VideoDecoder.UNSUPPORTED) return VideoSource.NONE;
        return new VideoSource() {
            @Override
            public VideoFeed open(String src) throws IOException {
                VideoStream s = decoder.open(src);
                return s == null ? null : new Feed(s);
            }

            @Override
            public boolean supported() {
                return decoder.supported(); // 毎回問う（ネイティブの復号器は初めて問われたときに読み込む）
            }
        };
    }

    private record Feed(VideoStream s) implements VideoFeed {
        @Override public int width() { return s.width(); }
        @Override public int height() { return s.height(); }
        @Override public boolean readFrame(int[] argb) { return s.readFrame(argb); }
        @Override public boolean hasAudio() { return s.hasAudio(); }
        @Override public int audioSampleRate() { return s.audioSampleRate(); }
        @Override public int audioChannels() { return s.audioChannels(); }
        @Override public int readAudio(ByteBuffer dst, int maxBytes) { return s.readAudio(dst, maxBytes); }
        @Override public void clearAudio() { s.clearAudio(); }
        @Override public void setLoop(boolean loop) { s.setLoop(loop); }
        @Override public void setPaused(boolean paused) { s.setPaused(paused); }
        @Override public void seek(long micros) { s.seek(micros); }
        @Override public void setSpeed(double speed) { s.setSpeed(speed); }
        @Override public long positionMicros() { return s.positionMicros(); }
        @Override public long durationMicros() { return s.durationMicros(); }
        @Override public boolean isEnded() { return s.isEnded(); }
        @Override public void close() { s.close(); }
    }
}
