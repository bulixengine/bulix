package io.github.bulixengine.core.l4_paint.image_resources;

import io.github.bulixengine.core.l4_paint.paint_item.item_content.VideoContent;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoSource;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.test_support.page_samples.TestItem;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 復号の口（{@link VideoSource}。BX-261）を偽物にして、窓（{@code ImageProvider.web()}）で動画の映像が Pixmap に届くこと、
 * 口が再生できない環境では「再生できない」と描くことを確かめる。開く・閉じる仕事は呼び手のスレッドで回す（実時間を待たない）。
 */
class VideoWindowTest {

    /** 2×2 の赤（r を変えると色が変わる）を {@code frames} 回だけ届け、音声を {@code audioChunks} 回だけ返す偽の流れ。 */
    static final class FakeStream implements VideoFeed {
        final List<String> calls = new ArrayList<>();
        final AtomicInteger frames = new AtomicInteger(1);
        final AtomicInteger audioChunks = new AtomicInteger(3);
        volatile Boolean loop;
        volatile int r = 255;

        @Override public int width() { return 2; }
        @Override public int height() { return 2; }
        @Override public boolean hasAudio() { return true; }
        @Override public int audioSampleRate() { return 48000; }
        @Override public int audioChannels() { return 2; }
        @Override public void clearAudio() {}

        @Override
        public boolean readFrame(int[] argb) {
            if (frames.getAndUpdate(n -> Math.max(0, n - 1)) <= 0) return false;
            java.util.Arrays.fill(argb, 0xFF000000 | (r << 16));
            return true;
        }

        @Override
        public int readAudio(ByteBuffer dst, int maxBytes) {
            return audioChunks.getAndUpdate(n -> Math.max(0, n - 1)) > 0 ? 100 : 0;
        }

        @Override public void setLoop(boolean loop) { this.loop = loop; }

        @Override
        public void close() {
            calls.add("close");
        }
    }

    static final class FakeDecoder implements VideoSource {
        final List<String> opened = new ArrayList<>();
        final FakeStream stream = new FakeStream();

        @Override
        public VideoFeed open(String src) {
            opened.add(src);
            return stream;
        }

        @Override
        public boolean supported() {
            return true;
        }
    }

    /** 再生できる環境だが、どの動画も開けない口。 */
    static final VideoSource CANNOT_OPEN = new VideoSource() {
        @Override
        public VideoFeed open(String src) {
            return null;
        }

        @Override
        public boolean supported() {
            return true;
        }
    };

    private static TestItem video(String src, VideoContent content) {
        return TestItem.builder("v", ElementType.VIDEO).bounds(0, 0, 2, 2).text(src).content(content).anim(null).fit(null).build();
    }

    @Test
    void videoFramesReachThePixmap() {
        FakeDecoder decoder = new FakeDecoder();
        ImageProvider.Web web = new ImageProvider.Web(true).videoSource(decoder, Runnable::run);
        try {
            TestItem item = video("http://127.0.0.1:9/clip.mp4", VideoContent.of(true, false));
            ImageProvider.Image img = web.load(item, 2, 2);
            assertNotNull(img, "開いた次の取り込みでフレームが返る");
            assertEquals(List.of("http://127.0.0.1:9/clip.mp4"), decoder.opened, "src は口へそのまま渡る（http(s) だけ）");
            assertEquals(0xFFFF0000, img.pixmap().get(1, 1));
            assertEquals(2, img.cssW());
            assertEquals(Boolean.TRUE, decoder.stream.loop, "media-loop が口へ伝わる");
            assertTrue(web.hasAnimation());
            assertEquals(0, decoder.stream.audioChunks.get(), "窓は音を鳴らさないので音声は読み捨てられる");

            // 次のフレーム。同じ Pixmap が書き換わり version が進む
            int v = img.pixmap().version();
            decoder.stream.r = 0;
            decoder.stream.frames.set(1);
            ImageProvider.Image again = web.load(item, 2, 2);
            assertSame(img.pixmap(), again.pixmap());
            assertTrue(again.pixmap().version() > v);
            assertEquals(0xFF000000, again.pixmap().get(0, 0));

            // 新しいフレームが無ければ書き換えない
            int v2 = again.pixmap().version();
            assertEquals(v2, web.load(item, 2, 2).pixmap().version());

            web.close();
            assertEquals(List.of("close"), decoder.stream.calls, "閉じると流れも閉じる");
            assertFalse(web.hasAnimation());
        } finally {
            web.close();
        }
    }

