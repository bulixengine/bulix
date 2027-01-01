package io.github.bulixengine.desktop;

import io.github.bulixengine.platform.media.AudioOutput;
import io.github.bulixengine.platform.media.VideoDecoder;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.host_media.VideoDecoderBridge;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.MediaPlayback;
import io.github.bulixengine.core.l1_base.media.os_decoder.MediaSamples;
import io.github.bulixengine.core.l1_base.media.os_decoder.OsDecoderContract;
import io.github.bulixengine.host.NetworkPolicy;
import io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.test_support.page_samples.TestItem;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.locks.LockSupport;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * 単体アプリの動画の再生を通しで確かめる（計画書 §3.8 BX-216。決定 CF）: クラスパスのデスクトップのモジュールが復号の口として見つかり、
 * 開いた HTML のディレクトリの下のローカルの {@code <video>} が、Java の分離器 → FFM で呼ぶ OS のデコーダ → 窓の画像
 * （{@link ImageProvider.Web}）→ 公開の音の出口（{@link AudioOutput}）と流れて、全てのフレームと時刻 0 からの音が届く。ページの一時停止と
 * 位置の移動が音の出口の停止と捨てに写る。時計は手で進める（{@link Clock.Manual}）。
 */
class DesktopVideoPlaybackTest {
    private static final long FRAME = 1_000_000_000L / 15; // 見本は 15 fps・30 枚・2 秒

    /** 書かれた音を全て覚える出口。 */
    static final class CapturingSink implements AudioOutput {
        final ByteArrayOutputStream pcm = new ByteArrayOutputStream();
        int rate, channels, flushes, pauses, resumes;
        boolean closed;

        @Override
        public boolean open(int sampleRate, int ch) {
            rate = sampleRate;
            channels = ch;
            return true;
        }

        @Override public int available() { return 1 << 20; }

        @Override
        public int write(byte[] b, int off, int len) {
            assertEquals(0, len % (2 * channels), "標本の組の倍数で渡す");
            pcm.write(b, off, len);
            return len;
        }

        @Override
        public void pause(boolean paused) {
            if (paused) pauses++;
            else resumes++;
        }

        @Override public void flush() { flushes++; }
        @Override public void close() { closed = true; }

        short[] samples() {
            byte[] b = pcm.toByteArray();
            short[] s = new short[b.length / 2];
            boolean little = ByteOrder.nativeOrder() == ByteOrder.LITTLE_ENDIAN;
            for (int i = 0; i < s.length; i++) {
                int lo = b[2 * i] & 0xFF, hi = b[2 * i + 1];
                s[i] = (short) (little ? lo | hi << 8 : (b[2 * i] << 8) | (b[2 * i + 1] & 0xFF));
            }
            return s;
        }
    }

    @Test
    void theDesktopModuleOffersADecoderAndNotTheNativeCall() {
        // BX-374: OS の関数を呼ぶ口（番地の読み書き）はサービスに出さず、その上に組んだ復号の口だけを出す
        VideoDecoder installed = VideoDecoderBridge.installed();
        assertInstanceOf(SystemVideoDecoder.class, installed, "デスクトップのモジュールの動画の口");
        assertEquals(VideoDecoderBridge.os(new FfmNativeCall(), new SafeHttpClient(NetworkPolicy.publicOnly()), new Clock.Manual(),
                () -> VideoDecoderBridge.DEFAULT_MAX_BYTES, null).supported(), installed.supported());
        assertTrue(java.util.ServiceLoader.load(io.github.bulixengine.platform.media.NativeCall.class).findFirst().isEmpty(),
                "OS の関数を呼ぶ口はサービスに無い");
    }

