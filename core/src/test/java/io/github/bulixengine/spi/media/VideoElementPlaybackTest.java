package io.github.bulixengine.spi.media;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.html.HTMLMediaElement;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code <video>} の再生は文書ごと・要素ごとに独立する（BX-367B）。同じ URL の要素どうし（同じビュー・別のビュー）で、一時停止・位置の移動・
 * 消音・削除が他方の映像・位置・音を変えない。同じ URL の文書への交換・{@code src} の変更は古い再生を 1 度だけ終え、遅れて開いた古い流れを
 * 使わない。最後に閉じた後は流れも出口も呼ばれない。以前は再生・操作・保持の鍵が {@code src} の文字列で、同じ URL の要素が 1 本の再生を
 * 分け合い（一時停止が両方に効き、復号器は 1 度しか開かなかった）、同じ URL の文書へ替えても古い再生が続いた。
 *
 * <p>公開 API（{@link BulixEngine}・{@link View}・{@link VideoDecoder}・{@link AudioOutput}）だけを使う。復号の口は動画の実行器の
 * スレッドで開かれるので、そこだけはフレームを回しながら待つ（時刻の主張はしない）。</p>
 */
class VideoElementPlaybackTest {

    private static final int RED = 0xFFFF0000;
    private static final int WHITE = 0xFFFFFFFF;
    private static final String SRC = "https://media.test/clip.mp4";
    private static final String OTHER = "https://media.test/other.mp4";

    /** 開くたびに作る流れ。操作と読み出しを数える。 */
    static final class Stream implements VideoStream {
        final String src;
        final List<String> ops = new CopyOnWriteArrayList<>();
        final AtomicInteger frames = new AtomicInteger();
        final AtomicInteger audioReads = new AtomicInteger();
        final AtomicInteger closes = new AtomicInteger();
        volatile long position;

        Stream(String src) {
            this.src = src;
        }

        @Override public int width() { return 4; }
        @Override public int height() { return 4; }
        @Override public boolean hasAudio() { return true; }
        @Override public int audioSampleRate() { return 48000; }
        @Override public int audioChannels() { return 2; }

        @Override
        public boolean readFrame(int[] argb) {
            frames.incrementAndGet();
            java.util.Arrays.fill(argb, RED);
            return true;
        }

        @Override
        public int readAudio(ByteBuffer dst, int maxBytes) {
            if (closes.get() > 0 || audioReads.incrementAndGet() % 2 == 0) return 0; // 1 拍に 1 塊
            int n = Math.min(4096, maxBytes);
            for (int i = 0; i < n; i++) dst.put(i, (byte) 1);
            return n;
        }

        @Override public void setPaused(boolean p) { ops.add("paused " + p); }

        @Override public void setSpeed(double s) { ops.add("speed " + s); }

        @Override
        public void seek(long micros) {
            ops.add("seek " + micros);
            position = micros;
        }

        @Override public long positionMicros() { return position; }

        @Override public long durationMicros() { return 10_000_000; }

        @Override
        public void close() {
            closes.incrementAndGet();
        }

        boolean paused() {
            return ops.contains("paused true");
        }
    }

    /** 開くたびに新しい流れを返す口。{@code gate} が開くまで {@code held} の URL を開き終えない。 */
    static final class Decoder implements VideoDecoder {
        final List<Stream> streams = new CopyOnWriteArrayList<>();
        volatile String held;
        final CountDownLatch gate = new CountDownLatch(1);
        final CountDownLatch holding = new CountDownLatch(1);

        @Override
        public VideoStream open(String src) {
            Stream s = new Stream(src);
            if (src.equals(held)) {
                holding.countDown();
                io.github.bulixengine.test_support.ThreadWaits.awaitUninterruptibly(gate);
            }
            streams.add(s);
            return s;
        }

        List<String> opened() {
            return streams.stream().map(s -> s.src).toList();
        }
    }

    /** 書かれた量と知らせを覚える出口。閉じた後に呼ばれたら印を付ける。 */
    static final class Output implements AudioOutput {
        final List<String> calls = new CopyOnWriteArrayList<>();
        final AtomicInteger written = new AtomicInteger();
        final AtomicInteger closes = new AtomicInteger();
        volatile boolean usedAfterClose;

