package io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.media.container_demux.Demuxers;
import io.github.bulixengine.core.l1_base.media.container_demux.FrameMd5;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ChannelByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.StreamByteSource;
import io.github.bulixengine.core.l1_base.media.os_decoder.PackedMedia;
import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 先頭からしか読めない流れを読む入力（BX-404）: 圧縮した JAR の中の動画と音が、同じ中身のファイルを開いたときと同じ包みになり、壊れた流れ・途中で切れた
 * 流れ・上限を越える中身でも、開いた流れを全て閉じる。
 */
class StreamByteSourceTest {
    static final List<String> FILES = List.of("h264_aac.mp4", "h264_aac_moovlast.mp4", "h264_aac_frag.mp4", "vp9_opus.webm", "vp8_vorbis.webm", "cbr.mp3",
            "vbr.mp3", "mpeg2_mono.mp3", "opus.ogg", "vorbis.ogg");

    /** 分離器の答えを全て文字にする: トラック・長さ・終わりまでの包み・繰り返し・途中への移動。開けない・読めないなら、その失敗の型。 */
    private static String transcript(ByteSource source, int chunk, int chunks, long seed) {
        StringBuilder out = new StringBuilder();
        Demuxer demux = null;
        try {
            demux = Demuxers.open(new MediaReader(source, chunk, chunks));
            for (MediaTrack t : demux.tracks()) {
                out.append(t.id()).append(' ').append(t.codec()).append(' ').append(t.duration()).append('/').append(t.timescale()).append(' ')
                        .append(t.width()).append('x').append(t.height()).append(' ').append(t.sampleRate()).append(' ').append(t.delay()).append('\n');
            }
            out.append("長さ ").append(demux.durationMicros()).append('\n');
            packets(demux, Integer.MAX_VALUE, out);
            demux.seek(0);
            packets(demux, Integer.MAX_VALUE, out);
            SplittableRandom rnd = new SplittableRandom(seed);
            for (int i = 0; i < 6; i++) {
                long to = rnd.nextLong(1_200_000);
                out.append("移る ").append(to).append('\n');
                demux.seek(to);
                packets(demux, 5, out);
            }
        } catch (IOException e) {
            out.append(e instanceof MediaFormatException ? "形式の失敗" : "読む失敗");
        } finally {
            try {
                if (demux != null) demux.close();
                else source.close();
            } catch (IOException e) {
                throw new AssertionError(e);
            }
        }
        return out.toString();
    }

    private static void packets(Demuxer demux, int max, StringBuilder out) throws IOException {
        MediaPacket p = new MediaPacket();
        for (int n = 0; n < max && demux.next(p); n++) {
            out.append(p.track).append(' ').append(p.dts).append(' ').append(p.pts).append(' ').append(p.duration).append(' ').append(p.key).append(' ')
                    .append(FrameMd5.md5(p.data, 0, p.size)).append('\n');
        }
        out.append("--\n");
    }

    private static Map<String, byte[]> samples() throws IOException {
        Map<String, byte[]> files = new LinkedHashMap<>();
        for (String f : FILES) files.put(f, FrameMd5.bytes(f));
        return files;
    }

    @Test
    void everyFormatInACompressedJarGivesThePacketsOfTheSameFile(@TempDir Path dir) throws IOException {
        Map<String, byte[]> files = samples();
        PackedMedia jar = new PackedMedia(dir.resolve("mod.jar"), files);
        for (String name : files.keySet()) {
            Path file = Files.write(dir.resolve(name), files.get(name));
            for (int[] size : new int[][] {{1 << 20, 8}, {4096, 3}, {512, 8}, {100, 1}}) {
                String expected = transcript(ChannelByteSource.file(file), size[0], size[1], 404);
                assertTrue(expected.lines().count() > 20, name + " の包みが少なすぎる");
                assertEquals(expected, transcript(new StreamByteSource(() -> jar.open(name), Long.MAX_VALUE), size[0], size[1], 404), name + " 塊 " + size[0]);
                assertEquals(0, jar.open.get(), name + ": 流れが残った");
                assertTrue(jar.mostOpen.get() <= StreamByteSource.OPEN, "開いたままの流れ " + jar.mostOpen.get());
            }
        }
    }

    /** 普通の動画と音は、1 回りの再生で数回しか開き直さない（塊が替わるたびに先頭から読み直すと、長い動画ほど遅くなる）。 */
    @Test
    void ordinaryFilesAreReopenedOnlyAFewTimes(@TempDir Path dir) throws IOException {
        PackedMedia jar = new PackedMedia(dir.resolve("mod.jar"), samples());
        for (String name : FILES) {
            jar.opened.set(0);
            Demuxer demux = Demuxers.open(new MediaReader(new StreamByteSource(() -> jar.open(name), Long.MAX_VALUE), 1024, 8));
            MediaPacket p = new MediaPacket();
            while (demux.next(p)) { }
            int first = jar.opened.get();
            demux.seek(0);
            while (demux.next(p)) { }
            demux.close();
            // 断片の MP4 は 1 つの断片（この試料では 12 KB）が覚える量 8 KB より長い
            int most = name.equals("h264_aac_frag.mp4") ? 5 : 3;
            assertTrue(first <= most, name + ": 1 回り目に " + first + " 回開いた");
            assertTrue(jar.opened.get() - first <= most + 1, name + ": 2 回り目に " + (jar.opened.get() - first) + " 回開いた");
        }
    }

