package com.nishiyu.enderframelib.core.media.demux;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.nishiyu.enderframelib.core.media.demux.MediaTrack.Codec;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.junit.jupiter.api.Test;

/**
 * MP4 の分離器（{@link Mp4Demuxer}）が、ffmpeg と同じ包み（トラックごとの時刻・大きさ・中身）を出すこと（計画書 §3.8 M6i ②）。
 * moov が前・後ろ・断片の MP4 の 3 つを、小さい塊（64 バイト × 4）の読み手でも確かめる（範囲取得で飛びながら読む形）。
 */
class Mp4DemuxerTest {

    static Map<Integer, List<FrameMd5.Packet>> demux(Demuxer d) throws IOException {
        Map<Integer, List<FrameMd5.Packet>> out = new TreeMap<>();
        MediaPacket p = new MediaPacket();
        while (d.next(p)) {
            out.computeIfAbsent(p.track, k -> new ArrayList<>()).add(new FrameMd5.Packet(p.dts, p.pts, p.duration, p.size, FrameMd5.md5(p.data, 0, p.size)));
        }
        return out;
    }

    /** トラックごとに、ffmpeg の一覧と大きさ・中身・時刻が全て一致する（長さは最後の包みを除く）。 */
    static void assertSameAsFfmpeg(String file, Demuxer d, boolean checkTimes) throws IOException {
        FrameMd5 ref = FrameMd5.load(file + ".framemd5");
        assertEquals(ref.packets().keySet().size(), d.tracks().size(), "トラックの数");
        for (MediaTrack t : d.tracks()) assertEquals(ref.timebaseDen().get(t.id()).longValue(), t.timescale(), "時刻の単位 " + t.id());
        Map<Integer, List<FrameMd5.Packet>> got = demux(d);
        for (var e : ref.packets().entrySet()) {
            List<FrameMd5.Packet> want = e.getValue(), have = got.getOrDefault(e.getKey(), List.of());
            assertEquals(want.size(), have.size(), file + " トラック " + e.getKey() + " の包みの数");
            for (int i = 0; i < want.size(); i++) {
                FrameMd5.Packet w = want.get(i), h = have.get(i);
                String at = file + " トラック " + e.getKey() + " の " + i + " 個目";
                assertEquals(w.size(), h.size(), at + " の大きさ");
                assertEquals(w.md5(), h.md5(), at + " の中身");
                if (checkTimes) {
                    assertEquals(w.dts(), h.dts(), at + " の復号の時刻");
                    assertEquals(w.pts(), h.pts(), at + " の表示の時刻");
                }
            }
        }
    }

    @Test
    void packetsMatchFfmpeg() throws IOException {
        for (String file : List.of("h264_aac.mp4", "h264_aac_moovlast.mp4", "h264_aac_frag.mp4")) {
            byte[] data = FrameMd5.bytes(file);
            assertSameAsFfmpeg(file, Mp4Demuxer.open(MediaReader.of(data)), true);
            // 小さい塊で読む（塊の境をまたぐ数値・箱）
            assertSameAsFfmpeg(file, Mp4Demuxer.open(new MediaReader(ByteSource.of(data), 64, 4)), true);
        }
    }

    @Test
    void tracksCarryCodecAndConfig() throws IOException {
        FrameMd5 ref = FrameMd5.load("h264_aac.mp4.framemd5");
        Demuxer d = Mp4Demuxer.open(MediaReader.of(FrameMd5.bytes("h264_aac.mp4")));
        MediaTrack v = d.tracks().get(0), a = d.tracks().get(1);
        assertTrue(v.video());
        assertEquals(Codec.H264, v.codec());
        assertEquals(160, v.width());
        assertEquals(90, v.height());
        assertEquals(ref.extradataMd5().get(0), FrameMd5.md5(v.config(), 0, v.config().length), "avcC は ffmpeg の extradata と同じ");
        assertFalse(a.video());
        assertEquals(Codec.AAC, a.codec());
        assertEquals(48000, a.sampleRate());
        assertEquals(2, a.channels());
        assertEquals(ref.extradataMd5().get(1), FrameMd5.md5(a.config(), 0, a.config().length), "AudioSpecificConfig は ffmpeg の extradata と同じ");
        long dur = d.durationMicros();
        assertTrue(dur > 1_900_000 && dur < 2_200_000, "長さ " + dur);
    }

