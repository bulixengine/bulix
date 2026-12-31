package io.github.bulixengine.core.l1_base.media.container_demux.mp4;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.DemuxLimits;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack.Codec;

import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;

/**
 * MP4 の stsd の最初の記述（sample entry）から、圧縮の形式・寸法・復号の設定を読む（計画書 §3.8 BX-216 ②）。
 * 映像は avc1/avc3（avcC）・vp08・vp09（vpcC）・av01（av1C）、音声は mp4a（esds の AAC・MP3）・{@code .mp3}・Opus（dOps を OpusHead に直す）。
 * ほかは {@link Codec#UNSUPPORTED}（分けて読むが復号しない）。
 */
final class Mp4SampleEntry {
    private Mp4SampleEntry() {}

    private static final int AVC1 = Mp4Box.fourcc("avc1"), AVC3 = Mp4Box.fourcc("avc3"), AVCC = Mp4Box.fourcc("avcC"),
            VP08 = Mp4Box.fourcc("vp08"), VP09 = Mp4Box.fourcc("vp09"), VPCC = Mp4Box.fourcc("vpcC"), AV01 = Mp4Box.fourcc("av01"),
            AV1C = Mp4Box.fourcc("av1C"), MP4A = Mp4Box.fourcc("mp4a"), ESDS = Mp4Box.fourcc("esds"), DOT_MP3 = Mp4Box.fourcc(".mp3"),
            OPUS = Mp4Box.fourcc("Opus"), DOPS = Mp4Box.fourcc("dOps");

    /** {@code stsd} は {start, body, end}。 */
    static MediaTrack read(MediaReader r, long[] stsd, int id, boolean video, long timescale, long duration) throws IOException {
        if (r.u32(stsd[1] + 4) < 1) throw new MediaFormatException("stsd に記述が無い");
        Mp4Box e = new Mp4Box();
        if (!e.read(r, stsd[1] + 8, stsd[2], false)) throw new MediaFormatException("stsd の記述が切れている");
        String tag = Mp4Box.name(e.type);
        if (video) {
            if (e.bodySize() < 78) throw new MediaFormatException("映像の記述が短い");
            int w = r.u16(e.start + 32), h = r.u16(e.start + 34);
            long kids = e.start + 86;
            Codec codec = Codec.UNSUPPORTED;
            byte[] config = new byte[0];
            if (e.type == AVC1 || e.type == AVC3) {
                codec = Codec.H264;
                config = child(r, kids, e.end, AVCC);
                if (config == null) throw new MediaFormatException("avc1 に avcC が無い");
            } else if (e.type == VP08) {
                codec = Codec.VP8;
            } else if (e.type == VP09) {
                codec = Codec.VP9;
                config = orEmpty(child(r, kids, e.end, VPCC));
            } else if (e.type == AV01) {
                codec = Codec.AV1;
                config = orEmpty(child(r, kids, e.end, AV1C));
            }
            return new MediaTrack(id, true, codec, tag, config, timescale, duration, w, h, 0, 0, 0);
        }
        if (e.bodySize() < 28) throw new MediaFormatException("音声の記述が短い");
        int version = r.u16(e.start + 16);
        int channels = r.u16(e.start + 24);
        int rate = (int) (r.u32(e.start + 32) >>> 16);
        long kids = e.start + 36;
        if (version == 1) {
            kids += 16;
        } else if (version == 2) {
            if (e.bodySize() < 64) throw new MediaFormatException("音声の記述（版 2）が短い");
            rate = (int) Double.longBitsToDouble(r.u64(e.start + 40));
            channels = (int) Math.min(255, r.u32(e.start + 48));
            kids = e.start + 72;
        }
        Codec codec = Codec.UNSUPPORTED;
        byte[] config = new byte[0];
        int delay = 0;
        if (e.type == MP4A) {
            byte[] esds = child(r, kids, e.end, ESDS);
            if (esds != null) {
                int[] oti = {0};
                config = decoderSpecificInfo(esds, oti);
                if (oti[0] == 0x40 || oti[0] == 0x66 || oti[0] == 0x67 || oti[0] == 0x68) codec = Codec.AAC;
                else if (oti[0] == 0x69 || oti[0] == 0x6B) codec = Codec.MP3;
            }
        } else if (e.type == DOT_MP3) {
            codec = Codec.MP3;
        } else if (e.type == OPUS) {
            byte[] dops = child(r, kids, e.end, DOPS);
            if (dops != null && dops.length >= 11) {
                codec = Codec.OPUS;
                config = opusHead(dops);
                delay = (dops[2] & 0xFF) << 8 | dops[3] & 0xFF;
            }
        }
        return new MediaTrack(id, false, codec, tag, config, timescale, duration, 0, 0, rate, channels, delay);
    }

