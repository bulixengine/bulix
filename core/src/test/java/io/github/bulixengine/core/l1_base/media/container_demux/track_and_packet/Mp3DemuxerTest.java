package io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.media.container_demux.FrameMd5;
import io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg.Mp3Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.Mp4DemuxerTest;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * MP3 の分離器（{@link Mp3Demuxer}）が、ffmpeg と同じフレーム（大きさ・中身・表示の時刻）を出すこと（計画書 §3.8 BX-216 ②）。
 * ffmpeg の時刻の単位は 1/14,112,000 秒なので、標本化の周波数の単位に直して比べる。固定のビットレート・可変（Xing）・MPEG-2 の単音を見る。
 */
class Mp3DemuxerTest {

    @Test
    void framesMatchFfmpeg() throws IOException {
        for (String file : List.of("cbr.mp3", "vbr.mp3", "mpeg2_mono.mp3")) {
            FrameMd5 ref = FrameMd5.load(file + ".framemd5");
            Demuxer d = Mp3Demuxer.open(MediaReader.of(FrameMd5.bytes(file)));
            MediaTrack t = d.tracks().get(0);
            long den = ref.timebaseDen().get(0);
            List<FrameMd5.Packet> want = ref.packets().get(0), have = Mp4DemuxerTest.demux(d).get(0);
            assertEquals(want.size(), have.size(), file + " のフレームの数");
            for (int i = 0; i < want.size(); i++) {
                FrameMd5.Packet w = want.get(i), h = have.get(i);
                assertEquals(w.size(), h.size(), file + " " + i + " の大きさ");
                assertEquals(w.md5(), h.md5(), file + " " + i + " の中身");
                // ffmpeg の時刻は 1/14,112,000 秒への換算で数単位の端数を持つ（-353604 = -1105.0125 標本）ので、四捨五入して比べる
                assertEquals(Math.round((double) w.pts() * t.timescale() / den), h.pts(), file + " " + i + " の表示の時刻");
            }
            long dur = d.durationMicros();
            assertTrue(dur > 1_900_000 && dur < 2_200_000, file + " の長さ " + dur);
        }
    }

    @Test
    void seekLandsOnAFrameNearTheTarget() throws IOException {
        for (String file : List.of("cbr.mp3", "vbr.mp3", "mpeg2_mono.mp3")) {
            byte[] data = FrameMd5.bytes(file);
            List<String> all = new ArrayList<>();
            for (FrameMd5.Packet p : Mp4DemuxerTest.demux(Mp3Demuxer.open(MediaReader.of(data))).get(0)) all.add(p.md5());
            Demuxer d = Mp3Demuxer.open(MediaReader.of(data));
            MediaTrack t = d.tracks().get(0);
            long frameMicros = t.toMicros(t.sampleRate() >= 32000 ? 1152 : 576);
            for (long target : new long[]{0, 500_000, 1_000_000, 1_500_000}) {
                d.seek(target);
                MediaPacket p = new MediaPacket();
                assertTrue(d.next(p), file + " " + target + " µs: フレームが出る");
                int at = all.indexOf(FrameMd5.md5(p.data, 0, p.size));
                assertTrue(at >= 0, file + " " + target + " µs: フレームの境に着く");
                long got = t.toMicros(p.pts);
                // 可変のビットレートは目次の百分率から位置を決めるので、2% と 2 フレームまでずれてよい
                assertTrue(Math.abs(got - target) <= 2 * frameMicros + 40_000, file + " " + target + " µs: 着いた時刻 " + got);
            }
        }
    }
}
