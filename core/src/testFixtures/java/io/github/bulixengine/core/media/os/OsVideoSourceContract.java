package io.github.bulixengine.core.media.os;

import io.github.bulixengine.platform.media.NativeCall;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import io.github.bulixengine.core.kernel.Clock;
import io.github.bulixengine.core.media.demux.HttpByteSource;
import io.github.bulixengine.host.HttpFetcher.StreamHead;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 本番の経路（{@link OsVideoSource}: HTTP の範囲取得 → 分離器 → OS のデコーダ → 同期）を通して、映像の全てのフレームを 1 度ずつ見せ、
 * 渡す音が時刻 0 からの正弦波になることを見る（計画書 §3.8 M6i ③）。{@code loop} で頭へ戻ったとき、復号器を空にして続けられることも見る。
 * この OS にデコーダが無ければ飛ばす。
 *
 * <p>OS を呼ぶ口 {@link NativeCall} の実装ごとに同じ試験を回す契約（JNA 版は {@code :core} の {@code OsVideoSourceTest}、FFM 版は
 * デスクトップのモジュールの {@code FfmOsVideoSourceTest}。M6i）。
 */
public abstract class OsVideoSourceContract {
    /** 試す OS を呼ぶ口（試験ごとに新しく作る）。 */
    protected abstract NativeCall nativeCall();

    private static final long STEP = 1_000_000_000L / 30;

    @Test
    protected void playsVideoAndAudioThroughTheOsDecoders() throws Exception {
        int played = 0;
        for (String file : List.of("h264_aac.mp4", "vp9_opus.webm", "vp8_vorbis.webm")) {
            Clock.Manual clock = new Clock.Manual();
            DemuxFeed feed = open(file, clock);
            if (feed == null) continue;
            assertEquals(160, feed.width(), file);
            assertEquals(90, feed.height(), file);
            List<short[]> audio = new ArrayList<>();
            int frames = run(feed, clock, 80, audio);
            feed.close();
            assertEquals(30, frames, file + " のフレームを全て見せる");
            assumeTrue(feed.hasAudio(), file + " の音声のデコーダが無い");
            OsDecoderContract.checkSine(file + "（管を通して）", audio, List.of(0L), feed.audioChannels(), feed.audioSampleRate(), 440);
            played++;
        }
        assumeTrue(played > 0, "この環境に動画のデコーダが無い");
    }

    /** 単体アプリのローカルの動画: {@code file:} の URI をファイルの口で読み、HTTP と同じに全てのフレームと時刻 0 からの音を渡す（M6i）。 */
    @Test
    protected void playsLocalFilesThroughTheOsDecoders() throws Exception {
        int played = 0;
        for (String file : List.of("h264_aac.mp4", "vp9_opus.webm")) {
            Clock.Manual clock = new Clock.Manual();
            String uri = MediaSamples.path(file).toAbsolutePath().toUri().toString();
            DemuxFeed feed;
            try {
                feed = (DemuxFeed) new OsVideoSource(nativeCall(), (u, m, r, c) -> {
                    throw new AssertionError("ローカルのファイルは HTTP を通らない: " + u);
                }, clock).open(uri);
            } catch (io.github.bulixengine.platform.media.UnsupportedVideoException e) {
                System.out.println("OS-DECODER なし: " + file + " " + e.getMessage());
                continue;
            }
            List<short[]> audio = new ArrayList<>();
            int frames = run(feed, clock, 80, audio);
            feed.close();
            assertEquals(30, frames, file + " のフレームを全て見せる");
            if (feed.hasAudio()) {
                OsDecoderContract.checkSine(file + "（ローカルのファイル）", audio, List.of(0L), feed.audioChannels(), feed.audioSampleRate(), 440);
            }
            played++;
        }
        assumeTrue(played > 0, "この環境に動画のデコーダが無い");
    }