    private static byte[] orEmpty(byte[] b) {
        return b == null ? new byte[0] : b;
    }

    /** {@code from} から {@code end} の中で型が {@code type} の最初の箱の中身（無ければ null）。 */
    private static byte[] child(MediaReader r, long from, long end, int type) throws IOException {
        Mp4Box b = new Mp4Box();
        long pos = from;
        for (int n = 0; n < DemuxLimits.MAX_CHILDREN && b.read(r, pos, end, false); n++) {
            if (b.type == type) return r.bytes(b.body, b.bodySize(), DemuxLimits.MAX_CONFIG_BYTES, Mp4Box.name(type));
            pos = b.end;
        }
        return null;
    }

    /** esds（version/flags の後に記述子）から DecoderConfigDescriptor の形式（{@code oti[0]}）と DecoderSpecificInfo を読む。 */
    static byte[] decoderSpecificInfo(byte[] esds, int[] oti) throws MediaFormatException {
        int[] p = {4};
        while (p[0] < esds.length) {
            int tag = esds[p[0]++] & 0xFF;
            int len = descriptorLength(esds, p);
            int start = p[0];
            if (len > esds.length - start) throw new MediaFormatException("esds の記述子が切れている");
            if (tag == 3) { // ES_Descriptor: ES_ID・印・（依存・URL・OCR）の後に子
                if (len < 3) throw new MediaFormatException("ES_Descriptor が短い");
                int flags = esds[start + 2] & 0xFF;
                int q = start + 3;
                if ((flags & 0x80) != 0) q += 2;
                if ((flags & 0x40) != 0) q += 1 + (q < esds.length ? esds[q] & 0xFF : 0);
                if ((flags & 0x20) != 0) q += 2;
                if (q > start + len) throw new MediaFormatException("ES_Descriptor が切れている");
                p[0] = q;
                continue;
            }
            if (tag == 4) { // DecoderConfigDescriptor: 形式・流れの型・バッファ・速さ（13 バイト）の後に子
                if (len < 13) throw new MediaFormatException("DecoderConfigDescriptor が短い");
                oti[0] = esds[start] & 0xFF;
                p[0] = start + 13;
                continue;
            }
            if (tag == 5) {
                byte[] out = new byte[len];
                System.arraycopy(esds, start, out, 0, len);
                return out;
            }
            p[0] = start + len;
        }
        return new byte[0];
    }

    /** 記述子の長さ（7 ビットずつ・最大 4 バイト）。 */
    private static int descriptorLength(byte[] b, int[] p) throws MediaFormatException {
        int len = 0;
        for (int i = 0; i < 4; i++) {
            if (p[0] >= b.length) throw new MediaFormatException("記述子の長さが切れている");
            int c = b[p[0]++] & 0xFF;
            len = len << 7 | c & 0x7F;
            if ((c & 0x80) == 0) return len;
        }
        return len;
    }

    /** dOps（MP4 の Opus の設定。ビッグエンディアン・版 0）を OpusHead（Ogg・WebM と同じ形。リトルエンディアン）に直す。 */
    static byte[] opusHead(byte[] d) {
        int channels = d[1] & 0xFF, family = d[10] & 0xFF;
        int table = family != 0 ? Math.min(d.length - 11, 2 + channels) : 0;
        byte[] h = new byte[19 + table];
        System.arraycopy("OpusHead".getBytes(java.nio.charset.StandardCharsets.US_ASCII), 0, h, 0, 8);
        h[8] = 1;
        h[9] = (byte) channels;
        h[10] = d[3]; // pre-skip（BE → LE）
        h[11] = d[2];
        h[12] = d[7]; // 元の標本化の周波数
        h[13] = d[6];
        h[14] = d[5];
        h[15] = d[4];
        h[16] = d[9]; // 出力の利得
        h[17] = d[8];
        h[18] = (byte) family;
        System.arraycopy(d, 11, h, 19, table);
        return h;
    }
}
