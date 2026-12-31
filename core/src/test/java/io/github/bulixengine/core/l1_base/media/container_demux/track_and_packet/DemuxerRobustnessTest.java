package io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import io.github.bulixengine.core.l1_base.media.container_demux.Demuxers;
import io.github.bulixengine.core.l1_base.media.container_demux.FrameMd5;
import io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg.Mp3Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg.OggDemuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.Mp4Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.Mp4DemuxerTest;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import io.github.bulixengine.core.l1_base.media.container_demux.webm.WebmDemuxer;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/**
 * 分離器が壊れた入力（ビットの反転・バイトの書き換え・切り詰め・大きさの欄の極端な値）で {@code IOException} 以外を投げず、
 * 包みの数と大きさが上限（{@link DemuxLimits}）の内に収まることを、種を固定した変異で確かめる（計画書 §3.8 BX-216 ②。
 * 本式のファズは BX-263 ④ の Jazzer の的に足す）。
 */
class DemuxerRobustnessTest {
    private static final List<String> FILES = List.of("h264_aac.mp4", "h264_aac_moovlast.mp4", "h264_aac_frag.mp4", "vp9_opus.webm",
            "vp8_vorbis.webm", "cbr.mp3", "vbr.mp3", "mpeg2_mono.mp3", "opus.ogg", "vorbis.ogg");
    private static final int MUTANTS_PER_FILE = 300;

    @Test
    void mutatedInputsFailOnlyWithIoException() throws IOException {
        SplittableRandom rnd = new SplittableRandom(20261206);
        List<String> files = new java.util.ArrayList<>(FILES);
        files.add("索引つき"); // 乱数の並びを変えないよう最後に足す
        for (String file : files) {
            byte[] original = FILES.contains(file) ? FrameMd5.bytes(file) : Mp4DemuxerTest.indexedSample();
            for (int m = 0; m < MUTANTS_PER_FILE; m++) {
                byte[] data = mutate(original, rnd);
                exercise(file + " の変異 " + m, data, rnd.nextLong());
            }
            for (int cut = 0; cut < original.length; cut += Math.max(1, original.length / 97)) {
                exercise(file + " を " + cut + " で切ったもの", Arrays.copyOf(original, cut), cut);
            }
        }
    }

    private static byte[] mutate(byte[] src, SplittableRandom rnd) {
        byte[] d = src.clone();
        int edits = 1 + rnd.nextInt(8);
        // 見出しを狙う: 半分の書き換えは先頭の 4 KiB へ
        for (int i = 0; i < edits; i++) {
            int at = rnd.nextBoolean() ? rnd.nextInt(Math.min(4096, d.length)) : rnd.nextInt(d.length);
            switch (rnd.nextInt(4)) {
                case 0 -> d[at] ^= (byte) (1 << rnd.nextInt(8));
                case 1 -> d[at] = (byte) rnd.nextInt(256);
                case 2 -> d[at] = (byte) (rnd.nextBoolean() ? 0xFF : 0x00); // 大きさの欄を極端に
                default -> {
                    int n = Math.min(d.length - at, 1 + rnd.nextInt(16));
                    Arrays.fill(d, at, at + n, (byte) 0xFF);
                }
            }
        }
        return rnd.nextInt(5) == 0 ? Arrays.copyOf(d, rnd.nextInt(d.length)) : d;
    }

    /** 開いて全ての包みを読み、途中でシークもする。IOException は許し、ほかの例外は失敗。 */
    private static void exercise(String what, byte[] data, long seed) {
        SplittableRandom rnd = new SplittableRandom(seed);
        try {
            Demuxer d = Demuxers.open(new MediaReader(ByteSource.of(data), 256, 4));
            assertTrue(d.tracks().size() <= DemuxLimits.MAX_TRACKS, what + ": トラックの数");
            MediaPacket p = new MediaPacket();
            long count = 0, bytes = 0;
            while (d.next(p)) {
                assertTrue(p.size >= 0 && p.size <= DemuxLimits.MAX_PACKET_BYTES, what + ": 包みの大きさ " + p.size);
                assertTrue(p.track >= 0 && p.track < d.tracks().size(), what + ": トラックの番号 " + p.track);
                bytes += p.size;
                if (++count == 20) d.seek(rnd.nextLong(3_000_000) - 500_000);
                // 包みは中身から作るので、入力の何倍もの量は出ない（シークで 1 回戻る分を見込む）
                if (count > 4L * data.length + 100 || bytes > 4L * data.length + 1024) fail(what + ": 包みが入力に比べて多すぎる");
            }
        } catch (IOException expected) {
            // 壊れた入力は IOException（MediaFormatException・EOFException を含む）で断る
        } catch (RuntimeException | AssertionError e) {
            throw new AssertionError(what + " で " + e, e);
        }
    }

    @Test
    void unknownFormatIsRejected() {
        assertThrows(MediaFormatException.class, () -> Demuxers.open(MediaReader.of(new byte[]{1, 2, 3, 4, 5, 6, 7, 8, 9})));
        assertThrows(MediaFormatException.class, () -> Demuxers.open(MediaReader.of(new byte[0])));
    }

    @Test
    void probeOpensEachFormat() throws IOException {
        assertEquals(Mp4Demuxer.class, Demuxers.open(MediaReader.of(FrameMd5.bytes("h264_aac_frag.mp4"))).getClass());
        assertEquals(WebmDemuxer.class, Demuxers.open(MediaReader.of(FrameMd5.bytes("vp8_vorbis.webm"))).getClass());
        assertEquals(Mp3Demuxer.class, Demuxers.open(MediaReader.of(FrameMd5.bytes("cbr.mp3"))).getClass());
        assertEquals(OggDemuxer.class, Demuxers.open(MediaReader.of(FrameMd5.bytes("opus.ogg"))).getClass());
    }

    @Test
    void hugeSampleTableIsRefusedBeforeAllocating() {
        // stsz の数の欄に 2^32-1 を書いた MP4 は、配列を確保する前に上限で断る
        byte[] mp4 = FrameMd5.bytesUnchecked("h264_aac.mp4");
        int at = indexOf(mp4, "stsz".getBytes());
        assertTrue(at > 0);
        Arrays.fill(mp4, at + 12, at + 16, (byte) 0xFF); // version/flags(4)・sample_size(4) の後の sample_count
        assertThrows(MediaFormatException.class, () -> Mp4Demuxer.open(MediaReader.of(mp4)));
    }

    private static int indexOf(byte[] h, byte[] n) {
        outer:
        for (int i = 0; i + n.length <= h.length; i++) {
            for (int j = 0; j < n.length; j++) if (h[i + j] != n[j]) continue outer;
            return i;
        }
        return -1;
    }
}