    /** どこで切れても、壊れていても、ファイルと同じ所まで読め、同じ種類の失敗になる。 */
    @Test
    void truncatedAndBrokenStreamsEndLikeTheSameFile() throws IOException {
        SplittableRandom rnd = new SplittableRandom(20261231);
        for (String name : FILES) {
            byte[] whole = FrameMd5.bytes(name);
            for (int i = 0; i < 60; i++) {
                byte[] data = i < 40 ? Arrays.copyOf(whole, whole.length * i / 40) : whole.clone();
                if (i >= 40) for (int k = 0; k < 4; k++) data[rnd.nextInt(i < 50 ? 600 : data.length)] = (byte) rnd.nextInt(256);
                AtomicInteger open = new AtomicInteger();
                String what = name + " の " + i;
                assertEquals(transcript(ByteSource.of(data), 700, 4, i), transcript(new StreamByteSource(() -> counted(data, open), Long.MAX_VALUE), 700, 4, i), what);
                assertEquals(0, open.get(), what + ": 流れが残った");
            }
        }
    }

    /** 上限を越えた先は、そこで終わったものとして扱う。 */
    @Test
    void theLimitEndsTheContents() throws IOException {
        for (String name : FILES) {
            byte[] whole = FrameMd5.bytes(name);
            int limit = whole.length * 2 / 3;
            byte[] cut = Arrays.copyOf(whole, limit);
            AtomicInteger open = new AtomicInteger();
            assertEquals(transcript(ByteSource.of(cut), 700, 4, 1), transcript(new StreamByteSource(() -> counted(whole, open), limit), 700, 4, 1), name);
            assertEquals(0, open.get(), name + ": 流れが残った");
            StreamByteSource source = new StreamByteSource(() -> counted(whole, open), limit);
            assertEquals(limit, source.measure(), "数えるのも上限まで");
            source.close();
            assertEquals(0, open.get());
        }
    }

    /** 読む途中で失敗した流れは閉じ、後の読みは新しい流れで続く。どの読みで失敗しても残さない。 */
    @Test
    void aFailingStreamIsClosedAndTheNextReadOpensAnother() throws IOException {
        byte[] data = new byte[10_000];
        new SplittableRandom(1).nextBytes(data);
        AtomicInteger open = new AtomicInteger(), opened = new AtomicInteger();
        StreamByteSource source = new StreamByteSource(() -> {
            InputStream in = counted(data, open);
            return opened.getAndIncrement() > 0 ? in : new FilterInputStream(in) {
                private int left = 3000;

                @Override
                public int read(byte[] b, int off, int len) throws IOException {
                    if (left == 0) throw new IOException("切れた");
                    int n = super.read(b, off, Math.min(len, left));
                    left -= n;
                    return n;
                }
            };
        }, Long.MAX_VALUE);
        byte[] got = new byte[2000];
        assertEquals(2000, source.read(0, got, 0, 2000));
        assertThrows(IOException.class, () -> source.read(2000, got, 0, 2000));
        assertEquals(0, open.get(), "失敗した流れを閉じる");
        assertEquals(2000, source.read(2000, got, 0, 2000));
        assertArrayEquals(Arrays.copyOfRange(data, 2000, 4000), got);
        assertEquals(2, opened.get());
        source.close();
        source.close();
        assertEquals(0, open.get());
        assertThrows(IOException.class, () -> source.read(0, got, 0, 10), "閉じた後は開き直さない");
        assertEquals(2, opened.get());
    }

    @Test
    void streamsThatBreakTheContractFailInsteadOfHanging() {
        assertThrows(IOException.class, () -> new StreamByteSource(() -> null, 100).read(0, new byte[4], 0, 4), "流れが無い");
        assertThrows(IOException.class, () -> new StreamByteSource(() -> new InputStream() {
            @Override public int read() { return 0; }

            @Override public int read(byte[] b, int off, int len) { return 0; }
        }, 100).read(0, new byte[4], 0, 4), "0 バイトを返し続ける流れ");
    }

    /** 無作為な位置の読みは、いつも中身と同じ。長さは終わりを読むか数えると分かり、終わりを越えて読んでも正しい。 */
    @Test
    void randomReadsMatchTheContents() throws IOException {
        SplittableRandom rnd = new SplittableRandom(7);
        for (int round = 0; round < 50; round++) {
            byte[] data = new byte[1 + rnd.nextInt(200_000)];
            rnd.nextBytes(data);
            AtomicInteger open = new AtomicInteger();
            StreamByteSource source = new StreamByteSource(() -> counted(data, open), Long.MAX_VALUE);
            ByteSource expected = ByteSource.of(data);
            List<String> log = new ArrayList<>();
            for (int i = 0; i < 40; i++) {
                long pos = rnd.nextLong(data.length * 5L / 4 + 1);
                int len = 1 + rnd.nextInt(5000);
                log.add(pos + "+" + len);
                byte[] a = new byte[len], b = new byte[len];
                assertEquals(expected.read(pos, a, 0, len), source.read(pos, b, 0, len), () -> String.join(" ", log));
                assertArrayEquals(a, b, () -> String.join(" ", log));
                if (source.length() != ByteSource.UNKNOWN) assertEquals(data.length, source.length());
                if (rnd.nextInt(30) == 0) assertEquals(data.length, source.measure());
            }
            source.close();
            assertEquals(0, open.get());
        }
    }

    private static InputStream counted(byte[] data, AtomicInteger open) {
        open.incrementAndGet();
        return new FilterInputStream(new ByteArrayInputStream(data)) {
            @Override
            public void close() throws IOException {
                open.decrementAndGet();
                super.close();
            }
        };
    }
}