    @Test
    void unsupportedDecoderDrawsThePlaceholder() {
        ImageProvider.Web web = new ImageProvider.Web(true); // 既定は VideoSource.NONE
        try {
            ImageProvider.Image img = web.load(video("http://127.0.0.1:9/clip.mp4", VideoContent.PLAIN), 64, 32);
            assertNotNull(img, "再生できない環境では「再生できない」の画を描く");
            assertEquals(64, img.pixmap().width());
            assertEquals(32, img.pixmap().height());
            assertEquals(VideoPlaceholder.BACKGROUND, img.pixmap().get(0, 0), "隅は暗い面の色");
            assertSame(img, web.load(video("http://127.0.0.1:9/clip.mp4", VideoContent.PLAIN), 64, 32), "同じ大きさなら作り直さない");
            assertFalse(web.hasAnimation(), "「再生できない」は動かないので描き直し続けない");
        } finally {
            web.close();
        }
    }

    @Test
    void formatTheEnvironmentCannotDecodeDrawsThePlaceholder() {
        VideoSource unsupportedFormat = new VideoSource() {
            @Override
            public VideoFeed open(String src) throws java.io.IOException {
                throw new io.github.bulixengine.platform.media.UnsupportedVideoException("この OS に VP9 のデコーダが無い");
            }

            @Override
            public boolean supported() {
                return true;
            }
        };
        ImageProvider.Web web = new ImageProvider.Web(true).videoSource(unsupportedFormat, Runnable::run);
        try {
            ImageProvider.Image img = web.load(video("http://127.0.0.1:9/clip.webm", VideoContent.PLAIN), 64, 32);
            assertNotNull(img, "取得できたが解けない形式は、取得の失敗と分けて「再生できない」の画を描く（BX-216 ④）");
            assertEquals(VideoPlaceholder.BACKGROUND, img.pixmap().get(0, 0));
            assertFalse(web.hasAnimation(), "「再生できない」は動かない");
        } finally {
            web.close();
        }
    }

    @Test
    void decoderThatCannotOpenDrawsNothing() {
        ImageProvider.Web web = new ImageProvider.Web(true).videoSource(CANNOT_OPEN, Runnable::run);
        try {
            assertNull(web.load(video("http://127.0.0.1:9/clip.mp4", VideoContent.PLAIN), 2, 2));
            assertFalse(web.hasAnimation());
        } finally {
            web.close();
        }
    }

    @Test
    void localPathsAreNeverHandedToTheDecoder() {
        FakeDecoder decoder = new FakeDecoder();
        ImageProvider.Web web = new ImageProvider.Web(true).videoSource(decoder, Runnable::run);
        try {
            assertNull(web.load(video("file:///c:/secret.mp4", VideoContent.PLAIN), 2, 2));
            assertNull(web.load(video("C:/clip.mp4", VideoContent.PLAIN), 2, 2));
            assertTrue(decoder.opened.isEmpty());
        } finally {
            web.close();
        }
    }

    /** 単体アプリ（BX-216）: 開いた HTML のディレクトリの下の実在のファイルだけを、実パスの {@code file:} の URI で口へ渡す。 */
    @Test
    void localVideosBelowTheBaseDirectoryReachTheDecoderAsFileUris(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        java.nio.file.Path root = java.nio.file.Files.createDirectories(dir.resolve("root"));
        java.nio.file.Files.write(root.resolve("clip.mp4"), new byte[]{1});
        java.nio.file.Files.write(dir.resolve("outside.mp4"), new byte[]{1});
        FakeDecoder decoder = new FakeDecoder();
        ImageProvider.Web web = ImageProvider.web(root).videoSource(decoder, Runnable::run);
        try {
            assertNotNull(web.load(video("clip.mp4", VideoContent.PLAIN), 2, 2), "相対パスは基準のディレクトリから引いて再生する");
            assertEquals(List.of(root.toRealPath().resolve("clip.mp4").toUri().toString()), decoder.opened);
            assertNull(web.load(video("../outside.mp4", VideoContent.PLAIN), 2, 2));
            assertNull(web.load(video(dir.resolve("outside.mp4").toString(), VideoContent.PLAIN), 2, 2));
            assertNull(web.load(video("missing.mp4", VideoContent.PLAIN), 2, 2));
            assertNull(web.load(video("data:video/mp4;base64,AAAA", VideoContent.PLAIN), 2, 2));
            assertEquals(1, decoder.opened.size(), "基準の外・無いファイル・data: は口へ渡さない");
        } finally {
            web.close();
        }
    }

    /** 書かれた音と呼ばれた操作を覚える出口。 */
    static final class RecordingSink implements io.github.bulixengine.platform.media.AudioOutput {
        final List<String> calls = new ArrayList<>();
        final boolean opens;
        int bytes;

        RecordingSink(boolean opens) {
            this.opens = opens;
        }

        @Override
        public boolean open(int sampleRate, int channels) {
            calls.add("open " + sampleRate + "x" + channels);
            return opens;
        }

        @Override public int available() { return 1 << 16; }

        @Override
        public int write(byte[] pcm, int off, int len) {
            bytes += len;
            return len;
        }

