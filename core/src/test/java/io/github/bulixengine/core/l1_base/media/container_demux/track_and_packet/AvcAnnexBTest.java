package io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import io.github.bulixengine.core.l1_base.media.container_demux.FrameMd5;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.AvcAnnexB;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.Mp4Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * H.264 の AVCC → Annex B の書き直し（{@link AvcAnnexB}）が、ffmpeg の {@code h264_mp4toannexb} と同じバイト列を出すこと（計画書 §3.8 BX-216 ②）。
 * 参照は {@code ffmpeg -i h264_aac.mp4 -map 0:v -c copy -bsf:v h264_mp4toannexb -f framemd5}。
 */
class AvcAnnexBTest {

    @Test
    void sameBytesAsFfmpegBitstreamFilter() throws IOException {
        List<FrameMd5.Packet> want = FrameMd5.load("h264_aac.annexb.framemd5").packets().get(0);
        Demuxer d = Mp4Demuxer.open(MediaReader.of(FrameMd5.bytes("h264_aac.mp4")));
        AvcAnnexB annexB = new AvcAnnexB(d.tracks().get(0).config());
        MediaPacket p = new MediaPacket(), out = new MediaPacket();
        int i = 0;
        while (d.next(p)) {
            if (p.track != 0) continue;
            annexB.convert(p.data, p.size, out);
            FrameMd5.Packet w = want.get(i);
            assertEquals(w.size(), out.size, i + " の大きさ");
            assertEquals(w.md5(), FrameMd5.md5(out.data, 0, out.size), i + " の中身");
            i++;
        }
        assertEquals(want.size(), i, "包みの数");
    }

    @Test
    void brokenLengthsAreFormatErrors() throws IOException {
        Demuxer d = Mp4Demuxer.open(MediaReader.of(FrameMd5.bytes("h264_aac.mp4")));
        AvcAnnexB annexB = new AvcAnnexB(d.tracks().get(0).config());
        MediaPacket out = new MediaPacket();
        assertThrows(MediaFormatException.class, () -> annexB.convert(new byte[]{0, 0, 0, 9, 0x65, 1}, 6, out), "NAL が包みを越える");
        assertThrows(MediaFormatException.class, () -> annexB.convert(new byte[]{0, 0}, 2, out), "長さが切れている");
        assertThrows(MediaFormatException.class, () -> new AvcAnnexB(new byte[]{1, 0x64, 0, 0x1F, (byte) 0xFF, (byte) 0xE1, 0, 9}), "avcC が切れている");
    }
}
