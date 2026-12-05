package com.nishiyu.enderframelib.core.media.os;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.core.kernel.Clock;
import com.nishiyu.enderframelib.core.media.demux.Demuxers;
import com.nishiyu.enderframelib.core.media.demux.MediaReader;
import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

/**
 * 分離器から見せる側までの管（{@link DemuxFeed}）の同期を、時刻を中身に書く偽の復号器（{@link FakeDecoder}）と手で進める時計で確かめる
 * （計画書 §3.8 M6i ③）: 時刻 t に見せるのは t 以前で最後のフレーム、音は t + {@link DemuxFeed#LEAD_MICROS} までを途切れなく渡す、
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

    private static DemuxFeed open(String file, Clock clock, java.util.function.LongPredicate gate) throws IOException {
        DemuxFeed feed = DemuxFeed.open(Demuxers.open(MediaReader.of(bytes(file))), t -> new FakeDecoder(t, t.video() ? gate : pts -> true), clock);
        assertNotNull(feed, file);
        return feed;
    }

    /** 管が見せるときの余裕の元: 映像の包みの長さ（長さの無い包みなら既定の 33,333 µs）。 */
    private static long videoFrameMicros(String file) throws IOException {
        var demux = Demuxers.open(MediaReader.of(bytes(file)));
        var video = demux.tracks().stream().filter(t -> t.video()).findFirst().orElseThrow();
        var p = new com.nishiyu.enderframelib.core.media.demux.MediaPacket();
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
