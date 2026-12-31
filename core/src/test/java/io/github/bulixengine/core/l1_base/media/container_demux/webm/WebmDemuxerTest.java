package io.github.bulixengine.core.l1_base.media.container_demux.webm;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l1_base.media.container_demux.FrameMd5;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.Mp4DemuxerTest;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack.Codec;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * WebM の分離器（{@link WebmDemuxer}）が、ffmpeg と同じ包み（トラックごとの時刻・大きさ・中身）を出すこと（計画書 §3.8 BX-216 ②）。
 * VP9 + Opus と VP8 + Vorbis の 2 つを、小さい塊の読み手でも確かめる。
 */
class WebmDemuxerTest {

    @Test
    void packetsMatchFfmpeg() throws IOException {
        for (String file : List.of("vp9_opus.webm", "vp8_vorbis.webm")) {
            byte[] data = FrameMd5.bytes(file);
            Mp4DemuxerTest.assertSameAsFfmpeg(file, WebmDemuxer.open(MediaReader.of(data)), true);
            Mp4DemuxerTest.assertSameAsFfmpeg(file, WebmDemuxer.open(new MediaReader(ByteSource.of(data), 64, 4)), true);
        }
    }

    @Test
    void tracksCarryCodecAndConfig() throws IOException {
        FrameMd5 ref = FrameMd5.load("vp9_opus.webm.framemd5");
        Demuxer d = WebmDemuxer.open(MediaReader.of(FrameMd5.bytes("vp9_opus.webm")));
        MediaTrack v = d.tracks().get(0), a = d.tracks().get(1);
        assertEquals(Codec.VP9, v.codec());
        assertEquals(160, v.width());
        assertEquals(90, v.height());
        assertEquals(Codec.OPUS, a.codec());
        assertEquals(48000, a.sampleRate());
        assertEquals(2, a.channels());
        assertEquals(312, a.delay(), "Opus の pre-skip");
        assertEquals(ref.extradataMd5().get(1), FrameMd5.md5(a.config(), 0, a.config().length), "OpusHead は ffmpeg の extradata と同じ");
        long dur = d.durationMicros();
        assertTrue(dur > 1_900_000 && dur < 2_200_000, "長さ " + dur);
        Demuxer vorbis = WebmDemuxer.open(MediaReader.of(FrameMd5.bytes("vp8_vorbis.webm")));
        assertEquals(Codec.VP8, vorbis.tracks().get(0).codec());
        assertEquals(Codec.VORBIS, vorbis.tracks().get(1).codec());
    }

    @Test
    void seekLandsOnKeyframeAtOrBeforeTarget() throws IOException {
        for (String file : List.of("vp9_opus.webm", "vp8_vorbis.webm")) {
            List<Long> keys = Mp4DemuxerTest.keyframeDts(WebmDemuxer.open(MediaReader.of(FrameMd5.bytes(file))), 0);
            Mp4DemuxerTest.seekCheck(file, WebmDemuxer.open(MediaReader.of(FrameMd5.bytes(file))), keys);
        }
    }
}