        @Override public void pause(boolean paused) { calls.add(paused ? "pause" : "resume"); }
        @Override public void flush() { calls.add("flush"); }
        @Override public void close() { calls.add("close"); }
    }

    /** 音の出口（BX-216）があれば読み捨てずに流し、ページの一時停止を出口の停止に、位置の移動を出口の捨てに写す。 */
    @Test
    void audioSinkPlaysTheSoundAndFollowsThePageControls() {
        FakeDecoder decoder = new FakeDecoder();
        RecordingSink sink = new RecordingSink(true);
        String src = "http://127.0.0.1:9/clip.mp4";
        io.github.bulixengine.core.l1_base.media.MediaPlayback controls = new io.github.bulixengine.core.l1_base.media.MediaPlayback(src);
        ImageProvider.Web web = new ImageProvider.Web(true).videoSource(decoder, Runnable::run).audio(video -> () -> sink);
        try {
            TestItem item = video(src, VideoContent.of(false, false, controls)); // 要素の再生の状態が描画の命令に載って届く（BX-367B）
            web.load(item, 2, 2);
            web.pumpMedia(); // 音は描いた後の拍ごとに流す（BX-368 の実機の操作）
            assertEquals(List.of("open 48000x2"), sink.calls, "音の形で出口を開く");
            assertEquals(300, sink.bytes, "音を出口へ流す");
            assertEquals(0, decoder.stream.audioChunks.get());

            controls.setPaused(true);
            decoder.stream.audioChunks.set(2);
            web.load(item, 2, 2);
            web.pumpMedia(); // 音は描いた後の拍ごとに流す（BX-368 の実機の操作）
            assertEquals(List.of("open 48000x2", "pause"), sink.calls);
            assertEquals(2, decoder.stream.audioChunks.get(), "止めている間は音を読まない");

            controls.seek(500_000);
            controls.setPaused(false);
            web.load(item, 2, 2);
            web.pumpMedia(); // 音は描いた後の拍ごとに流す（BX-368 の実機の操作）
            assertEquals(List.of("open 48000x2", "pause", "flush", "resume"), sink.calls, "位置の移動で渡した音を捨て、再生で動かす");
            assertEquals(500, sink.bytes);
        } finally {
            web.close();
        }
        assertEquals("close", sink.calls.get(sink.calls.size() - 1), "動画を閉じると出口も閉じる");
    }

    @Test
    void sinkThatCannotOpenFallsBackToDraining() {
        FakeDecoder decoder = new FakeDecoder();
        RecordingSink sink = new RecordingSink(false);
        ImageProvider.Web web = new ImageProvider.Web(true).videoSource(decoder, Runnable::run).audio(video -> () -> sink);
        try {
            assertNotNull(web.load(video("http://127.0.0.1:9/clip.mp4", VideoContent.PLAIN), 2, 2));
            web.pumpMedia();
            assertEquals(List.of("open 48000x2", "close"), sink.calls, "開けない出口は閉じる");
            assertEquals(0, decoder.stream.audioChunks.get(), "鳴らせなければ読み捨てる（復号が音の空きを待って止まらない）");
        } finally {
            web.close();
        }
    }

    @Test
    void gifNamedVideosNeverReachTheDecoder() {
        FakeDecoder decoder = new FakeDecoder();
        ImageProvider.Web web = new ImageProvider.Web(true).videoSource(decoder, Runnable::run);
        try {
            web.load(video("http://127.0.0.1:9/anim.gif?x=1", VideoContent.PLAIN), 2, 2);
            assertTrue(decoder.opened.isEmpty(), "GIF はエンジンが純 Java で動かす（口を通らない）");
        } finally {
            web.close();
        }
    }

    @Test
    void placeholderDrawsTheBackgroundAtAnySize() {
        VideoPlaceholder placeholder = new VideoPlaceholder();
        ImageProvider.Image tiny = placeholder.at(0, 0);
        assertEquals(1, tiny.pixmap().width(), "大きさ 0 でも 1 画素は作る");
        ImageProvider.Image big = placeholder.at(300, 150);
        assertEquals(300, big.cssW());
        assertEquals(VideoPlaceholder.BACKGROUND, big.pixmap().get(299, 149));
        assertNotSame(tiny, big);
        // 覚えた画は大きさだけで決まる: 同じ大きさなら同じ画、別の大きさを挟むと作り直し、どれも新しく描いた画と一致する
        assertSame(big, placeholder.at(300, 150));
        assertArrayEquals(VideoPlaceholder.draw(300, 150).pixels(), big.pixmap().pixels());
        ImageProvider.Image other = placeholder.at(120, 60);
        assertArrayEquals(VideoPlaceholder.draw(120, 60).pixels(), other.pixmap().pixels());
        assertArrayEquals(VideoPlaceholder.draw(300, 150).pixels(), placeholder.at(300, 150).pixmap().pixels());
    }
}
