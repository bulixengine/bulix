package io.github.bulixengine.core.l1_base.media.os_decoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.media.NativeCall;
import io.github.bulixengine.platform.media.UnsupportedVideoException;
import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * 1 本の動画の流れ（{@link DemuxFeed}）の寿命（BX-389）: 分離器と復号器の呼び出しが 1 つ失敗しても、復号のスレッドは終わり、分離器と
 * 復号器を 1 度ずつ閉じ、開くのを待つスレッドを必ず起こす。
 */
class MediaStreamLifetimeTest {
    private static final MediaTrack VIDEO = new MediaTrack(1, true, MediaTrack.Codec.VP9, "V_VP9", new byte[0], 1000, 100, 4, 2, 0, 0, 0);
    private static final MediaTrack AUDIO = new MediaTrack(2, false, MediaTrack.Codec.OPUS, "A_OPUS", new byte[0], 1000, 100, 0, 0, 48000, 2, 0);

    /** 包みを返さない（すぐ終わる）分離器。 */
    private static final class EmptyDemuxer implements Demuxer {
        private final Faults faults;
        private final int id;

        EmptyDemuxer(Faults faults) {
            this.faults = faults;
            this.id = faults.made("分離器");
        }

        @Override public List<MediaTrack> tracks() {
            faults.step("tracks");
            return List.of(VIDEO, AUDIO);
        }

        @Override public long durationMicros() {
            faults.step("durationMicros");
            return 100_000;
        }

        @Override public boolean next(MediaPacket into) {
            faults.step("next");
            return false;
        }

        @Override public void seek(long micros) {
            faults.step("seek");
        }

        @Override public void close() {
            faults.delete("分離器", id);
        }
    }

    /** 何も出さない復号器。 */
    private static class Decoder implements TrackDecoder {
        private final Faults faults;
        private final int id;

        Decoder(Faults faults) {
            this.faults = faults;
            this.id = faults.make("復号器");
        }

        @Override public boolean send(byte[] data, int size, long ptsMicros, long durationMicros) {
            faults.step("send");
            return true;
        }

        @Override public void drain() {
            faults.step("drain");
        }

        @Override public boolean receive(Decoded out) throws IOException {
            faults.step("receive");
            return false;
        }

        @Override public void flush() {
            faults.step("flush");
        }

        @Override public void close() {
            faults.delete("復号器", id);
        }
    }

    private static void awaitEnd(Thread decoding) throws InterruptedException {
        if (decoding == null) return;
        decoding.join(5000);
        assertFalse(decoding.isAlive(), "復号のスレッドが終わらない");
    }

    @Test
    void everyCallOfTheDemuxerAndTheDecodersMayFail() {
        assertTrue(Faults.failEveryCall(() -> new Faults.Scene() {
            private final AtomicReference<Thread> decoding = new AtomicReference<>();

            @Override
            protected void live() throws Exception {
                Demuxer demux = new EmptyDemuxer(faults);
                DemuxFeed feed = assertTimeoutPreemptively(Duration.ofSeconds(5), () -> DemuxFeed.open(demux, t -> {
                    decoding.set(Thread.currentThread());
                    Thread.currentThread().setUncaughtExceptionHandler((thread, e) -> { });
                    return new Decoder(faults);
                }, new Clock.Manual()));
                if (feed == null) return;
                feed.awaitIdle();
                feed.seek(0);
                feed.awaitIdle();
                feed.close();
                feed.close();
                assertFalse(feed.readFrame(new int[8]), "閉じた流れはフレームを渡さない");
            }

            @Override
            protected void after(String when) throws Exception {
                awaitEnd(decoding.get());
            }
        }) > 15);
    }

    /** 不具合: 解ける復号器が 1 つも無い動画は、開くのは null で終わるのに、復号のスレッドが回り続けて入力を閉じなかった。 */
    @Test
    void aStreamNobodyCanDecodeEndsItsThreadAndClosesTheInput() throws Exception {
        Faults faults = new Faults();
        AtomicReference<Thread> decoding = new AtomicReference<>();
        assertNull(DemuxFeed.open(new EmptyDemuxer(faults), t -> {
            decoding.set(Thread.currentThread());
            return null;
        }, new Clock.Manual()));
        awaitEnd(decoding.get());
        faults.assertNothingLeft("解けない動画");
    }

