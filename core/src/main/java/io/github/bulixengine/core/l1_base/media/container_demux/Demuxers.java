package io.github.bulixengine.core.l1_base.media.container_demux;

import io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg.Mp3Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg.OggDemuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.Mp4Box;
import io.github.bulixengine.core.l1_base.media.container_demux.mp4.Mp4Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import io.github.bulixengine.core.l1_base.media.container_demux.webm.Ebml;
import io.github.bulixengine.core.l1_base.media.container_demux.webm.WebmDemuxer;
import java.io.IOException;

/**
 * 中身の先頭で入れ物の形式（MP4・WebM・Ogg・MP3）を見分けて分離器を開く入口（計画書 §3.8 BX-216 ②）。拡張子と Content-Type は信じない。
 */
public final class Demuxers {
    private Demuxers() {}

    private static final int[] MP4_TOP = {Mp4Box.FTYP, Mp4Box.MOOV, Mp4Box.MDAT, Mp4Box.MOOF, Mp4Box.fourcc("free"), Mp4Box.fourcc("skip"),
            Mp4Box.fourcc("wide"), Mp4Box.fourcc("styp"), Mp4Box.fourcc("sidx"), Mp4Box.fourcc("pdin")};

    /** 形式を見分けて開く。どれでもなければ {@link MediaFormatException}。 */
    public static Demuxer open(MediaReader r) throws IOException {
        if (r.has(7)) {
            int type = (int) r.u32(4);
            for (int t : MP4_TOP) if (t == type) return Mp4Demuxer.open(r);
        }
        if (r.has(3) && r.u32(0) == (Ebml.EBML & 0xFFFFFFFFL)) return WebmDemuxer.open(r);
        if (r.has(3) && r.u32(0) == 0x4F676753L) return OggDemuxer.open(r); // OggS
        if (r.has(3) && (r.u8(0) == 'I' && r.u8(1) == 'D' && r.u8(2) == '3' || Mp3Demuxer.header(r.u8(0), r.u8(1), r.u8(2), r.u8(3)) != null)) {
            return Mp3Demuxer.open(r);
        }
        throw new MediaFormatException("入れ物の形式が分からない（MP4・WebM・Ogg・MP3 でない）");
    }
}