    @Test
    void localVideoPlaysEveryFrameAndItsSoundInTheWindow(@TempDir Path dir) throws Exception {
        Files.copy(MediaSamples.path("h264_aac.mp4"), dir.resolve("clip.mp4"));
        Clock.Manual clock = new Clock.Manual();
        VideoDecoder decoder = VideoDecoderBridge.os(new FfmNativeCall(), new SafeHttpClient(NetworkPolicy.publicOnly()), clock, () -> VideoDecoderBridge.DEFAULT_MAX_BYTES, null);
        assumeTrue(decoder.supported(), "この OS に呼び方を書いたデコーダが無い");
        CapturingSink sink = new CapturingSink();
        ImageProvider.Web web = ImageProvider.web(dir).videoSource(VideoDecoderBridge.adapt(decoder), Runnable::run).audio(video -> () -> sink);
        try {
            TestItem item = video("clip.mp4");
            Set<Integer> distinct = new HashSet<>();
            int frames = 0, version = -1;
            for (int step = 0; step < 40 && frames < 30; step++) {
                ImageProvider.Image img = awaitNewFrame(web, item, version);
                if (step == 0) assumeTrue(img != null && web.hasAnimation(), "この環境に H.264 のデコーダが無い（「再生できない」の画）");
                if (img != null && img.pixmap().version() != version) {
                    version = img.pixmap().version();
                    frames++;
                    assertEquals(160, img.cssW());
                    distinct.add(java.util.Arrays.hashCode(img.pixmap().pixels()));
                }
                clock.advanceNanos(FRAME);
            }
            assertEquals(30, frames, "全てのフレームを 1 度ずつ見せる");
            assertTrue(distinct.size() > 20, "フレームごとに画が変わる: " + distinct.size());
            assertTrue(sink.rate > 0 && sink.channels > 0, "音の形で出口を開く");
            // 終わりの音: 復号のスレッドが渡し終えるまで、描く拍ごとに時計を少しずつ進める（管は復号が遅れると時計を止めるので、
            // 1 度に大きく進めると、止めている間の分は再生の時刻に入らない）。復号の速さは機械と負荷で違うので、拍の数ではなく
            // 実時間の期限で待つ（拍の数で打ち切ると、WSL の Linux で渡し終える前に打ち切っていた）
            long want = (long) (1.97 * sink.rate) * sink.channels * 2;
            long deadline = System.nanoTime() + 30_000_000_000L;
            while (sink.pcm.size() < want && System.nanoTime() < deadline) {
                clock.advanceNanos(10_000_000L);
                frame(web, item);
                LockSupport.parkNanos(1_000_000);
            }
            OsDecoderContract.checkSine("clip.mp4（単体の窓・音の出口）", List.of(sink.samples()), List.of(0L), sink.channels, sink.rate, 440);
        } finally {
            web.close();
        }
        assertTrue(sink.closed, "動画を閉じると音の出口も閉じる");
    }

    @Test
    void pageControlsReachTheAudioSink(@TempDir Path dir) throws Exception {
        Files.copy(MediaSamples.path("vp9_opus.webm"), dir.resolve("clip.webm"));
        Clock.Manual clock = new Clock.Manual();
        VideoDecoder decoder = VideoDecoderBridge.os(new FfmNativeCall(), new SafeHttpClient(NetworkPolicy.publicOnly()), clock, () -> VideoDecoderBridge.DEFAULT_MAX_BYTES, null);
        assumeTrue(decoder.supported(), "この OS に呼び方を書いたデコーダが無い");
        CapturingSink sink = new CapturingSink();
        MediaPlayback controls = new MediaPlayback("clip.webm");
        ImageProvider.Web web = ImageProvider.web(dir).videoSource(VideoDecoderBridge.adapt(decoder), Runnable::run)
                .audio(video -> () -> sink);
        try {
            TestItem item = video("clip.webm", controls); // 要素の再生の状態が描画の命令に載って届く（BX-367B）
            ImageProvider.Image first = awaitNewFrame(web, item, -1);
            assumeTrue(first != null && web.hasAnimation(), "この環境に VP9 のデコーダが無い（「再生できない」の画）");
            controls.setPaused(true);
            frame(web, item);
            assertEquals(1, sink.pauses, "ページの一時停止で出口を止める");
            int before = sink.pcm.size();
            clock.advanceNanos(FRAME * 5);
            frame(web, item);
            assertEquals(before, sink.pcm.size(), "止めている間は音を渡さない");
            controls.seek(1_000_000);
            controls.setPaused(false);
            frame(web, item);
            assertEquals(1, sink.flushes, "位置の移動で渡した音を捨てる");
            assertEquals(1, sink.resumes, "再生で出口を動かす");
        } finally {
            web.close();
        }
    }

    /** ビューの 1 拍: 箱を描き、開いている再生の音を出口へ送る（音は箱を描く拍ではなくビューの拍に送る。BX-368 の実機の操作の V-7）。 */
    private static ImageProvider.Image frame(ImageProvider.Web web, TestItem item) {
        ImageProvider.Image img = web.load(item, 160, 90);
        web.pumpMedia();
        return img;
    }

    /** 新しいフレーム（{@code version} と違う版）が届くまで描く拍を繰り返す。復号のスレッドを待つだけで、時計は進めない。 */
    private static ImageProvider.Image awaitNewFrame(ImageProvider.Web web, TestItem item, int version) {
        long deadline = System.nanoTime() + 10_000_000_000L;
        ImageProvider.Image img = null;
        while (System.nanoTime() < deadline) {
            img = frame(web, item);
            if (img != null && img.pixmap().version() != version) return img;
            LockSupport.parkNanos(200_000);
        }
        return img;
    }

    private static TestItem video(String src) {
        return TestItem.builder("v", ElementType.VIDEO).bounds(0, 0, 160, 90).text(src).anim(null).fit(null).build();
    }

    private static TestItem video(String src, MediaPlayback playback) {
        return TestItem.builder("v", ElementType.VIDEO).bounds(0, 0, 160, 90).text(src)
                .content(io.github.bulixengine.core.l4_paint.paint_item.item_content.VideoContent.of(false, false, playback)).anim(null).fit(null).build();
    }
}
