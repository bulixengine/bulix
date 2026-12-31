package io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.media.container_demux.FrameMd5;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.Mp4DemuxerTest;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack.Codec;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Ogg の分離器（{@link OggDemuxer}）が、ffmpeg と同じ包み（時刻・長さ・大きさ・中身）を出すこと（計画書 §3.8 BX-216 ②）。
 * Opus（pre-skip の分だけ負から始まり、最後の包みを granule で切る）と Vorbis（窓の大きさから長さを求める）を見る。
 */
class OggDemuxerTest {
    private static final List<String> FILES = List.of("opus.ogg", "vorbis.ogg");

    @Test
    void packetsMatchFfmpeg() throws IOException {
        for (String file : FILES) {
            byte[] data = FrameMd5.bytes(file);
            for (MediaReader r : new MediaReader[]{MediaReader.of(data), new MediaReader(ByteSource.of(data), 64, 4)}) {
                Demuxer d = OggDemuxer.open(r);
                Mp4DemuxerTest.assertSameAsFfmpeg(file, d, true);
            }
            List<FrameMd5.Packet> want = FrameMd5.load(file + ".framemd5").packets().get(0);
            List<FrameMd5.Packet> have = Mp4DemuxerTest.demux(OggDemuxer.open(MediaReader.of(data))).get(0);
            for (int i = 0; i < want.size(); i++) assertEquals(want.get(i).duration(), have.get(i).duration(), file + " " + i + " の長さ");
        }
    }

    @Test
    void tracksCarryCodecAndConfig() throws IOException {
        for (String file : FILES) {
            FrameMd5 ref = FrameMd5.load(file + ".framemd5");
            Demuxer d = OggDemuxer.open(MediaReader.of(FrameMd5.bytes(file)));
            MediaTrack t = d.tracks().get(0);
            assertEquals(file.startsWith("opus") ? Codec.OPUS : Codec.VORBIS, t.codec());
            assertEquals(ref.extradataMd5().get(0), FrameMd5.md5(t.config(), 0, t.config().length), file + " の設定は ffmpeg の extradata と同じ");
            assertEquals(ref.timebaseDen().get(0), t.timescale());
            long dur = d.durationMicros();
            assertTrue(dur > 1_950_000 && dur < 2_050_000, file + " の長さ " + dur);
        }
        assertEquals(312, OggDemuxer.open(MediaReader.of(FrameMd5.bytes("opus.ogg"))).tracks().get(0).delay(), "pre-skip");
    }

    @Test
    void seekResumesWithTheSameTimestampsAsReadingThrough() throws IOException {
        for (String file : FILES) {
            byte[] data = FrameMd5.bytes(file);
            Map<Integer, List<FrameMd5.Packet>> all = Mp4DemuxerTest.demux(OggDemuxer.open(MediaReader.of(data)));
            Demuxer d = OggDemuxer.open(MediaReader.of(data));
            MediaTrack t = d.tracks().get(0);
            for (long target : new long[]{0, 300_000, 1_000_000, 1_700_000, 5_000_000}) {
                d.seek(target);
                MediaPacket p = new MediaPacket();
                if (!d.next(p)) {
                    assertTrue(target > d.durationMicros(), file + " " + target + " µs: 終わりより前なら包みが出る");
                    continue;
                }
                // 最初の包みは終わりの時刻が、次の包みは時刻が、通して読んだときと同じ（Vorbis の最初の包みは前の窓を見ていない）
                String md5 = FrameMd5.md5(p.data(), 0, p.size());
                long end = p.pts() + p.duration();
                assertTrue(all.get(0).stream().anyMatch(x -> x.md5().equals(md5) && x.pts() + x.duration() == end),
                        file + " " + target + " µs: 通して読んだときと同じ包み・同じ終わり " + end);
                MediaPacket second = new MediaPacket();
                if (d.next(second)) {
                    String md5b = FrameMd5.md5(second.data(), 0, second.size());
                    assertTrue(all.get(0).stream().anyMatch(x -> x.md5().equals(md5b) && x.pts() == second.pts() && x.duration() == second.duration()),
                            file + " " + target + " µs: 次の包みは時刻も長さも同じ " + second.pts());
                }
                long got = t.toMicros(p.pts());
                assertTrue(got <= Math.max(target, 0) + 1, file + " " + target + " µs: 先を越えない " + got);
                // ページは 1 秒まで。Opus はさらに 80 ms 前から
                assertTrue(target - got <= 1_100_000, file + " " + target + " µs: 着いた時刻 " + got);
            }
        }
    }
}
