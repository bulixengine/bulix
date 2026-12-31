package io.github.bulixengine.core.l1_base.media.container_demux.mp4;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;

/**
 * MP4（と WebM の V_MPEG4/ISO/AVC）の H.264 の包み（NAL の前に長さを置く AVCC の形）を、OS のデコーダが読む Annex B の形
 * （NAL の前に開始符号）へ直す（計画書 §3.8 BX-216 ②）。SPS・PPS は avcC にあるので、新しい IDR の前に入れる。
 * 開始符号の長さと SPS・PPS を入れる場所は ffmpeg の {@code h264_mp4toannexb} と同じ（包みの最初の NAL と SPS・PPS は 4 バイト、
 * ほかは 3 バイト。新しい IDR の絵の最初の slice の前に、包みの中に SPS・PPS が無ければ入れる）。1 本の流れに 1 つ作り、順に使う
 * （シークの後は作り直す）。
 */
public final class AvcAnnexB {
    private static final int SLICE = 1, IDR = 5, SPS = 7, PPS = 8;

    private final int lengthSize;
    /** avcC の SPS と PPS（それぞれ 4 バイトの開始符号つきで並べた）。 */
    private final byte[] sps, pps;
    private boolean newIdr = true;

    public AvcAnnexB(byte[] avcC) throws MediaFormatException {
        if (avcC.length < 7 || avcC[0] != 1) throw new MediaFormatException("avcC が壊れている");
        lengthSize = (avcC[4] & 3) + 1;
        if (lengthSize == 3) throw new MediaFormatException("avcC の長さの幅 3 は使えない");
        int[] p = {5};
        sps = sets(avcC, p, avcC[p[0]++] & 0x1F);
        if (p[0] >= avcC.length) throw new MediaFormatException("avcC に PPS の数が無い");
        pps = sets(avcC, p, avcC[p[0]++] & 0xFF);
    }

    private static byte[] sets(byte[] c, int[] p, int count) throws MediaFormatException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        for (int i = 0; i < count; i++) {
            if (p[0] + 2 > c.length) throw new MediaFormatException("avcC が切れている");
            int len = (c[p[0]] & 0xFF) << 8 | c[p[0] + 1] & 0xFF;
            p[0] += 2;
            if (p[0] + len > c.length) throw new MediaFormatException("avcC が切れている");
            out.write(0);
            out.write(0);
            out.write(0);
            out.write(1);
            out.write(c, p[0], len);
            p[0] += len;
        }
        return out.toByteArray();
    }

    /** {@code src[0, size)} を Annex B にして {@code out} へ書く（{@code out} の中身を置き換える）。壊れた長さは {@link MediaFormatException}。 */
    public void convert(byte[] src, int size, MediaPacket out) throws MediaFormatException {
        // 1 回目で大きさを数え、2 回目で書く（開始符号は長さの欄より長くなることがある）
        int n = pass(src, size, null);
        byte[] dst = out.reserve(n);
        pass(src, size, dst);
    }

    private int pass(byte[] src, int size, byte[] dst) throws MediaFormatException {
        boolean spsSeen = false, ppsSeen = false, idr = newIdr;
        int o = 0;
        for (int p = 0; p < size; ) {
            if (p + lengthSize > size) throw new MediaFormatException("NAL の長さが切れている");
            long len = 0;
            for (int i = 0; i < lengthSize; i++) len = len << 8 | src[p + i] & 0xFF;
            p += lengthSize;
            if (len > size - p) throw new MediaFormatException("NAL が包みを越える");
            if (len == 0) continue;
            int type = src[p] & 0x1F;
            if (type == SPS) {
                spsSeen = true;
                idr = true;
            } else if (type == PPS) {
                ppsSeen = true;
                idr = true;
                if (!spsSeen) o = put(dst, o, sps, 0, sps.length);
            }
            // IDR の後に続く IDR の絵（最初の slice は first_mb_in_slice = 0 で、ue(v) の最初のビットが 1）も新しい IDR
            if (!idr && type == IDR && len > 1 && (src[p + 1] & 0x80) != 0) idr = true;
            if (idr && type == IDR && !spsSeen && !ppsSeen) {
                o = put(dst, o, sps, 0, sps.length);
                o = put(dst, o, pps, 0, pps.length);
                idr = false;
            } else if (idr && type == IDR && spsSeen && !ppsSeen) {
                o = put(dst, o, pps, 0, pps.length);
            }
            int code = o == 0 || type == SPS || type == PPS ? 4 : 3;
            if (dst != null) {
                for (int i = 0; i < code - 1; i++) dst[o + i] = 0;
                dst[o + code - 1] = 1;
            }
            o = put(dst, o + code, src, p, (int) len);
            if (type == SLICE) {
                idr = true;
                spsSeen = ppsSeen = false;
            }
            p += (int) len;
        }
        if (dst != null) newIdr = idr;
        return o;
    }

    private static int put(byte[] dst, int o, byte[] src, int off, int len) {
        if (dst != null) System.arraycopy(src, off, dst, o, len);
        return o + len;
    }
}
