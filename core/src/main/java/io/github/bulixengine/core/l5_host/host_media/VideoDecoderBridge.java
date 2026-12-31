package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.platform.media.VideoDecoder;
import io.github.bulixengine.platform.media.VideoStream;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoSource;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.os_decoder.OsVideoSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ChannelByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.StreamByteSource;
import io.github.bulixengine.host.HttpFetcher;
import io.github.bulixengine.host.MediaResource;
import io.github.bulixengine.host.OfficialDecoders;
import io.github.bulixengine.platform.media.NativeCall;
import org.jetbrains.annotations.Nullable;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.util.ServiceLoader;
import java.util.function.Function;
import java.util.function.LongSupplier;

/**
 * 公開 SPI の動画の復号の口（{@link VideoDecoder}・{@link VideoStream}）を、エンジンの内側の口（{@link VideoSource}・
 * {@link VideoFeed}）へ写す（計画書 §3.8 BX-261。{@code core} は {@code api.spi} を知らない。{@link ApiSpiBridge} と同じ向き）。
 */
public final class VideoDecoderBridge {

    private VideoDecoderBridge() {}

    /**
     * エンジンの内側の口を裏に持つ公開の口（デスクトップのモジュールの復号の口ほか）。{@link #adapt} は写しを挟まずに裏の口を使う。
     */
    public interface Backed {
        VideoSource source();
    }

    /**
     * クラスパスにある復号の口（{@code ServiceLoader}。デスクトップのモジュールが OS のデコーダの口を出す。BX-216）。幾つもあれば、動画が要る
     * ときに初めて {@link VideoDecoder#supported} を聞き、最初に真と答えたものを使う（BX-374。前は再生できない口でも先頭を選んだ）。
     * 無ければ {@link VideoDecoder#UNSUPPORTED}。
     */
    public static VideoDecoder installed() {
        return firstSupported(ServiceLoader.load(VideoDecoder.class, VideoDecoder.class.getClassLoader()).stream().map(ServiceLoader.Provider::get).toList());
    }

    /** {@code candidates} のうち最初に使えるもの（聞くのは要るとき。1 つだけならそのもの、無ければ {@link VideoDecoder#UNSUPPORTED}）。 */
    static VideoDecoder firstSupported(java.util.List<VideoDecoder> candidates) {
        return switch (candidates.size()) {
            case 0 -> VideoDecoder.UNSUPPORTED;
            case 1 -> candidates.get(0);
            default -> new FirstSupported(candidates);
        };
    }

    private static final class FirstSupported implements VideoDecoder {
        private final java.util.List<VideoDecoder> candidates;
        private volatile VideoDecoder chosen;

        FirstSupported(java.util.List<VideoDecoder> candidates) {
            this.candidates = candidates;
        }

        @Override
        public boolean supported() {
            VideoDecoder c = chosen;
            if (c != null) return c.supported();
            for (VideoDecoder d : candidates) {
                if (d.supported()) {
                    chosen = d;
                    return true;
                }
            }
            return false;
        }

        @Override
        public VideoStream open(String src) throws IOException {
            return supported() ? chosen.open(src) : null;
        }
    }

    /** OS のデコーダの既定の取り込みの上限（1 本の動画を取り込むバイト。BX-216 ④）。 */
    public static final long DEFAULT_MAX_BYTES = OfficialDecoders.DEFAULT_MAX_VIDEO_BYTES;

    /**
     * OS の関数を呼ぶ口 {@code nativeCall}（装置の契約。デスクトップのモジュールが FFM で、MOD が JNA で出す）の上に、OS のデコーダで
     * 動画を復号する口を組む（BX-365A: 前はデスクトップのモジュールが内部の型で組んでいた）。取り込みは {@code http}、時刻は {@code clock}、
     * 1 本で読む位置の上限は {@code maxBytes}（開くたびに読む）、ホストの資源の中身は {@code resources}（null なら開かない。BX-404）。公開の口は
     * {@link OfficialDecoders#osVideo}（BX-366D）。
     */
    public static VideoDecoder os(NativeCall nativeCall, HttpFetcher http, Clock clock, LongSupplier maxBytes,
                                  @Nullable Function<String, MediaResource> resources) {
        return publish(new OsVideoSource(nativeCall, http::streamRange, clock, maxBytes, resources == null ? OsVideoSource.NO_RESOURCES
                : (name, limit) -> input(resources.apply(name), limit)));
    }

    /** ホストの中身を分離器の入力にする（無ければ null）。位置を指して読める口があれば、そちらで読む。 */
    @Nullable
    private static ByteSource input(@Nullable MediaResource resource, long maxBytes) throws IOException {
        if (resource == null) return null;
        SeekableByteChannel channel = resource.openChannel();
        return channel != null ? new ChannelByteSource(channel, maxBytes) : new StreamByteSource(resource::open, maxBytes);
    }

    /**
     * 内側の口を公開 SPI の形にする（エンジンの部品で書いた復号の口をホストへ出すため。{@link #adapt} は包みを外して元の口へ戻す）。
     */
    public static VideoDecoder publish(VideoSource source) {
        return new Published(source);
    }

    /** {@code decoder} を内側の口にする。null と {@link VideoDecoder#UNSUPPORTED} は {@link VideoSource#NONE}。 */
    public static VideoSource adapt(VideoDecoder decoder) {
        if (decoder == null || decoder == VideoDecoder.UNSUPPORTED) return VideoSource.NONE;
        if (decoder instanceof Backed b) return b.source();
        return new VideoSource() {
            @Override
            public VideoFeed open(String src) throws IOException {
                VideoStream s = decoder.open(src);
                return s == null ? null : s instanceof Stream own ? own.f() : new Feed(s);
            }

            @Override
            public boolean supported() {
                return decoder.supported(); // 毎回問う（ネイティブの復号器は初めて問われたときに読み込む）
            }
        };
    }

    private record Published(VideoSource source) implements VideoDecoder, Backed {
        @Override
        public VideoStream open(String src) throws IOException {
            VideoFeed f = source.open(src);
            return f == null ? null : new Stream(f);
        }

        @Override
        public boolean supported() {
            return source.supported();
        }
    }

    private record Stream(VideoFeed f) implements VideoStream {
        @Override public int width() { return f.width(); }
        @Override public int height() { return f.height(); }
        @Override public boolean readFrame(int[] argb) { return f.readFrame(argb); }
        @Override public boolean hasAudio() { return f.hasAudio(); }
        @Override public int audioSampleRate() { return f.audioSampleRate(); }
        @Override public int audioChannels() { return f.audioChannels(); }
        @Override public int readAudio(ByteBuffer dst, int maxBytes) { return f.readAudio(dst, maxBytes); }
        @Override public void clearAudio() { f.clearAudio(); }
        @Override public void setLoop(boolean loop) { f.setLoop(loop); }
        @Override public void setPaused(boolean paused) { f.setPaused(paused); }
        @Override public void seek(long micros) { f.seek(micros); }
        @Override public void setSpeed(double speed) { f.setSpeed(speed); }
        @Override public long positionMicros() { return f.positionMicros(); }
        @Override public long durationMicros() { return f.durationMicros(); }
        @Override public boolean isEnded() { return f.isEnded(); }
        @Override public void close() { f.close(); }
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