        @Override
        public boolean open(int sampleRate, int channels) {
            calls.add("open");
            return true;
        }

        @Override public int available() { return 8192; }

        @Override
        public int write(byte[] pcm, int off, int len) {
            if (closes.get() > 0) usedAfterClose = true;
            written.addAndGet(len);
            return len;
        }

        @Override
        public void pause(boolean p) {
            if (closes.get() > 0) usedAfterClose = true;
            calls.add("pause " + p);
        }

        @Override
        public void flush() {
            if (closes.get() > 0) usedAfterClose = true;
            calls.add("flush");
        }

        @Override
        public void close() {
            closes.incrementAndGet();
            calls.add("close");
        }
    }

    private static final String TWO = "<html><body style='margin:0;background:#fff'>"
            + "<video id='a' src='" + SRC + "' style='position:absolute;left:0;top:0;width:40px;height:40px'></video>"
            + "<video id='b' src='" + SRC + "' style='position:absolute;left:50px;top:0;width:40px;height:40px'></video></body></html>";

    private static String one(String id, String src) {
        return "<html><body style='margin:0;background:#fff'><video id='" + id + "' src='" + src
                + "' style='display:block;width:40px;height:40px'></video></body></html>";
    }

    private static View view(BulixEngine engine, String html, List<Output> outputs) {
        return engine.createView().html(html).size(100, 50).clearColor(WHITE).videos(true).audio(video -> {
            Output o = new Output();
            outputs.add(o);
            return o;
        }).build();
    }

    /** 音の出口の作り手は、その動画の要素のハンドルを受け取る（要素ごとに鳴らす所や音量を変えられる。BX-374）。 */
    @Test
    void theAudioFactoryReceivesTheElement() {
        List<io.github.bulixengine.api.frame.ElementHandle> seen = new CopyOnWriteArrayList<>();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(new Decoder()).build();
             View v = engine.createView().html(TWO).size(100, 50).videos(true).audio(video -> {
                 seen.add(video);
                 return null; // 鳴らさない
             }).build()) {
            until(v, t, () -> seen.size() == 2, "2 つの動画の出口");
            v.post(w -> {
                java.util.Set<String> ids = new java.util.TreeSet<>();
                for (var h : seen) {
                    var element = v.elements().resolve(h).orElseThrow();
                    ids.add(element.getId());
                    assertEquals(v.elements().handle(element), h, "論理の側で作ったハンドルと等しい");
                }
                assertEquals(java.util.Set.of("a", "b"), ids);
            }).join();
        }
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

    /** {@code done} になるまで待つ（動画の実行器のスレッドの仕事。フレームは回さない）。 */
    private static void eventually(BooleanSupplier done, String what) {
        long end = System.nanoTime() + 10_000_000_000L;
        while (!done.getAsBoolean()) {
            assertTrue(System.nanoTime() < end, "届かない: " + what);
            Thread.onSpinWait();
        }
    }

    private static void frames(View v, long[] t, int n) {
        for (int i = 0; i < n; i++) v.frame(t[0] += 16, true);
    }

    private static int pixel(View v, int x, int y) {
        return v.pixels()[y * v.pixelWidth() + x];
    }

    private static <T> T read(View v, Function<Window, T> q) {
        Object[] out = new Object[1];
        v.post(w -> out[0] = q.apply(w)).join();
        @SuppressWarnings("unchecked") T r = (T) out[0];
        return r;
    }

    private static boolean paused(View v, String id) {
        Boolean p = read(v, w -> media(w, id).isPaused());
        return p;
    }

    private static HTMLMediaElement media(Window w, String id) {
        return (HTMLMediaElement) w.getDocument().getElementById(id);
    }

    private static Stream only(List<Stream> streams, java.util.function.Predicate<Stream> p, String what) {
        List<Stream> hit = streams.stream().filter(p).toList();
        assertEquals(1, hit.size(), what + ": " + streams.stream().map(s -> s.ops).toList());
        return hit.get(0);
    }

