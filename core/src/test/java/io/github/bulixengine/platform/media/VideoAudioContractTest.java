package io.github.bulixengine.platform.media;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.HTMLMediaElement;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code <video>} の再生と音の出口の契約（M6f-7G-3）を公開 API だけで確かめる: 画像を引かない面（{@code View.Builder#videos}）でも動画は
 * ホストの復号の口で再生され、音はビューの出口（{@link AudioOutput}）へ行く。{@code muted}・一時停止・文書の交換・ビューを閉じることが
 * 出口と流れに届く。復号の口は動画を開く実行器のスレッドで開かれるので、そこだけはフレームを回しながら待つ（時刻の主張はしない）。
 */
class VideoAudioContractTest {

    private static final int RED = 0xFFFF0000;
    private static final String SRC = "https://media.test/clip.mp4";

    /** 4×4 の赤を何度でも届け、音を 4,096 バイトずつ返す流れ。 */
    static final class Stream implements VideoStream {
        final AtomicInteger audioReads = new AtomicInteger();
        final AtomicBoolean closed = new AtomicBoolean();
        final List<Boolean> paused = new CopyOnWriteArrayList<>();

        @Override public int width() { return 4; }
        @Override public int height() { return 4; }
        @Override public boolean hasAudio() { return true; }
        @Override public int audioSampleRate() { return 48000; }
        @Override public int audioChannels() { return 2; }

        @Override
        public boolean readFrame(int[] argb) {
            java.util.Arrays.fill(argb, RED);
            return true;
        }

        @Override
        public int readAudio(ByteBuffer dst, int maxBytes) {
            if (closed.get() || audioReads.incrementAndGet() % 2 == 0) return 0; // 1 拍に 1 塊
            int n = Math.min(4096, maxBytes);
            for (int i = 0; i < n; i++) dst.put(i, (byte) 1);
            return n;
        }

        @Override public void setPaused(boolean p) { paused.add(p); }

        @Override
        public void close() {
            closed.set(true);
        }
    }

    static final class Decoder implements VideoDecoder {
        final List<String> opened = new CopyOnWriteArrayList<>();
        final Stream stream = new Stream();

        @Override
        public VideoStream open(String src) {
            opened.add(src);
            return stream;
        }
    }

    /** 書かれた量と知らせを覚える出口。 */
    static final class Output implements AudioOutput {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final AtomicInteger written = new AtomicInteger();
        volatile boolean closed;

        @Override
        public boolean open(int sampleRate, int channels) {
            calls.add("open " + sampleRate + " " + channels);
            return true;
        }

        @Override public int available() { return 8192; }

        @Override
        public int write(byte[] pcm, int off, int len) {
            written.addAndGet(len);
            return len;
        }

        @Override public void pause(boolean p) { calls.add("pause " + p); }

        @Override public void flush() { calls.add("flush"); }

        @Override
        public void close() {
            closed = true;
            calls.add("close");
        }
    }

    private static String page(String attrs) {
        return "<html><body style='margin:0;background:#fff'><video id='v' src='" + SRC + "' " + attrs
                + " style='display:block;width:40px;height:40px'></video><img src='https://cdn.test/never.png'></body></html>";
    }

    /** {@code done} になるまでフレームを回す（動画を開くのは実行器のスレッド）。 */
    private static void until(View v, long[] t, BooleanSupplier done, String what) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "届かない: " + what);
            v.frame(t[0] += 16, true);
            Thread.onSpinWait();
        }
    }

    @Test
    void aVideoPlaysInAViewThatFetchesNoImagesAndItsSoundGoesToTheViewsOutput() {
        Decoder dec = new Decoder();
        List<Output> outputs = new CopyOnWriteArrayList<>();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html(page("")).size(60, 60).clearColor(0xFFFFFFFF).videos(true)
                     .audio(() -> {
                         Output o = new Output();
                         outputs.add(o);
                         return o;
                     }).build()) {
            until(v, t, () -> v.pixels()[20 * v.pixelWidth() + 20] == RED, "動画の映像");
            until(v, t, () -> !outputs.isEmpty() && outputs.get(0).written.get() > 0, "出口への音");
            assertEquals(List.of(SRC), dec.opened, "動画は 1 度だけ開く。画像の取得は動画だけの面に無い");
            assertEquals(1, outputs.size(), "音を持つ動画ごとに 1 つの出口");
            assertEquals("open 48000 2", outputs.get(0).calls.get(0));
        }
        assertTrue(outputs.get(0).closed, "ビューを閉じたら出口を閉じる");
    }

    @Test
    void mutedVideosAreDecodedButNotHeardAndPausingPausesTheOutput() {
        Decoder dec = new Decoder();
        Output out = new Output();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html(page("muted")).size(60, 60).videos(true).audio(() -> out).build()) {
            until(v, t, () -> dec.stream.audioReads.get() > 4, "音を読み捨てる");
            assertEquals(0, out.written.get(), "muted の動画の音は出口へ渡さない");

            v.post(w -> ((HTMLMediaElement) w.getDocument().getElementById("v")).pause()).join();
            until(v, t, () -> out.calls.contains("pause true"), "一時停止が出口に届く");
        }
    }

    @Test
    void replacingTheDocumentStopsTheStreamAndClosesTheOutput() {
        Decoder dec = new Decoder();
        Output out = new Output();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html(page("")).size(60, 60).videos(true).audio(() -> out).build()) {
            until(v, t, () -> out.written.get() > 0, "出口への音");
            v.load("<html><body><p>no video</p></body></html>");
            until(v, t, () -> out.closed && dec.stream.closed.get(), "文書を替えたら復号を止めて出口を閉じる");
        }
    }

    @Test
    void aViewWithoutVideosNeverOpensTheDecoder() {
        Decoder dec = new Decoder();
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html(page("")).size(60, 60).build()) {
            for (int i = 0; i < 20; i++) v.frame(i * 16L, true);
            assertEquals(List.of(), dec.opened, "videos も webImages も無い面は動画を開かない");
        }
    }

    @Test
    void aRemoteGifInAVideosOnlyViewIsPlayedByTheDecoderAndTakesItsSize() {
        Decoder dec = new Decoder();
        String gif = "https://media.test/anim.gif";
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html("<html><body style='margin:0'><img id='g' style='display:block' src='" + gif + "'></body></html>")
                     .size(60, 60).videos(true).build()) {
            until(v, t, () -> width(v, "g") == 4.0, "復号の口が開いた映像の大きさを固有の大きさにする");
            until(v, t, () -> v.pixels()[v.pixelWidth() + 1] == RED, "GIF の映像");
            assertEquals(List.of(gif), dec.opened, "エンジンは画像として取得せず、復号の口へ動画として渡す");
        }
    }

    private static double width(View v, String id) {
        double[] w = new double[1];
        v.post(win -> w[0] = win.getDocument().getElementById(id).getBoundingClientRect().getWidth()).join();
        return w[0];
    }

    @Test
    void withoutAnOutputTheSoundIsDrainedSoDecodingDoesNotStall() {
        Decoder dec = new Decoder();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html(page("")).size(60, 60).videos(true).build()) {
            until(v, t, () -> dec.stream.audioReads.get() > 4, "出口が無くても音を読む");
            assertFalse(dec.stream.closed.get());
        }
    }
}
