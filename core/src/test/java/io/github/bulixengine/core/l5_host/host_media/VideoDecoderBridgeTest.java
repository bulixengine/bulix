package io.github.bulixengine.core.l5_host.host_media;

import io.github.bulixengine.platform.media.VideoDecoder;
import io.github.bulixengine.platform.media.VideoStream;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoSource;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** 公開 SPI の復号の口が、エンジンの内側の口へそのまま写ること（BX-261。{@code core} は {@code api.spi} を知らない）。 */
class VideoDecoderBridgeTest {

    /** 呼ばれた操作を記録する、映像と音声を持つ流れ。 */
    static final class Recording implements VideoStream {
        final List<String> calls = new ArrayList<>();

        @Override public int width() { return 3; }
        @Override public int height() { return 2; }

        @Override
        public boolean readFrame(int[] argb) {
            argb[0] = 0xFF123456;
            return true;
        }

        @Override public boolean hasAudio() { return true; }
        @Override public int audioSampleRate() { return 44100; }
        @Override public int audioChannels() { return 1; }

        @Override
        public int readAudio(ByteBuffer dst, int maxBytes) {
            calls.add("readAudio " + maxBytes);
            return 7;
        }

        @Override public void clearAudio() { calls.add("clearAudio"); }
        @Override public void setLoop(boolean loop) { calls.add("loop " + loop); }
        @Override public void close() { calls.add("close"); }
    }

    @Test
    void missingAndUnsupportedDecodersBecomeNone() {
        assertSame(VideoSource.NONE, VideoDecoderBridge.adapt(null));
        assertSame(VideoSource.NONE, VideoDecoderBridge.adapt(VideoDecoder.UNSUPPORTED));
        assertFalse(VideoSource.NONE.supported());
    }

    @Test
    void everyCallReachesTheHostStream() throws IOException {
        Recording stream = new Recording();
        List<String> opened = new ArrayList<>();
        VideoSource source = VideoDecoderBridge.adapt(src -> {
            opened.add(src);
            return stream;
        });
        assertTrue(source.supported(), "既定の supported() は true");
        VideoFeed feed = source.open("https://e.test/a.mp4");
        assertEquals(List.of("https://e.test/a.mp4"), opened);
        assertEquals(3, feed.width());
        assertEquals(2, feed.height());
        int[] px = new int[6];
        assertTrue(feed.readFrame(px));
        assertEquals(0xFF123456, px[0]);
        assertTrue(feed.hasAudio());
        assertEquals(44100, feed.audioSampleRate());
        assertEquals(1, feed.audioChannels());
        assertEquals(7, feed.readAudio(ByteBuffer.allocate(16), 16));
        feed.clearAudio();
        feed.setLoop(true);
        feed.close();
        assertEquals(List.of("readAudio 16", "clearAudio", "loop true", "close"), stream.calls);
    }

    @Test
    void streamDefaultsDescribeAVideoWithoutSound() throws IOException {
        VideoStream silent = new VideoStream() {
            @Override public int width() { return 1; }
            @Override public int height() { return 1; }
            @Override public boolean readFrame(int[] argb) { return false; }
            @Override public void close() {}
        };
        VideoFeed feed = VideoDecoderBridge.adapt(src -> silent).open("https://e.test/a.mp4");
        assertFalse(feed.hasAudio());
        assertEquals(0, feed.audioSampleRate());
        assertEquals(0, feed.readAudio(ByteBuffer.allocate(4), 4));
        feed.setLoop(true); // 既定は何もしない
    }

    @Test
    void supportIsAskedEveryTimeAndFailuresPassThrough() {
        boolean[] ready = {false};
        VideoSource source = VideoDecoderBridge.adapt(new VideoDecoder() {
            @Override
            public VideoStream open(String src) throws IOException {
                if (src.endsWith("404")) throw new IOException("404");
                return null;
            }

            @Override
            public boolean supported() {
                return ready[0];
            }
        });
        assertFalse(source.supported());
        ready[0] = true;
        assertTrue(source.supported(), "復号器が後から読み込まれても答えが変わる（写したときに固めない）");
        assertThrows(IOException.class, () -> source.open("https://e.test/404"));
        assertDoesNotThrow(() -> assertNull(source.open("https://e.test/none")));
    }
}