    /** 不具合: 開く途中で復号に失敗し、その後始末でも復号器が投げると、残りを閉じず、開くのを待つスレッドを起こさなかった。 */
    @Test
    void aDecoderThatFailsWhileOpeningAndClosingStillWakesTheOpener() throws Exception {
        Faults faults = new Faults();
        AtomicReference<Thread> decoding = new AtomicReference<>();
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertNull(DemuxFeed.open(new EmptyDemuxer(faults), t -> {
            decoding.set(Thread.currentThread());
            Thread.currentThread().setUncaughtExceptionHandler((thread, e) -> { });
            return new Decoder(faults) {
                @Override public boolean receive(Decoded out) throws IOException {
                    throw new IOException("壊れた流れ");
                }

                @Override public void close() {
                    super.close();
                    throw new IllegalStateException("閉じられない");
                }
            };
        }, new Clock.Manual())));
        awaitEnd(decoding.get());
        faults.assertNothingLeft("開く途中の失敗");
    }

    /** 復号器を開く途中のエラー（ネイティブの口が無い）も、開いた物を残さない。 */
    @Test
    void anErrorWhileOpeningTheSecondDecoderClosesTheFirst() throws Exception {
        Faults faults = new Faults();
        AtomicReference<Thread> decoding = new AtomicReference<>();
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertNull(DemuxFeed.open(new EmptyDemuxer(faults), t -> {
            decoding.set(Thread.currentThread());
            Thread.currentThread().setUncaughtExceptionHandler((thread, e) -> { });
            if (!t.video()) throw new UnsatisfiedLinkError("無い");
            return new Decoder(faults);
        }, new Clock.Manual())));
        awaitEnd(decoding.get());
        faults.assertNothingLeft("開く途中のエラー");
    }

    @Test
    void theTracksMayFailBeforeTheThreadStarts() {
        Faults faults = new Faults();
        faults.failAt = 1;
        assertThrows(Faults.Injected.class, () -> DemuxFeed.open(new EmptyDemuxer(faults), t -> null, new Clock.Manual()));
        assertEquals(0, faults.left());
    }

    /** 数えるだけの入力。 */
    private static ByteSource input(Faults faults, byte[] data) {
        int id = faults.made("入力");
        return new ByteSource() {
            @Override public long length() {
                faults.step("length");
                return data.length;
            }

            @Override public int read(long pos, byte[] dst, int off, int len) throws IOException {
                faults.step("read");
                return ByteSource.of(data).read(pos, dst, off, len);
            }

            @Override public void close() {
                faults.delete("入力", id);
            }
        };
    }

    /** 入れ物を見分けて開く途中で失敗しても、GIF として読み終えても、入力を 1 度だけ閉じる。 */
    @Test
    void theInputIsClosedOnceWhateverHappensWhileOpening() {
        NativeCall none = new FaultyGStreamer(new Faults(), true);
        for (byte[] data : List.of(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9}, "GIF89a-broken".getBytes(java.nio.charset.StandardCharsets.US_ASCII), GIF)) {
            Faults.failEveryCall(() -> new Faults.Scene() {
                @Override
                protected void live() throws Exception {
                    OsVideoSource source = new OsVideoSource(none, (url, max, range, consumer) -> { }, new Clock.Manual());
                    if (data == GIF) source.open(input(faults, data)).close();
                    else {
                        try {
                            source.open(input(faults, data));
                        } catch (UnsupportedVideoException expected) {
                            return;
                        }
                        throw new AssertionError("壊れた入力を開けた");
                    }
                }
            });
        }
    }

    /** ホストの流れ（BX-404）は、開く・読む・閉じるのどれが投げても、開いた分を 1 度ずつ閉じる。 */
    @Test
    void theStreamsOfAHostResourceAreClosedOnceWhateverHappens() throws IOException {
        NativeCall none = new FaultyGStreamer(new Faults(), true);
        for (byte[] data : List.of(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9}, GIF)) {
            assertTrue(Faults.failEveryCall(() -> new Faults.Scene() {
                @Override
                protected void live() throws Exception {
                    OsVideoSource source = new OsVideoSource(none, (url, max, range, consumer) -> { }, new Clock.Manual(), () -> Long.MAX_VALUE,
                            (name, max) -> new io.github.bulixengine.core.l1_base.media.container_demux.byte_source.StreamByteSource(() -> stream(faults, data), max));
                    try (var feed = source.open("mymod:media/a")) {
                        assertEquals(data == GIF, feed != null, "開けるのは GIF だけ");
                    } catch (UnsupportedVideoException expected) {
                        assertTrue(data != GIF, "GIF は開ける");
                    }
                }
            }) > 2);
        }
        byte[] ogg = MediaSamples.bytes("opus.ogg"); // 末尾を読んでから先頭へ戻る（2 本の流れを開く）
        assertTrue(Faults.failEveryCall(() -> new Faults.Scene() {
            @Override
            protected void live() throws Exception {
                ByteSource input = new io.github.bulixengine.core.l1_base.media.container_demux.byte_source.StreamByteSource(() -> stream(faults, ogg), Long.MAX_VALUE);
                try (input) {
                    Demuxer demux = io.github.bulixengine.core.l1_base.media.container_demux.Demuxers.open(new io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader(input, 1024, 4));
                    MediaPacket p = new MediaPacket();
                    while (demux.next(p)) { }
                    demux.seek(500_000);
                    demux.next(p);
                }
            }
        }) > 10);
    }

    private static java.io.InputStream stream(Faults faults, byte[] data) {
        int id = faults.make("流れ");
        return new java.io.ByteArrayInputStream(data) {
            @Override public int read(byte[] b, int off, int len) {
                faults.step("read");
                return super.read(b, off, len);
            }

            @Override public void close() {
                faults.delete("流れ", id);
            }
        };
    }

    /** 1 × 1 の GIF。 */
    private static final byte[] GIF = java.util.HexFormat.of().parseHex(
            "47494638396101000100800000ff0000ffffff2c00000000010001000002024401003b");
}
