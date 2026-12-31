package io.github.bulixengine.core.l1_base.media.container_demux.byte_source;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.media.container_demux.Demuxers;
import io.github.bulixengine.core.l1_base.media.container_demux.FrameMd5;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.Mp4DemuxerTest;
import io.github.bulixengine.host.HttpFetcher.StreamHead;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * HTTP の範囲取得の入力（{@link HttpByteSource}）の応答の読み方（206・200・416・Content-Range）を偽のサーバーで確かめ、
 * その上で分離器が ffmpeg と同じ包みを出すことを見る（計画書 §3.8 BX-216 ②）。
 */
class HttpByteSourceTest {

    /** 範囲に従う（206）か、無視して全体を返す（200）偽のサーバー。要求の Range を記録する。 */
    private static HttpByteSource.RangeStreamer server(byte[] file, boolean honorRanges, List<String> log) {
        return (url, max, range, consumer) -> {
            log.add(range);
            String[] ab = range.substring(6).split("-");
            long a = Long.parseLong(ab[0]), b = Math.min(Long.parseLong(ab[1]), file.length - 1);
            if (!honorRanges) {
                consumer.accept(new StreamHead(200, file.length, null, "video/mp4", null), new ByteArrayInputStream(file));
            } else if (a >= file.length) {
                consumer.accept(new StreamHead(416, 0, "bytes */" + file.length, null, null), new ByteArrayInputStream(new byte[0]));
            } else {
                consumer.accept(new StreamHead(206, b - a + 1, "bytes " + a + "-" + b + "/" + file.length, "video/mp4", "bytes"),
                        new ByteArrayInputStream(Arrays.copyOfRange(file, (int) a, (int) b + 1)));
            }
        };
    }

    @Test
    void demuxesOverRangeRequestsLikeFfmpeg() throws IOException {
        for (boolean honor : new boolean[]{true, false}) {
            for (String file : List.of("h264_aac_moovlast.mp4", "h264_aac_frag.mp4", "vp9_opus.webm")) {
                byte[] data = FrameMd5.bytes(file);
                List<String> log = new ArrayList<>();
                HttpByteSource src = new HttpByteSource("https://example.test/" + file, server(data, honor, log));
                MediaReader r = new MediaReader(src, 4096, 4);
                Mp4DemuxerTest.assertSameAsFfmpeg(file, Demuxers.open(r), true);
                assertEquals(data.length, src.length(), file + " の全体の長さ");
                assertEquals(!honor, src.rangesIgnored(), file + " で範囲が無視されたか");
                assertTrue(log.stream().allMatch(s -> s.matches("bytes=\\d+-\\d+")), "Range の形: " + log);
            }
        }
    }

    @Test
    void readsPastTheEndAreEndOfStream() throws IOException {
        byte[] data = new byte[100];
        for (int i = 0; i < data.length; i++) data[i] = (byte) i;
        HttpByteSource src = new HttpByteSource("u", server(data, true, new ArrayList<>()));
        byte[] buf = new byte[64];
        assertEquals(36, src.read(64, buf, 0, 64), "最後の塊は短い");
        assertArrayEquals(Arrays.copyOfRange(data, 64, 100), Arrays.copyOf(buf, 36));
        assertEquals(-1, src.read(100, buf, 0, 64), "終わりの先");
        HttpByteSource fresh = new HttpByteSource("u", server(data, true, new ArrayList<>()));
        assertEquals(-1, fresh.read(500, buf, 0, 64), "長さを知らないうちの 416");
        assertEquals(100, fresh.length());
    }

    @Test
    void readsStopAtTheHostCap() throws IOException {
        byte[] data = new byte[100];
        List<String> log = new ArrayList<>();
        HttpByteSource src = new HttpByteSource("u", server(data, true, log), 70);
        byte[] buf = new byte[64];
        assertEquals(6, src.read(64, buf, 0, 64), "上限の手前までだけ読む");
        assertEquals(List.of("bytes=64-69"), log, "上限の先を要求しない");
        assertEquals(-1, src.read(70, buf, 0, 64), "上限の先は終わり");
        assertEquals(1, log.size());
    }

    @Test
    void wrongContentRangeIsAnError() {
        HttpByteSource src = new HttpByteSource("u", (url, max, range, consumer) ->
                consumer.accept(new StreamHead(206, 10, "bytes 10-19/100", null, null), new ByteArrayInputStream(new byte[10])));
        assertThrows(IOException.class, () -> src.read(0, new byte[10], 0, 10), "要求と違う位置の 206");
        HttpByteSource error = new HttpByteSource("u", (url, max, range, consumer) ->
                consumer.accept(new StreamHead(500, 0, null, null, null), new ByteArrayInputStream(new byte[0])));
        assertThrows(IOException.class, () -> error.read(0, new byte[10], 0, 10), "500");
    }

    @Test
    void parsesContentRange() {
        assertArrayEquals(new long[]{0, 99, 1000}, HttpByteSource.parseContentRange("bytes 0-99/1000"));
        assertArrayEquals(new long[]{5, 9, -1}, HttpByteSource.parseContentRange("Bytes 5-9/*"));
        assertArrayEquals(new long[]{-1, -1, 1000}, HttpByteSource.parseContentRange("bytes */1000"));
        assertNull(HttpByteSource.parseContentRange("bytes 9-5/1000"), "逆向き");
        assertNull(HttpByteSource.parseContentRange("bytes 0-1000/1000"), "全体を越える");
        assertNull(HttpByteSource.parseContentRange("items 0-1/2"));
        assertNull(HttpByteSource.parseContentRange("bytes x-1/2"));
        assertNull(HttpByteSource.parseContentRange(null));
    }
}
