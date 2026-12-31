package io.github.bulixengine.core.l1_base.media.os_decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.container_demux.Demuxers;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * 分離器から見せる側までの管（{@link DemuxFeed}）の同期を、時刻を中身に書く偽の復号器（{@link FakeDecoder}）と手で進める時計で確かめる
 * （計画書 §3.8 BX-216 ③）: 時刻 t に見せるのは t 以前で最後のフレーム、音は t + {@link DemuxFeed#LEAD_MICROS} までを途切れなく渡す、
 * 復号が遅れたら時刻を止めて飛ばさない、{@code loop} で頭へ戻る。
 */
class DemuxFeedTest {
    private static final long STEP = 1_000_000_000L / 30;

    @Test
    void presentsTheFrameDueAtTheClockAndPacesAudio() throws Exception {
        for (String file : List.of("h264_aac.mp4", "vp9_opus.webm", "vp8_vorbis.webm")) {
            Clock.Manual clock = new Clock.Manual();
            DemuxFeed feed = open(file, clock, pts -> true);
            assertEquals(160, feed.width());
            assertTrue(feed.hasAudio(), file);
            int rate = feed.audioSampleRate();
            assertEquals(2, feed.audioChannels());
            int[] argb = new int[160 * 90];
            ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
            List<Integer> shown = new ArrayList<>();
            long released = 0;
            feed.awaitIdle();
            feed.readFrame(argb); // 時刻 0 を決める（フレームの境に乗らないよう、以後は 1/4 拍ずらして見る）
            clock.advanceNanos(STEP / 4);
            long slack = videoFrameMicros(file) / 2; // フレームの間隔の半分先までのフレームを見せる
            shown.add(0);
            for (int step = 0; step <= 75; step++) {
                feed.awaitIdle();
                long t = (step * STEP + STEP / 4) / 1000;
                if (feed.readFrame(argb)) {
                    shown.add((argb[0] & 0xFF) / 8);
                    assertEquals(Math.min(29, (t + slack) * 15 / 1_000_000), (argb[0] & 0xFF) / 8, file + " の " + t + " µs のフレーム");
                    assertEquals(argb[0], argb[argb.length - 1]);
                }
                for (int n; (n = feed.readAudio(buf, buf.capacity())) > 0; ) {
                    for (int i = 0; i < n / 4; i++) {
                        int v = buf.get(4 * i) & 0xFF | buf.get(4 * i + 1) << 8;
                        assertEquals((released + i) % 30000, v, file + " の " + (released + i) + " 番目の標本");
                    }
                    released += n / 4;
                }
                long due = (t + DemuxFeed.LEAD_MICROS) * rate / 1_000_000;
                if (t + DemuxFeed.LEAD_MICROS < 1_950_000) assertEquals(due, released, file + " の " + t + " µs までに渡す音");
                clock.advanceNanos(STEP);
            }
            assertEquals(30, shown.size(), file + " は全てのフレームを 1 度ずつ見せる: " + shown);
            assertTrue(released >= 2 * rate - rate / 50, file + " の音の長さ " + released);
            feed.close();
        }
    }

    @Test
    void holdsTheClockWhileDecodingLagsInsteadOfSkipping() throws Exception {
        AtomicLong allowedUpTo = new AtomicLong(400_000);
        Clock.Manual clock = new Clock.Manual();
        DemuxFeed feed = open("vp9_opus.webm", clock, pts -> pts <= allowedUpTo.get());
        int[] argb = new int[160 * 90];
        List<Integer> shown = new ArrayList<>();
        for (int step = 0; step < 60; step++) {
            if (step == 40) allowedUpTo.set(Long.MAX_VALUE); // 1.33 秒の後に復号が追いつく
            feed.awaitIdle();
            boolean got = feed.readFrame(argb);
            if (got) shown.add((argb[0] & 0xFF) / 8);
            clock.advanceNanos(STEP);
        }
        for (int i = 0; i < shown.size(); i++) assertEquals(i, shown.get(i), "飛ばさずに順に見せる: " + shown);
        assertTrue(shown.size() >= 13, "待った後も続く: " + shown);
        feed.close();
    }

    @Test
    void holdsTheClockWhileAudioDecodingLagsInsteadOfDroppingSound() throws Exception {
        // 映像の復号は速く、音の復号だけが 0.4 秒で止まる。時刻を映像だけで進めると、遅れて届いた音は遅すぎるとして捨てられ、途中が
        // 抜ける。音の復号が遅れたら時刻を止めて待つ（ブラウザも音が尽きると待つ）。包みを全て受け取る復号器（GStreamer）で復号器の
        // 中で遅れる形は、偽の復号器では流れの終わりの出し切りを再現できないので、Linux の CI の DesktopVideoPlaybackTest が確かめる
        AtomicLong audioUpTo = new AtomicLong(400_000);
        Clock.Manual clock = new Clock.Manual();
        DemuxFeed feed = DemuxFeed.open(Demuxers.open(MediaReader.of(bytes("vp9_opus.webm"))),
                t -> new FakeDecoder(t, t.video() ? pts -> true : pts -> pts <= audioUpTo.get()), clock);
        assertNotNull(feed);
        String label = "音の復号の遅れ";
        int rate = feed.audioSampleRate();
        int[] argb = new int[160 * 90];
        ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
        List<Integer> shown = new ArrayList<>();
        long released = 0;
        for (int step = 0; step < 120; step++) {
            if (step == 40) audioUpTo.set(Long.MAX_VALUE); // 1.33 秒の後に音の復号が追いつく
            feed.awaitIdle();
            if (feed.readFrame(argb)) shown.add((argb[0] & 0xFF) / 8);
            for (int n; (n = feed.readAudio(buf, buf.capacity())) > 0; ) {
                for (int i = 0; i < n / 4; i++) {
                    int v = buf.get(4 * i) & 0xFF | buf.get(4 * i + 1) << 8;
                    assertEquals((released + i) % 30000, v, label + ": " + (released + i) + " 番目の標本（音を捨てずに続けて渡す）");
                }
                released += n / 4;
            }
            clock.advanceNanos(STEP);
        }
        assertTrue(released >= 2 * rate - rate / 50, label + ": 音の長さ " + released);
        for (int i = 0; i < shown.size(); i++) assertEquals(i, shown.get(i), label + ": 飛ばさずに順に見せる: " + shown);
        assertEquals(30, shown.size(), label + ": 全てのフレームを見せる: " + shown);
        feed.close();
    }

    @Test
    void loopsBackToTheStartAndKeepsTheClockRunning() throws Exception {
        Clock.Manual clock = new Clock.Manual();
        List<FakeDecoder> decoders = new ArrayList<>();
        DemuxFeed feed = DemuxFeed.open(Demuxers.open(MediaReader.of(bytes("vp9_opus.webm"))), t -> {
            FakeDecoder d = new FakeDecoder(t, pts -> true);
            decoders.add(d);
            return d;
        }, clock);
        assertNotNull(feed);
        feed.setLoop(true);
        int[] argb = new int[160 * 90];
        ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
        List<Integer> shown = new ArrayList<>();
        long released = 0;
        for (int step = 0; step < 165; step++) {
            feed.awaitIdle();
            if (feed.readFrame(argb)) shown.add((argb[0] & 0xFF) / 8);
            for (int n; (n = feed.readAudio(buf, buf.capacity())) > 0; ) released += n / 4;
            clock.advanceNanos(STEP);
        }
        feed.close();
        int wraps = 0;
        for (int i = 1; i < shown.size(); i++) if (shown.get(i) < shown.get(i - 1)) wraps++;
        assertEquals(2, wraps, "5.5 秒で 2 度頭へ戻る: " + shown);
        assertTrue(shown.size() >= 80, "繰り返しても全てのフレームを見せる: " + shown.size());
        assertTrue(decoders.stream().allMatch(d -> d.flushes == 2), "戻るたびに復号器を空にする");
        // 最後に読んだのは 164 拍目: その時刻の LEAD 先までが渡る
        double due = (164.0 / 30 + DemuxFeed.LEAD_MICROS / 1e6) * 48000;
        assertTrue(Math.abs(released - due) < 48000 * 0.02, "音も続く: " + released + "（期待 " + due + "）");
    }

    @Test
    void endsOnTheLastFrameWithoutLoop() throws Exception {
        Clock.Manual clock = new Clock.Manual();
        DemuxFeed feed = open("h264_aac.mp4", clock, pts -> true);
        int[] argb = new int[160 * 90];
        int last = -1;
        for (int step = 0; step < 120; step++) {
            feed.awaitIdle();
            if (feed.readFrame(argb)) last = (argb[0] & 0xFF) / 8;
            clock.advanceNanos(STEP);
        }
        assertEquals(29, last);
        assertFalse(feed.readFrame(argb), "終わった後は新しいフレームが無い");
        feed.close();
    }

    // ---- 再生の操作（BX-216 ⑤） ----

    @Test
    void pauseFreezesTheClockFramesAndAudio() throws Exception {
        Clock.Manual clock = new Clock.Manual();
        DemuxFeed feed = open("vp9_opus.webm", clock, pts -> true);
        int[] argb = new int[160 * 90];
        ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
        int last = -1;
        for (int step = 0; step < 15; step++) {
            feed.awaitIdle();
            if (feed.readFrame(argb)) last = (argb[0] & 0xFF) / 8;
            while (feed.readAudio(buf, buf.capacity()) > 0) {
                // 鳴らした分は読み捨てる
            }
            clock.advanceNanos(STEP);
        }
        feed.setPaused(true);
        if (feed.readFrame(argb)) last = (argb[0] & 0xFF) / 8;
        long at = feed.positionMicros();
        for (int step = 0; step < 30; step++) {
            clock.advanceNanos(STEP);
            feed.awaitIdle();
            assertFalse(feed.readFrame(argb), "止めている間はフレームが進まない");
            assertEquals(0, feed.readAudio(buf, buf.capacity()), "止めている間は音を渡さない");
            assertEquals(at, feed.positionMicros(), "止めている間は位置が進まない");
        }
        feed.setPaused(false);
        int next = -1;
        for (int step = 0; step < 4 && next < 0; step++) {
            clock.advanceNanos(STEP);
            feed.awaitIdle();
            if (feed.readFrame(argb)) next = (argb[0] & 0xFF) / 8;
        }
        assertEquals(last + 1, next, "再開は止めたフレームの次から（止めた間の分を飛ばさない）");
        feed.close();
    }

    @Test
    void seekShowsTheTargetFrameAndAudioFromTheTarget() throws Exception {
        for (String file : List.of("h264_aac.mp4", "vp9_opus.webm", "vp8_vorbis.webm")) {
            Clock.Manual clock = new Clock.Manual();
            DemuxFeed feed = open(file, clock, pts -> true);
            int rate = feed.audioSampleRate();
            int[] argb = new int[160 * 90];
            ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
            for (int step = 0; step < 5; step++) {
                feed.awaitIdle();
                feed.readFrame(argb);
                while (feed.readAudio(buf, buf.capacity()) > 0) {
                    // 前の位置の音
                }
                clock.advanceNanos(STEP);
            }
            feed.seek(1_200_000);
            assertEquals(1_200_000, feed.positionMicros(), file + ": 移動の直後の位置は目当ての位置");
            feed.awaitIdle();
assertTrue(feed.readFrame(argb), file + ": 移動が終われば目当てのフレームを見せる");
            assertEquals(18, (argb[0] & 0xFF) / 8, file + ": 1.2 秒のフレーム");
            int n = feed.readAudio(buf, buf.capacity());
            assertTrue(n > 0, file + ": 目当ての位置からの音");
            long first = Math.round(1.2 * rate);
            assertEquals(Math.floorMod(first, 30000), buf.get(0) & 0xFF | buf.get(1) << 8, file + ": 最初の音は 1.2 秒の標本");
            assertEquals(1_200_000, feed.positionMicros(), file);
            clock.advanceNanos(STEP * 6); // 0.2 秒進める
            feed.awaitIdle();
            assertTrue(feed.readFrame(argb));
            assertEquals(21, (argb[0] & 0xFF) / 8, file + ": 移動の後も時刻どおりに進む");
            feed.close();
        }
    }

    @Test
    void seekWhilePausedShowsTheTargetFrameAndStaysThere() throws Exception {
        Clock.Manual clock = new Clock.Manual();
        DemuxFeed feed = open("vp9_opus.webm", clock, pts -> true);
        int[] argb = new int[160 * 90];
        feed.awaitIdle();
        feed.readFrame(argb);
        feed.setPaused(true);
        feed.seek(600_000);
        feed.awaitIdle();
        assertTrue(feed.readFrame(argb));
        assertEquals(9, (argb[0] & 0xFF) / 8, "止めたまま動かしても、目当てのフレームを見せる");
        clock.advanceNanos(1_000_000_000L);
        feed.awaitIdle();
        assertFalse(feed.readFrame(argb));
        assertEquals(600_000, feed.positionMicros());
        feed.close();
    }

    @Test
    void speedScalesTheClockAndStretchesAudioToRealTime() throws Exception {
        for (double speed : new double[]{2.0, 0.5}) {
            Clock.Manual clock = new Clock.Manual();
            DemuxFeed feed = open("vp9_opus.webm", clock, pts -> true);
            int rate = feed.audioSampleRate();
            feed.setSpeed(speed);
            int[] argb = new int[160 * 90];
            ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
            long released = 0;
            feed.awaitIdle();
            feed.readFrame(argb);
            clock.advanceNanos(STEP / 4);
            int steps = 15; // 実時間 0.5 秒
            for (int step = 0; step < steps; step++) {
                feed.awaitIdle();
                long t = (step * STEP + STEP / 4) / 1000;
                if (feed.readFrame(argb)) {
                    long media = (long) (t * speed);
                    assertEquals(Math.min(29, (media + 33_333) * 15 / 1_000_000), (argb[0] & 0xFF) / 8, 1, speed + "x の " + t + " µs のフレーム");
                }
                for (int n; (n = feed.readAudio(buf, buf.capacity())) > 0; ) released += n / 4;
                clock.advanceNanos(STEP);
            }
            long real = ((steps - 1) * STEP + STEP / 4) / 1000; // 最後に読んだ時刻
            assertEquals((real + STEP / 1000) * speed, feed.positionMicros(), 40_000, speed + "x の位置（最後に 1 拍進めた後）");
            double due = (real + DemuxFeed.LEAD_MICROS) / 1e6 * rate; // 渡す音は実時間で LEAD 先まで（伸ばした長さ）
            assertEquals(due, released, rate * 0.06, speed + "x で渡した音の実時間の長さ");
            feed.close();
        }
    }

    @Test
    void afterALoopIsTurnedOffTheEndStaysAtTheEnd() throws Exception {
        Clock.Manual clock = new Clock.Manual();
        DemuxFeed feed = open("vp9_opus.webm", clock, pts -> true);
        feed.setLoop(true);
        play(feed, clock, 75); // 2 秒の動画を 1 度繰り返す
        feed.setLoop(false);
        feed.seek(1_500_000);
        play(feed, clock, 60);
        assertTrue(feed.isEnded());
        assertEquals(feed.durationMicros(), feed.positionMicros(), "終わりに着いた位置は長さ（頭へ戻って進み続けない）");
        feed.close();
    }

    /**
     * 復号のスレッドが「進むことが無い」と決めている回りの途中に頼まれた位置の移動を、待たずに行う。以前は頼みを済んだことにして待ちに入り、最大
     * 20 ms 気付かなかった（{@link DemuxFeed#awaitIdle} も移動の前に戻るので、続きの試験がまれに落ちた）。頼む瞬間は、復号のスレッドが時計を読む所で作る。
     */
    @Test
    void aSeekAskedWhileTheDecoderDecidesToWaitIsNotLost() throws Exception {
        Clock.Manual manual = new Clock.Manual();
        Thread reader = Thread.currentThread();
        AtomicReference<Runnable> onDecoderRead = new AtomicReference<>();
        DemuxFeed feed = open("vp9_opus.webm", new Clock() {
            @Override
            public long nanos() {
                Runnable r = Thread.currentThread() == reader ? null : onDecoderRead.getAndSet(null);
                if (r != null) r.run();
                return manual.nanos();
            }

            @Override
            public long millis() {
                return manual.millis();
            }
        }, pts -> true);
        play(feed, manual, 6);
        feed.awaitIdle();
        int[] argb = new int[160 * 90];
        feed.readFrame(argb);
        feed.awaitIdle(); // 今の時刻のフレームは見せ終わり、輪は満ちて、次のフレームが空きを待っている
        onDecoderRead.set(() -> feed.seek(0));
        assertFalse(feed.readFrame(argb), "見せる物は無い（復号のスレッドを 1 回り起こすだけ）");
        while (onDecoderRead.get() != null) Thread.onSpinWait();
        feed.awaitIdle();
        assertTrue(feed.readFrame(argb), "移動は済んでいて、目当てのフレームがある");
        assertEquals(0, (argb[0] & 0xFF) / 8);
        feed.close();
    }

    /** {@code steps} 拍、フレームと音を読みながら時計を進める。 */
    private static void play(DemuxFeed feed, Clock.Manual clock, int steps) throws InterruptedException {
        int[] argb = new int[160 * 90];
        ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
        for (int step = 0; step < steps; step++) {
            feed.awaitIdle();
            feed.readFrame(argb);
            while (feed.readAudio(buf, buf.capacity()) > 0) buf.clear();
            clock.advanceNanos(STEP);
        }
    }

    @Test
    void reportsDurationAndEnd() throws Exception {
        Clock.Manual clock = new Clock.Manual();
        DemuxFeed feed = open("vp9_opus.webm", clock, pts -> true);
        assertEquals(2_008_000, feed.durationMicros());
        int[] argb = new int[160 * 90];
        ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
        assertFalse(feed.isEnded());
        for (int step = 0; step < 90; step++) {
            feed.awaitIdle();
            feed.readFrame(argb);
            while (feed.readAudio(buf, buf.capacity()) > 0) {
                // 鳴らした分
            }
            clock.advanceNanos(STEP);
        }
        assertTrue(feed.isEnded(), "繰り返さずに終わった");
        feed.seek(0);
        assertFalse(feed.isEnded(), "頭へ戻すと終わりではない");
        feed.close();
    }

    private static DemuxFeed open(String file, Clock clock, java.util.function.LongPredicate gate) throws IOException {
        DemuxFeed feed = DemuxFeed.open(Demuxers.open(MediaReader.of(bytes(file))), t -> new FakeDecoder(t, t.video() ? gate : pts -> true), clock);
        assertNotNull(feed, file);
        return feed;
    }

    /** 管が見せるときの余裕の元: 映像の包みの長さ（長さの無い包みなら既定の 33,333 µs）。 */
    private static long videoFrameMicros(String file) throws IOException {
        var demux = Demuxers.open(MediaReader.of(bytes(file)));
        var video = demux.tracks().stream().filter(t -> t.video()).findFirst().orElseThrow();
        var p = new io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket();
        while (demux.next(p)) if (p.track() == video.id() && p.duration() > 0) return video.toMicros(p.duration());
        return 33_333;
    }

    static byte[] bytes(String resource) throws IOException {
        try (InputStream in = DemuxFeedTest.class.getResourceAsStream("/media/" + resource)) {
            if (in == null) throw new IOException("資源が無い: " + resource);
            return in.readAllBytes();
        }
    }
}
