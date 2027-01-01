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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code <video>} の再生と音の出口の契約（BX-366C）を公開 API だけで確かめる: 画像を引かない面（{@code View.Builder#videos}）でも動画は
 * ホストの復号の口で再生され、音はビューの出口（{@link AudioOutput}）へ行く。{@code muted}・一時停止・文書の交換・ビューを閉じることが
 * 出口と流れに届く。復号の口は動画を開く実行器のスレッドで開かれるので、そこだけはフレームを回しながら待つ（時刻の主張はしない）。
 */
class VideoAudioContractTest {

    private static final int RED = 0xFFFF0000;
    private static final String SRC = "https://media.test/clip.mp4";

    /** 4×4 の赤を何度でも届け、音を 4,096 バイトずつ返す流れ。 */
    static final class Stream implements VideoStream {
        final AtomicInteger audioReads = new AtomicInteger();
        final AtomicInteger framesRead = new AtomicInteger();
        final AtomicBoolean closed = new AtomicBoolean();
        final List<Boolean> paused = new CopyOnWriteArrayList<>();

        @Override public int width() { return 4; }
        @Override public int height() { return 4; }
        @Override public boolean hasAudio() { return true; }
        @Override public int audioSampleRate() { return 48000; }
        @Override public int audioChannels() { return 2; }

        @Override
        public boolean readFrame(int[] argb) {
            framesRead.incrementAndGet();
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
    static class Output implements AudioOutput {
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

    /** {@code done} になるまで待つ（動画の実行器のスレッドの仕事。フレームは回さない。時刻の主張はしない）。 */
    private static void eventually(BooleanSupplier done, String what) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "届かない: " + what);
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
                     .audio(video -> {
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
             View v = engine.createView().html(page("muted")).size(60, 60).videos(true).audio(video -> out).build()) {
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
             View v = engine.createView().html(page("")).size(60, 60).videos(true).audio(video -> out).build()) {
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

    /**
     * 音の出口の close が投げても、復号の流れ・描画器・書体の解放とエンジンの一覧からの登録解除は止まらず、close は解放を終えた後に投げる。
     * 呼び直しても何もしない（BX-367A。前は画像・動画の解放の失敗で書体の解放と登録解除に届かず、ビューが一覧に残った）。
     */
    @Test
    void aThrowingAudioOutputDoesNotStopTheRestOfTheRelease() {
        Decoder dec = new Decoder();
        RuntimeException boom = new IllegalStateException("audio-close");
        Output out = new Output() {
            @Override
            public void close() {
                super.close();
                throw boom;
            }
        };
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build()) {
            View v = engine.createView().html(page("")).size(60, 60).videos(true).audio(video -> out).build();
            until(v, t, () -> out.written.get() > 0, "出口への音");
            assertSame(boom, assertThrows(RuntimeException.class, v::close), "解放を終えた後に投げる");
            assertTrue(out.closed, "出口を閉じた");
            eventually(() -> dec.stream.closed.get(), "復号の流れを閉じる（閉じる仕事は動画の実行器で動く）");
            assertTrue(v.isClosed());
            assertEquals(List.of(), engine.views(), "出口の失敗でも一覧から抜ける");
            v.close(); // 解放を終えた後は何もしない
            assertFalse(engine.isClosed());
        }
    }

    /**
     * 出口は描画の側の仕事と同時には呼ばない（BX-367A）: 描画の側のスレッドで閉じればそのスレッドで、別のスレッドから閉じれば、描いている
     * フレーム（出口へ音を書いている最中）が終わってから閉じるスレッドで閉じる。
     */
    @Test
    void theOutputIsClosedOnTheClosingThreadAndNeverDuringAFrame() throws Exception {
        long[] t = {0};
        for (boolean fromRenderThread : new boolean[]{true, false}) {
            Decoder dec = new Decoder();
            List<String> events = new CopyOnWriteArrayList<>();
            java.util.concurrent.CountDownLatch writing = new java.util.concurrent.CountDownLatch(1);
            java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
            AtomicBoolean holdNextWrite = new AtomicBoolean();
            Output out = new Output() {
                @Override
                public int write(byte[] pcm, int off, int len) {
                    if (holdNextWrite.compareAndSet(true, false)) {
                        events.add("write-start");
                        writing.countDown();
                        io.github.bulixengine.test_support.ThreadWaits.awaitUninterruptibly(release);
                        events.add("write-end");
                    }
                    return super.write(pcm, off, len);
                }

                @Override
                public void close() {
                    events.add("close@" + Thread.currentThread().getName());
                    super.close();
                }
            };
            try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build()) {
                View v = engine.createView().html(page("")).size(60, 60).videos(true).audio(video -> out).build();
                until(v, t, () -> out.written.get() > 0, "出口への音");
                if (fromRenderThread) {
                    v.close();
                    assertEquals(List.of("close@" + Thread.currentThread().getName()), events, "描画の側で閉じればそのスレッド");
                    continue;
                }
                holdNextWrite.set(true);
                Thread render = new Thread(() -> {
                    while (holdNextWrite.get()) v.frame(t[0] += 16, true); // 次に音を書くフレームで止まる
                }, "render");
                render.start();
                writing.await();
                Thread closer = new Thread(v::close, "closer");
                closer.start();
                io.github.bulixengine.test_support.ThreadWaits.waitUntilParked(closer);
                assertEquals(List.of("write-start"), events, "描いている間は閉じない");
                release.countDown();
                closer.join();
                render.join();
                assertEquals(List.of("write-start", "write-end", "close@closer"), events, "フレームが終わってから閉じるスレッドで閉じる");
                assertEquals(List.of(), engine.views());
            }
        }
    }

    /**
     * 頁を開いている間は、画面の外へスクロールした動画も音を流し続け、頁の一時停止もそのまま届く（Chrome と同じ。BX-368 の実機の操作）。以前は音を
     * 描く拍にだけ送っていたので、動画の箱が描かれない間は音が止まり、戻したときに溜まった音を捨てていた。
     */
    @Test
    void aVideoScrolledOutOfViewKeepsSoundingAndObeysThePage() {
        Decoder dec = new Decoder();
        Output out = new Output();
        long[] t = {0};
        String html = "<html><body style='margin:0;background:#fff'><video id='v' src='" + SRC + "'"
                + " style='display:block;width:40px;height:40px'></video><div style='height:5000px'></div></body></html>";
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html(html).size(60, 60).clearColor(0xFFFFFFFF).videos(true).audio(video -> out).build()) {
            until(v, t, () -> v.pixels()[20 * v.pixelWidth() + 20] == RED && out.written.get() > 0, "見えている動画の映像と音");
            v.post(w -> w.scrollTo(0, 3000)).join();
            until(v, t, () -> v.pixels()[20 * v.pixelWidth() + 20] != RED, "動画が画面の外へ出る");
            int before = out.written.get();
            for (int i = 0; i < 20; i++) v.frame(t[0] += 16, true);
            assertTrue(out.written.get() > before, "画面の外でも音を流し続ける: " + before + " → " + out.written.get());

            v.post(w -> ((HTMLMediaElement) w.getDocument().getElementById("v")).pause()).join();
            until(v, t, () -> out.calls.contains("pause true"), "画面の外の動画にも一時停止が届く");
            assertFalse(out.calls.contains("flush"), "溜まった音を捨てない: " + out.calls);
        }
    }

    /** 面を描かないホスト（背を向けた世界の画面）が音だけを進める口（BX-368）。 */
    @Test
    void theSoundGoesOnWithoutDrawingAndStopsWhenTheVideoLeavesTheDocument() {
        Decoder dec = new Decoder();
        Output out = new Output();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = engine.createView().html(page("")).size(60, 60).videos(true).audio(video -> out).build()) {
            until(v, t, () -> out.written.get() > 0, "出口への音");
            int written = out.written.get(), drawn = dec.stream.framesRead.get();
            for (int i = 0; i < 10; i++) v.stepMedia();
            assertTrue(out.written.get() > written, "描かなくても音が進む");
            assertEquals(drawn, dec.stream.framesRead.get(), "絵は読まない");

            v.load("<html><body><p>no video</p></body></html>");
            v.stepLogic(t[0] += 16);
            v.stepMedia();
            assertTrue(out.closed, "文書から外れた動画の音は、描かなくてもその場で止める");
            eventually(dec.stream.closed::get, "復号の流れを閉じる（動画の実行器のスレッド）");
        }
    }
}