    private static Output onlyOutput(List<Output> outputs, java.util.function.Predicate<Output> p, String what) {
        List<Output> hit = outputs.stream().filter(p).toList();
        assertEquals(1, hit.size(), what + ": " + outputs.stream().map(o -> o.calls).toList());
        return hit.get(0);
    }

    @Test
    void twoElementsWithTheSameUrlInOneViewAreControlledIndependently() {
        Decoder dec = new Decoder();
        List<Output> outputs = new CopyOnWriteArrayList<>();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = view(engine, TWO, outputs)) {
            until(v, t, () -> pixel(v, 20, 20) == RED && pixel(v, 70, 20) == RED, "2 つの要素の映像");
            until(v, t, () -> outputs.size() == 2 && outputs.stream().allMatch(o -> o.written.get() > 0), "要素ごとの出口への音");
            assertEquals(List.of(SRC, SRC), dec.opened(), "同じ URL でも要素ごとに 1 度ずつ開く");

            // 一時停止は片方だけ
            v.post(w -> media(w, "a").pause()).join();
            until(v, t, () -> dec.streams.stream().anyMatch(Stream::paused), "一時停止が流れに届く");
            frames(v, t, 3);
            Stream sa = only(dec.streams, Stream::paused, "止まった流れは a だけ");
            Stream sb = only(dec.streams, s -> s != sa, "b の流れ");
            Output oa = onlyOutput(outputs, o -> o.calls.contains("pause true"), "止まった出口は a だけ");
            Output ob = onlyOutput(outputs, o -> o != oa, "b の出口");
            assertFalse(paused(v, "b"), "b は止まらない");
            assertTrue(paused(v, "a"));

            // 位置の移動も片方だけ
            v.post(w -> media(w, "b").setCurrentTime(3)).join();
            until(v, t, () -> sb.ops.contains("seek 3000000"), "b の位置の移動が b の流れに届く");
            assertFalse(sa.ops.stream().anyMatch(op -> op.startsWith("seek")), "a の流れは動かさない: " + sa.ops);
            assertEquals(0.0, read(v, w -> media(w, "a").getCurrentTime()), "a の位置は変わらない");
            assertEquals(3.0, read(v, w -> media(w, "b").getCurrentTime()));
            assertFalse(oa.calls.contains("flush"), "a の出口の音は捨てない: " + oa.calls);

            // 消音も片方だけ: a を再開し、b を消す
            v.post(w -> {
                media(w, "a").play();
                w.getDocument().getElementById("b").setAttribute("muted", "");
            }).join();
            until(v, t, () -> oa.calls.contains("pause false") && ob.calls.contains("flush"), "再開と消音が届く");
            int wa = oa.written.get(), wb = ob.written.get();
            frames(v, t, 6);
            assertTrue(oa.written.get() > wa, "a の音は続く");
            assertEquals(wb, ob.written.get(), "消した b の音は出口へ渡さない");
            assertTrue(sb.audioReads.get() > 0, "b の音は読み捨てる（復号を止めない）");

            // 削除も片方だけ
            int framesB = sb.frames.get();
            v.post(w -> w.getDocument().getElementById("a").remove()).join();
            until(v, t, () -> sa.closes.get() > 0 && oa.closes.get() > 0, "消した a の流れと出口を閉じる");
            frames(v, t, 6);
            assertEquals(1, sa.closes.get());
            assertEquals(1, oa.closes.get());
            assertEquals(0, sb.closes.get(), "b の流れは閉じない");
            assertEquals(0, ob.closes.get(), "b の出口は閉じない");
            assertTrue(sb.frames.get() > framesB, "b の映像は進む");
            assertEquals(WHITE, pixel(v, 20, 20), "a の場所は背景");
            assertEquals(RED, pixel(v, 70, 20), "b の映像はそのまま");
            assertEquals(2, dec.streams.size(), "b を開き直さない");
        }
        eventually(() -> dec.streams.stream().allMatch(s -> s.closes.get() > 0), "閉じたら全ての流れを閉じる");
        assertTrue(dec.streams.stream().allMatch(s -> s.closes.get() == 1), "流れは 1 度ずつ閉じる");
        assertTrue(outputs.stream().allMatch(o -> o.closes.get() == 1 && !o.usedAfterClose), "出口は 1 度ずつ閉じ、閉じた後は呼ばない");
    }

    @Test
    void theSameUrlInTwoViewsIsIndependent() {
        Decoder dec = new Decoder();
        List<Output> out1 = new CopyOnWriteArrayList<>(), out2 = new CopyOnWriteArrayList<>();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v2 = view(engine, one("v", SRC), out2)) {
            View v1 = view(engine, one("v", SRC), out1);
            until(v1, t, () -> pixel(v1, 20, 20) == RED && !out1.isEmpty() && out1.get(0).written.get() > 0, "1 つ目のビューの映像と音");
            until(v2, t, () -> pixel(v2, 20, 20) == RED && !out2.isEmpty() && out2.get(0).written.get() > 0, "2 つ目のビューの映像と音");
            assertEquals(2, dec.streams.size(), "ビューごとに開く");
            v1.post(w -> {
                media(w, "v").pause();
                media(w, "v").setCurrentTime(2);
            }).join();
            until(v1, t, () -> dec.streams.stream().anyMatch(Stream::paused), "一時停止が届く");
            Stream s1 = only(dec.streams, Stream::paused, "止まったのは 1 つ目のビューの流れだけ");
            Stream s2 = only(dec.streams, s -> s != s1, "2 つ目のビューの流れ");
            frames(v2, t, 3);
            assertFalse(paused(v2, "v"));
            assertEquals(0.0, read(v2, w -> media(w, "v").getCurrentTime()));
            assertFalse(s2.ops.stream().anyMatch(op -> op.startsWith("seek")), s2.ops.toString());
            v1.close();
            eventually(() -> s1.closes.get() == 1, "閉じたビューの流れを閉じる（閉じる仕事は動画の実行器で動く）");
            int before = out2.get(0).written.get();
            frames(v2, t, 6);
            assertEquals(0, s2.closes.get(), "他のビューの流れは閉じない");
            assertTrue(out2.get(0).written.get() > before, "他のビューの音は続く");
            assertEquals(RED, pixel(v2, 20, 20));
        }
    }

    @Test
    void replacingTheDocumentWithTheSameUrlEndsTheOldPlaybackOnceAndStartsAFreshOne() {
        Decoder dec = new Decoder();
        List<Output> outputs = new CopyOnWriteArrayList<>();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = view(engine, one("old", SRC), outputs)) {
            until(v, t, () -> pixel(v, 20, 20) == RED && !outputs.isEmpty() && outputs.get(0).written.get() > 0, "旧文書の映像と音");
            v.post(w -> {
                media(w, "old").pause();
                media(w, "old").setCurrentTime(4);
                media(w, "old").setPlaybackRate(2);
            }).join();
            until(v, t, () -> dec.streams.get(0).ops.contains("seek 4000000"), "旧文書の操作が届く");
            Stream old = dec.streams.get(0);
            Output oldOut = outputs.get(0);

            v.load(one("fresh", SRC));
            until(v, t, () -> dec.streams.size() == 2 && outputs.size() == 2 && outputs.get(1).written.get() > 0, "新しい文書の要素は新しく開く");
            eventually(() -> old.closes.get() > 0, "旧再生の流れを閉じる");
            frames(v, t, 6);
            assertEquals(1, old.closes.get(), "旧再生の流れを 1 度だけ閉じる");
            assertEquals(1, oldOut.closes.get(), "旧再生の出口を 1 度だけ閉じる");
            assertFalse(oldOut.usedAfterClose);
            Stream fresh = dec.streams.get(1);
            assertEquals(0, fresh.closes.get());
            assertEquals(List.of(), fresh.ops, "新しい再生は旧要素の一時停止・位置・速さを受け継がない");
            assertFalse(paused(v, "fresh"));
            assertEquals(0.0, read(v, w -> media(w, "fresh").getCurrentTime()));
            assertEquals(1.0, read(v, w -> media(w, "fresh").getPlaybackRate()));
            assertEquals(RED, pixel(v, 20, 20));
        }
    }

    @Test
    void changingTheSrcEndsTheOldPlaybackAndDropsItsLateOpen() throws Exception {
        Decoder dec = new Decoder();
        dec.held = SRC;
        List<Output> outputs = new CopyOnWriteArrayList<>();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = view(engine, one("v", SRC), outputs)) {
            v.frame(t[0] += 16, true);
            dec.holding.await(); // SRC を開いている途中で止める
            v.post(w -> {
                media(w, "v").pause();
                media(w, "v").setCurrentTime(5);
                ((Element) media(w, "v")).setAttribute("src", OTHER);
            }).join();
            until(v, t, () -> pixel(v, 20, 20) == RED && !outputs.isEmpty() && outputs.get(0).written.get() > 0, "新しい src の映像と音");
            assertEquals(List.of(OTHER), dec.opened(), "遅れている古い src を待たずに新しい src を開く");
            Stream other = dec.streams.get(0);
            assertEquals(List.of(), other.ops, "新しい src の再生は古い src への操作を受け継がない");
            assertFalse(paused(v, "v"));
            assertEquals(0.0, read(v, w -> media(w, "v").getCurrentTime()));

            dec.gate.countDown(); // 古い src が遅れて開き終わる
            eventually(() -> dec.streams.size() == 2 && dec.streams.get(1).closes.get() == 1, "遅れて開いた古い流れはすぐ閉じる");
            Stream late = dec.streams.get(1);
            frames(v, t, 6);
            assertEquals(SRC, late.src);
            assertEquals(0, late.frames.get(), "遅れて開いた古い流れは描かない");
            assertEquals(0, late.audioReads.get(), "遅れて開いた古い流れの音は読まない");
            assertEquals(1, late.closes.get());
            assertEquals(1, outputs.size(), "古い流れに出口を開かない");
            assertEquals(0, other.closes.get());
        }
    }

    @Test
    void afterTheLastCloseNothingPlaysWritesOrWakes() {
        Decoder dec = new Decoder();
        List<Output> outputs = new CopyOnWriteArrayList<>();
        long[] t = {0};
        BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
        View v = view(engine, TWO, outputs);
        until(v, t, () -> outputs.size() == 2 && outputs.stream().allMatch(o -> o.written.get() > 0), "2 つの要素の音");
        v.post(w -> {
            media(w, "a").pause();
            media(w, "b").pause();
        }).join();
        until(v, t, () -> dec.streams.stream().allMatch(Stream::paused), "両方の一時停止が届く");
        frames(v, t, 2);
        assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs(), "両方止めたら起こさない");
        v.post(w -> media(w, "b").play()).join();
        assertEquals(0, v.untilNextFrameMs(), "片方の再開は写すために起こす");
        frames(v, t, 2);
        v.load("<html><body><p>no video</p></body></html>");
        until(v, t, () -> dec.streams.stream().allMatch(s -> s.closes.get() == 1), "文書を替えたら全ての流れを閉じる");
        frames(v, t, 2);
        assertEquals(Double.POSITIVE_INFINITY, v.untilNextFrameMs(), "閉じた再生のために起こさない");
        v.close();
        engine.close();
        int[] reads = dec.streams.stream().mapToInt(s -> s.frames.get() + s.audioReads.get()).toArray();
        assertEquals(2, dec.streams.size());
        assertTrue(dec.streams.stream().allMatch(s -> s.closes.get() == 1), "流れは 1 度ずつ閉じる");
        assertTrue(outputs.stream().allMatch(o -> o.closes.get() == 1 && !o.usedAfterClose), "出口は 1 度ずつ閉じ、閉じた後は呼ばない");
        assertEquals(java.util.Arrays.toString(reads),
                java.util.Arrays.toString(dec.streams.stream().mapToInt(s -> s.frames.get() + s.audioReads.get()).toArray()), "閉じた後は読まない");
    }

    /** 文書から外した要素の再生は終わり、戻すと今の位置から続く（頭から流し直さない。止めた状態も保つ）。 */
    @Test
    void aRemovedAndReinsertedElementContinuesFromItsPosition() {
        Decoder dec = new Decoder();
        List<Output> outputs = new CopyOnWriteArrayList<>();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = view(engine, one("v", SRC), outputs)) {
            until(v, t, () -> pixel(v, 20, 20) == RED, "映像");
            v.post(w -> media(w, "v").setCurrentTime(3)).join();
            until(v, t, () -> dec.streams.get(0).ops.contains("seek 3000000"), "位置の移動が届く");
            Object[] kept = new Object[1];
            v.post(w -> {
                Element el = w.getDocument().getElementById("v");
                kept[0] = el;
                el.remove();
            }).join();
            until(v, t, () -> dec.streams.get(0).closes.get() == 1 && outputs.get(0).closes.get() == 1, "外した要素の流れと出口を閉じる");
            v.post(w -> w.getDocument().getBody().appendChild((Element) kept[0])).join();
            until(v, t, () -> dec.streams.size() == 2 && pixel(v, 20, 20) == RED, "戻した要素を開き直す");
            frames(v, t, 3);
            Stream again = dec.streams.get(1);
            assertTrue(again.ops.contains("seek 3000000"), "今の位置から続ける: " + again.ops);
            assertEquals(3.0, read(v, w -> media(w, "v").getCurrentTime()));
            assertFalse(paused(v, "v"));
        }
    }

    /** {@code @} を含む URL はそのまま復号の口へ渡す（以前は末尾の {@code @…} を「別々に流す印」として外し、別の URL を開いた）。 */
    @Test
    void anUrlWithAnAtSignIsOpenedAsWritten() {
        Decoder dec = new Decoder();
        String at = "https://media.test/clip@2x.mp4";
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = view(engine, one("v", at), new CopyOnWriteArrayList<>())) {
            until(v, t, () -> pixel(v, 20, 20) == RED, "映像");
            assertEquals(List.of(at), dec.opened());
        }
    }

    /**
     * エンジンが定めない形の {@code src}（ホストの資源の名前。例 {@code mymod:media/clip.mp4}）は、そのままホストの復号の口へ渡す。以前は
     * {@code http(s)} とローカルの線引きの中のファイルだけを渡し、名前は口へ届く前に捨てていたので、MOD の同梱の動画が全て黒いままだった
     * （BX-368 の実機の操作の V-1〜V-4。MOD の口は名前を開けるが、頁から一度も呼ばれなかった）。
     */
    @Test
    void aHostNamedSourceReachesTheHostDecoder() {
        Decoder dec = new Decoder();
        long[] t = {0};
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = view(engine, one("a", "mymod:media/clip.mp4"), new CopyOnWriteArrayList<>())) {
            until(v, t, () -> pixel(v, 20, 20) == RED, "名前の動画の映像");
            assertEquals(List.of("mymod:media/clip.mp4"), dec.opened(), "名前をそのまま渡す");
        }
    }

    /** エンジンが自分で扱う形（{@code data:}・線引きの無い {@code file:}・{@code javascript:}）は、復号の口へ渡さない。 */
    @Test
    void formsTheEngineOwnsDoNotReachTheDecoder() {
        Decoder dec = new Decoder();
        long[] t = {0};
        String html = "<html><body style='margin:0'>"
                + "<video src='data:video/mp4;base64,AAAA' style='display:block;width:10px;height:10px'></video>"
                + "<video src='file:///C:/secret.mp4' style='display:block;width:10px;height:10px'></video>"
                + "<video src='javascript:alert(1)' style='display:block;width:10px;height:10px'></video>"
                + "<video src='" + SRC + "' style='display:block;width:10px;height:10px'></video></body></html>";
        try (BulixEngine engine = BulixEngine.builder().videoDecoder(dec).build();
             View v = view(engine, html, new CopyOnWriteArrayList<>())) {
            until(v, t, () -> !dec.opened().isEmpty(), "http の動画");
            frames(v, t, 5);
            assertEquals(List.of(SRC), dec.opened());
        }
    }
}