    @Test
    protected void loopsWithTheOsDecoders() throws Exception {
        Clock.Manual clock = new Clock.Manual();
        DemuxFeed feed = open("vp9_opus.webm", clock);
        assumeTrue(feed != null, "この環境に VP9 のデコーダが無い");
        feed.setLoop(true);
        List<short[]> audio = new ArrayList<>();
        int frames = run(feed, clock, 165, audio);
        feed.close();
        assertTrue(frames >= 80, "5.5 秒で 3 回り目まで見せる: " + frames);
        long samples = audio.stream().mapToLong(a -> a.length).sum() / Math.max(1, feed.audioChannels());
        double due = (164.0 / 30 + DemuxFeed.LEAD_MICROS / 1e6) * feed.audioSampleRate(); // 最後に読んだ拍の LEAD 先まで
        assertTrue(Math.abs(samples - due) < feed.audioSampleRate() * 0.05, "音も続く: " + samples + "（期待 " + due + "）");
    }

    @Test
    protected void unknownContainersAreUnsupportedNotFailures() {
        byte[] page = "<!DOCTYPE html><html><body>not a video</body></html>".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        var source = new OsVideoSource(nativeCall(), server(page), new Clock.Manual());
        org.junit.jupiter.api.Assertions.assertThrows(io.github.bulixengine.platform.media.UnsupportedVideoException.class,
                () -> source.open("https://example.test/page.html"), "動画でない応答は「この環境では再生できない」（取得の失敗と分ける）");
    }

    /** 1/30 秒ずつ時計を進め、見せたフレームの数を返す。渡された音を {@code audio} へ足す（1 つの続いた塊として）。 */
    public static int run(DemuxFeed feed, Clock.Manual clock, int steps, List<short[]> audio) throws InterruptedException {
        int[] argb = new int[feed.width() * feed.height()];
        ByteBuffer buf = ByteBuffer.allocateDirect(1 << 16);
        List<Short> pcm = new ArrayList<>();
        int frames = 0;
        for (int step = 0; step < steps; step++) {
            feed.awaitIdle();
            if (feed.readFrame(argb)) frames++;
            for (int n; (n = feed.readAudio(buf, buf.capacity())) > 0; ) for (int i = 0; i < n / 2; i++) pcm.add((short) (buf.get(2 * i) & 0xFF | buf.get(2 * i + 1) << 8));
            clock.advanceNanos(STEP);
        }
        short[] all = new short[pcm.size()];
        for (int i = 0; i < all.length; i++) all[i] = pcm.get(i);
        audio.add(all);
        return frames;
    }

    /** この OS でどのトラックも解けなければ {@code null}（{@link OsVideoSource#open} は「再生できない」を例外で知らせる）。 */
    private DemuxFeed open(String file, Clock clock) throws Exception {
        byte[] data = MediaSamples.bytes(file);
        try {
            return (DemuxFeed) new OsVideoSource(nativeCall(), server(data), clock).open("https://example.test/" + file);
        } catch (io.github.bulixengine.platform.media.UnsupportedVideoException e) {
            System.out.println("OS-DECODER なし: " + file + " " + e.getMessage());
            return null;
        }
    }

    /** 範囲に従う（206）偽のサーバー。 */
    public static HttpByteSource.RangeStreamer server(byte[] file) {
        return (url, max, range, consumer) -> {
            String[] ab = range.substring(6).split("-");
            long a = Long.parseLong(ab[0]), b = Math.min(Long.parseLong(ab[1]), file.length - 1);
            if (a >= file.length) {
                consumer.accept(new StreamHead(416, 0, "bytes */" + file.length, null, null), new ByteArrayInputStream(new byte[0]));
            } else {
                consumer.accept(new StreamHead(206, b - a + 1, "bytes " + a + "-" + b + "/" + file.length, "video/mp4", "bytes"),
                        new ByteArrayInputStream(Arrays.copyOfRange(file, (int) a, (int) b + 1)));
            }
        };
    }
}
