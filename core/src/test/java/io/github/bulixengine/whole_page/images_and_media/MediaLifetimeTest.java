package io.github.bulixengine.whole_page.images_and_media;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.api.html.HTMLMediaElement;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoFeed;
import io.github.bulixengine.core.l1_base.media.video_frames.VideoSource;
import io.github.bulixengine.core.l4_paint.image_resources.ImageFetcher;
import io.github.bulixengine.core.l4_paint.image_resources.ImageFiles;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.image_resources.ImageStore;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-351（計画書 §1.8 の 重さ「高」の不具合）: 動画・GIF の再生の資源は文書の寿命に結ばれ、文書の差し替え・要素の削除で放す。起床の条件は今の文書で使われ、
 * 再生中か取得待ちのものだけを数える（一時停止・終わり・最後の 1 枚を出した繰り返さない GIF は起こさない）。
 *
 * <p>以前は {@code ImageProvider.Web#hasAnimation} が置き場に残る動画・GIF を全て動いていると数え、終わった動画のある頁から静止した頁へ移っても
 * {@code needsFrame} と描き直しが 100 / 100 回続き、復号器は面を閉じるまで残った。</p>
 */
class MediaLifetimeTest {
    private static final String CLIP = "http://127.0.0.1:9/clip.mp4";

    /** 2×2 の赤を出し続ける流れ（{@code ended} で終わる）。 */
    static final class Stream implements VideoFeed {
        final AtomicBoolean ended = new AtomicBoolean();
        final AtomicBoolean closed = new AtomicBoolean();

        @Override public int width() { return 2; }
        @Override public int height() { return 2; }
        @Override public boolean readFrame(int[] argb) { java.util.Arrays.fill(argb, 0xFFFF0000); return true; }
        @Override public boolean hasAudio() { return false; }
        @Override public int audioSampleRate() { return 0; }
        @Override public int audioChannels() { return 0; }
        @Override public int readAudio(ByteBuffer dst, int maxBytes) { return 0; }
        @Override public void clearAudio() {}
        @Override public void setLoop(boolean loop) {}
        @Override public boolean isEnded() { return ended.get(); }
        @Override public void close() { closed.set(true); }
    }

    /** 開いた流れの数と、まだ閉じていない流れの数を数える復号の口。 */
    static final class Decoder implements VideoSource {
        final AtomicInteger opened = new AtomicInteger();
        volatile Stream last;

        @Override
        public VideoFeed open(String src) {
            opened.incrementAndGet();
            return last = new Stream();
        }

        @Override public boolean supported() { return true; }

        int open() {
            Stream s = last;
            return s == null || s.closed.get() ? 0 : 1;
        }
    }

    /** 赤→緑→青の 3 枚（各 100 ms）の GIF の {@code data:} URI。 */
    static String gifUri() throws Exception {
        ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream ios = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(ios);
            writer.prepareWriteSequence(null);
            for (Color c : new Color[] {Color.RED, Color.GREEN, Color.BLUE}) {
                BufferedImage img = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
                Graphics2D g = img.createGraphics();
                g.setColor(c);
                g.fillRect(0, 0, 4, 4);
                g.dispose();
                ImageWriteParam param = writer.getDefaultWriteParam();
                IIOMetadata md = writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img), param);
                String fmt = md.getNativeMetadataFormatName();
                IIOMetadataNode root = (IIOMetadataNode) md.getAsTree(fmt);
                IIOMetadataNode gce = new IIOMetadataNode("GraphicControlExtension");
                gce.setAttribute("disposalMethod", "none");
                gce.setAttribute("userInputFlag", "FALSE");
                gce.setAttribute("transparentColorFlag", "FALSE");
                gce.setAttribute("delayTime", "10");
                gce.setAttribute("transparentColorIndex", "0");
                root.appendChild(gce);
                md.setFromTree(fmt, root);
                writer.writeToSequence(new IIOImage(img, null, md), param);
            }
            writer.endWriteSequence();
        }
        writer.dispose();
        return "data:image/gif;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private record Page(StandaloneHost host, ImageProvider.Web web, Decoder decoder, AtomicLong gifClock, SoftwareRenderBackend backend)
            implements AutoCloseable {
        static Page open(String html) {
            Decoder decoder = new Decoder();
            AtomicLong gifClock = new AtomicLong();
            // GIF は呼んだスレッドで復号する（背景で読むと、最初のフレームに間に合うかが時間で変わる。BX-396）
            ImageProvider.Web web = new ImageProvider.Web(new ImageFetcher(ImageStore.direct(), true, ImageFiles.DEFAULT, null, null), true)
                    .videoSource(decoder, Runnable::run);
            web.clock(gifClock::get);
            StandaloneHost host = new StandaloneHost(html, 120, 60, FontResolver.FALLBACK).images(web);
            host.clock(new Clock.Manual());
            return new Page(host, web, decoder, gifClock, new SoftwareRenderBackend(120, 60, 1f).images(web));
        }

        boolean frame(long t) {
            gifClock.set(t);
            return host.frame(t, backend, false);
        }

        /** {@code from} から 16ms ずつ 100 回: フレームが要ると答えた回数と描いた回数。 */
        int[] idle(long from) {
            int wakes = 0, draws = 0;
            for (int i = 0; i < 100; i++) {
                if (host.needsFrame()) wakes++;
                if (frame(from + i * 16L)) draws++;
            }
            return new int[] {wakes, draws};
        }

        @Override
        public void close() {
            backend.close();
            host.close();
            web.close();
        }
    }

    private static String videos(String gif, String videoAttrs) {
        return "<body style='margin:0'><video id=v src='" + CLIP + "' " + videoAttrs + " style='width:20px;height:20px'></video>"
                + (gif == null ? "" : "<video id=g src='" + gif + "' loop style='width:20px;height:20px'></video>") + "</body>";
    }

    @Test
    void leavingAPageWithAVideoAndAGifStopsWakingAndClosesTheDecoder() throws Exception {
        try (Page p = Page.open(videos(gifUri(), "loop"))) {
            for (int t = 0; t < 5; t++) p.frame(t * 16L);
            assertEquals(1, p.decoder.opened.get(), "動画を 1 つ開く");
            assertTrue(p.web.hasAnimation() && p.host.needsFrame(), "再生中の動画と GIF のある頁は描き続ける");

            p.host.load("<p>static</p>");
            for (int t = 5; t < 8; t++) p.frame(t * 16L); // 新しい文書のフレームを描いて落ち着かせる
            int[] idle = p.idle(200);
            assertEquals(0, idle[0], "静止した頁は起こさない");
            assertEquals(0, idle[1], "静止した頁は描き直さない");
            assertEquals(0, p.decoder.open(), "前の頁の復号器を閉じる");
            assertFalse(p.web.holdsMedia(), "前の頁の動画・GIF を忘れる");
        }
    }

    @Test
    void removingTheVideoElementClosesItsDecoder() {
        try (Page p = Page.open(videos(null, "loop"))) {
            for (int t = 0; t < 3; t++) p.frame(t * 16L);
            assertEquals(1, p.decoder.open());
            p.host.post(() -> p.host.document().getElementById("v").remove());
            for (int t = 3; t < 6; t++) p.frame(t * 16L);
            assertEquals(0, p.decoder.open(), "要素を外すと復号器を閉じる");
            int[] idle = p.idle(200);
            assertEquals(0, idle[0] + idle[1], "外した後は起こさない・描き直さない");
        }
    }

    @Test
    void pausedAndEndedVideosDoNotWakeUntilPlayedAgain() {
        try (Page p = Page.open(videos(null, ""))) {
            for (int t = 0; t < 3; t++) p.frame(t * 16L);
            assertTrue(p.host.needsFrame(), "再生中は描き続ける");

            p.host.post(() -> ((HTMLMediaElement) p.host.document().getElementById("v")).pause());
            for (int t = 3; t < 6; t++) p.frame(t * 16L);
            int[] idle = p.idle(200);
            assertEquals(0, idle[0] + idle[1], "一時停止した動画は起こさない");
            assertEquals(1, p.decoder.open(), "一時停止は文書の中なので復号器は残す");

            p.host.post(() -> ((HTMLMediaElement) p.host.document().getElementById("v")).play());
            assertTrue(p.host.needsFrame(), "再生を頼むと、写すために描く");
            p.frame(2000);
            assertTrue(p.web.hasAnimation(), "再び再生中");

            p.decoder.last.ended.set(true); // 繰り返さずに終わった
            p.frame(2016);
            int[] ended = p.idle(3000);
            assertEquals(0, ended[0] + ended[1], "終わった動画は起こさない");
        }
    }

    @Test
    void aGifThatDoesNotLoopStopsWakingAfterItsLastFrame() throws Exception {
        String html = "<body style='margin:0'><video src='" + gifUri() + "' style='width:20px;height:20px'></video></body>";
        try (Page p = Page.open(html)) {
            p.frame(0);
            assertTrue(p.web.hasAnimation(), "最後の 1 枚を出すまでは動く");
            for (int t = 1; t < 30; t++) p.frame(t * 16L); // 3 枚 × 100ms を過ぎる
            int[] idle = p.idle(500);
            assertEquals(0, idle[0] + idle[1], "最後の 1 枚で止まった GIF は起こさない");
        }
    }
}
