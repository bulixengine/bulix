package io.github.bulixengine.core.l1_base.media.container_demux.mp4;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.DemuxLimits;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;
import java.util.List;

/**
 * 断片の MP4（fMP4）の moof を読み、トラックの表を今の断片の標本で置き換える（計画書 §3.8 BX-216 ②）。
 * traf の tfhd（既定値・基準の位置）・tfdt（断片の先頭の復号の時刻）・trun（標本ごとの長さ・大きさ・印・表示の時刻との差）を読む。
 * 基準の位置を書かない traf は moof の始まりを基準にする（default-base-is-moof。ffmpeg・ブラウザの MSE が書く形）。
 */
final class Mp4Fragment {
    private Mp4Fragment() {}

    static void load(MediaReader r, Mp4Box moof, List<Mp4Track> tracks) throws IOException {
        if (moof.bodySize() > DemuxLimits.MAX_HEADER_BYTES) throw new MediaFormatException("moof が大きすぎる: " + moof.bodySize());
        for (Mp4Track t : tracks) t.reset(0);
        Mp4Box traf = new Mp4Box();
        long pos = moof.body;
        int total = 0;
        for (int n = 0; traf.read(r, pos, moof.end, false); n++) {
            if (n >= DemuxLimits.MAX_CHILDREN) throw new MediaFormatException("moof の子が多すぎる");
            if (traf.type == Mp4Box.TRAF) total = traf(r, moof, traf, tracks, total);
            pos = traf.end;
        }
    }

    private static int traf(MediaReader r, Mp4Box moof, Mp4Box traf, List<Mp4Track> tracks, int total) throws IOException {
        Mp4Box b = new Mp4Box();
        // tfhd は最初の子（ISO/IEC 14496-12）。順に読む
        if (!b.read(r, traf.body, traf.end, false) || b.type != Mp4Box.TFHD || b.bodySize() < 8) {
            throw new MediaFormatException("traf が tfhd で始まらない");
        }
        int flags = r.u24(b.body + 1);
        int trackId = (int) r.u32(b.body + 4);
        Mp4Track t = null;
        for (Mp4Track x : tracks) if (x.trackId == trackId) t = x;
        if (t == null) return total;
        long p = b.body + 8;
        long base = moof.start;
        if ((flags & 0x1) != 0) {
            base = r.u64(p);
            p += 8;
        }
        if ((flags & 0x2) != 0) p += 4;
        long dur = t.defaultDuration, flagsDefault = t.defaultFlags;
        long size = t.defaultSize;
        if ((flags & 0x8) != 0) {
            dur = r.u32(p);
            p += 4;
        }
        if ((flags & 0x10) != 0) {
            size = r.u32(p);
            p += 4;
        }
        if ((flags & 0x20) != 0) flagsDefault = r.u32(p);
        long cursor = base;
        long pos = b.end;
        for (int n = 0; b.read(r, pos, traf.end, false); n++) {
            if (n >= DemuxLimits.MAX_CHILDREN) throw new MediaFormatException("traf の子が多すぎる");
            if (b.type == Mp4Box.TFDT) {
                t.fragmentDts = r.u8(b.body) == 1 ? r.u64(b.body + 4) : r.u32(b.body + 4);
            } else if (b.type == Mp4Box.TRUN) {
                int[] totals = {total};
                cursor = trun(r, b, t, base, cursor, dur, size, flagsDefault, totals);
                total = totals[0];
            }
            pos = b.end;
        }
        return total;
    }

    /** trun を 1 つ読んで表に足す。次の trun が位置を書かないときに続く位置を返す。 */
    private static long trun(MediaReader r, Mp4Box b, Mp4Track t, long base, long cursor, long dur, long size, long sampleFlags,
                             int[] total) throws IOException {
        int flags = r.u24(b.body + 1);
        long n = r.u32(b.body + 4);
        long p = b.body + 8;
        if ((flags & 0x1) != 0) {
            cursor = base + (int) r.u32(p);
            p += 4;
        }
        long firstFlags = -1;
        if ((flags & 0x4) != 0) {
            firstFlags = r.u32(p);
            p += 4;
        }
        boolean hasDur = (flags & 0x100) != 0, hasSize = (flags & 0x200) != 0, hasFlags = (flags & 0x400) != 0, hasCts = (flags & 0x800) != 0;
        int entry = (hasDur ? 4 : 0) + (hasSize ? 4 : 0) + (hasFlags ? 4 : 0) + (hasCts ? 4 : 0);
        if (n * entry > b.end - p) throw new MediaFormatException("trun の数が中身より多い");
        if (n + total[0] > DemuxLimits.MAX_FRAGMENT_SAMPLES) throw new MediaFormatException("断片の標本が多すぎる");
        int start = t.count;
        t.ensureCapacity(start + (int) n);
        for (int i = 0; i < n; i++) {
            long d = dur, s = size, f = i == 0 && firstFlags >= 0 ? firstFlags : sampleFlags;
            int c = 0;
            if (hasDur) {
                d = r.u32(p);
                p += 4;
            }
            if (hasSize) {
                s = r.u32(p);
                p += 4;
            }
            if (hasFlags) {
                long own = r.u32(p);
                p += 4;
                if (!(i == 0 && firstFlags >= 0)) f = own;
            }
            if (hasCts) {
                // 版 0 は符号なしと定めるが、負の値を書く符号器があるので ffmpeg と同じく符号つきで読む
                c = (int) r.u32(p);
                p += 4;
            }
            if (s > DemuxLimits.MAX_PACKET_BYTES) throw new MediaFormatException("標本が大きすぎる: " + s);
            int k = start + i;
            t.offset[k] = cursor;
            t.size[k] = (int) s;
            t.dts[k] = t.fragmentDts;
            t.cts[k] = c;
            // sample_is_non_sync_sample（印の 0x10000）。音声は全てキーフレーム
            t.sync[k] = !t.info.video() || (f & 0x10000) == 0;
            cursor += s;
            t.fragmentDts += d;
        }
        t.count = start + (int) n;
        total[0] += (int) n;
        return cursor;
    }
}