    @Test
    void seekLandsOnKeyframeAtOrBeforeTarget() throws IOException {
        for (String file : List.of("h264_aac.mp4", "h264_aac_frag.mp4")) seekCheck(file);
    }

    /** 映像のキーフレームの復号の時刻の一覧（先頭から読んで集める）。 */
    static List<Long> keyframeDts(Demuxer d, int track) throws IOException {
        List<Long> keys = new ArrayList<>();
        MediaPacket p = new MediaPacket();
        while (d.next(p)) if (p.track == track && p.key) keys.add(p.dts);
        return keys;
    }

    /** どの目標でも、最初に出る映像は「目標以前で最後のキーフレーム」（目標が先頭より前なら最初のキーフレーム）で、音声もその時刻から出る。 */
    static void seekCheck(String file, Demuxer d, List<Long> keys) throws IOException {
        MediaTrack v = d.tracks().get(0);
        Long firstAudio = null;
        MediaPacket q = new MediaPacket();
        while (firstAudio == null && d.next(q)) if (q.track != 0) firstAudio = q.dts;
        assertTrue(keys.size() >= 2, file + ": キーフレームが 2 つ以上ある見本");
        for (long target : new long[]{-5, 0, 300_000, 700_000, 1_000_000, 1_400_000, 1_999_000, 10_000_000}) {
            long want = keys.get(0);
            for (long k : keys) if (v.toMicros(k) <= target) want = k;
            d.seek(target);
            MediaPacket p = new MediaPacket();
            Long video = null, audio = null;
            while ((video == null || audio == null) && d.next(p)) {
                if (p.track == 0 && video == null) {
                    video = p.dts;
                    assertTrue(p.key, file + " " + target + " µs: 最初の映像はキーフレーム");
                }
                if (p.track != 0 && audio == null) audio = p.dts;
            }
            assertEquals(want, video, file + " " + target + " µs: 着いたキーフレーム");
            if (audio != null) {
                // 音声はキーフレームの時刻の近くから（その時刻に音声がまだ無ければ、音声の最初の標本から）。断片の MP4 は
                // キーフレームの時刻の音声が 1 つ前の断片にあり、読み直した断片の最初の音声が少し後になる（同期が吸収する）
                long gap = v.toMicros(want) - d.tracks().get(1).toMicros(audio);
                assertTrue(Math.abs(gap) < 50_000 || gap < 0 && audio.equals(firstAudio),
                        file + " " + target + " µs: 音声の始まり（差 " + gap + " µs）");
            }
        }
    }

    private static void seekCheck(String file) throws IOException {
        List<Long> keys = keyframeDts(Mp4Demuxer.open(MediaReader.of(FrameMd5.bytes(file))), 0);
        seekCheck(file, Mp4Demuxer.open(MediaReader.of(FrameMd5.bytes(file))), keys);
    }

    @Test
    void truncatedFileEndsWherePacketsStop() throws IOException {
        byte[] data = FrameMd5.bytes("h264_aac.mp4");
        int full = demux(Mp4Demuxer.open(MediaReader.of(data))).values().stream().mapToInt(List::size).sum();
        byte[] cut = java.util.Arrays.copyOf(data, data.length * 2 / 3);
        int got = demux(Mp4Demuxer.open(MediaReader.of(cut))).values().stream().mapToInt(List::size).sum();
        assertTrue(got > 0 && got < full, "切れたファイルは途中まで読める: " + got + " / " + full);
    }

    @Test
    void dopsBecomesOpusHead() throws IOException {
        // dOps: 版 0・2 チャンネル・pre-skip 312・48000 Hz・利得 0・配置 0
        byte[] dops = {0, 2, 0x01, 0x38, 0, 0, (byte) 0xBB, (byte) 0x80, 0, 0, 0};
        byte[] head = Mp4SampleEntry.opusHead(dops);
        assertArrayEquals(new byte[]{'O', 'p', 'u', 's', 'H', 'e', 'a', 'd', 1, 2, 0x38, 0x01, (byte) 0x80, (byte) 0xBB, 0, 0, 0, 0, 0}, head);
    }
}
