package io.github.bulixengine.core.l1_base.media.container_demux.mp4;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.DemuxLimits;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * MP4 の moov を読み、トラックごとの {@link MediaTrack} と標本の表（{@link Mp4Track}）を作る（計画書 §3.8 BX-216 ②）。
 * 箱の大きさ・数は {@link DemuxLimits} で切り、表は申告の数でなく箱の中身の大きさで確かめてから確保する。
 */
final class Mp4Header {
    final List<Mp4Track> tracks = new ArrayList<>();
    long movieTimescale = 1000, movieDuration = -1;
    /** mvex がある（断片の MP4）。 */
    boolean fragmented;

    @FunctionalInterface
    private interface Visitor {
        void box(Mp4Box b) throws IOException;
    }

    /** 親の箱の子を順に訪ねる（{@code b} は使い回すので、訪ねた先で持ち続けない）。 */
    private static void children(MediaReader r, long from, long end, Visitor v) throws IOException {
        Mp4Box b = new Mp4Box();
        long pos = from;
        for (int n = 0; b.read(r, pos, end, false); n++) {
            if (n >= DemuxLimits.MAX_CHILDREN) throw new MediaFormatException("子の箱が多すぎる");
            v.box(b);
            pos = b.end;
        }
    }

    static Mp4Header parse(MediaReader r, Mp4Box moov) throws IOException {
        if (moov.bodySize() > DemuxLimits.MAX_HEADER_BYTES) throw new MediaFormatException("moov が大きすぎる: " + moov.bodySize());
        Mp4Header h = new Mp4Header();
        List<long[]> traks = new ArrayList<>();
        List<long[]> trex = new ArrayList<>();
        long end = moov.end;
        children(r, moov.body, end, b -> {
            if (b.type == Mp4Box.MVHD) {
                int v = r.u8(b.body);
                h.movieTimescale = r.u32(b.body + (v == 1 ? 20 : 12));
                h.movieDuration = v == 1 ? r.u64(b.body + 24) : r.u32(b.body + 16);
            } else if (b.type == Mp4Box.TRAK) {
                traks.add(new long[]{b.body, b.end});
            } else if (b.type == Mp4Box.MVEX) {
                h.fragmented = true;
                children(r, b.body, b.end, x -> {
                    // trex: version/flags・track_ID・既定の記述の番号・長さ・大きさ・印
                    if (x.type == Mp4Box.TREX && x.bodySize() >= 24) {
                        trex.add(new long[]{r.u32(x.body + 4), r.u32(x.body + 12), r.u32(x.body + 16), r.u32(x.body + 20)});
                    }
                });
            }
        });
        if (h.movieTimescale <= 0) throw new MediaFormatException("mvhd の時刻の単位が 0");
        int[] budget = {DemuxLimits.MAX_SAMPLES};
        for (long[] t : traks) {
            if (h.tracks.size() >= DemuxLimits.MAX_TRACKS) throw new MediaFormatException("トラックが多すぎる");
            Mp4Track track = track(r, t[0], t[1], h, budget);
            if (track == null) continue;
            for (long[] x : trex) {
                if (x[0] == track.trackId) {
                    track.defaultDuration = x[1];
                    track.defaultSize = (int) Math.min(Integer.MAX_VALUE, x[2]);
                    track.defaultFlags = x[3];
                }
            }
            h.tracks.add(track);
        }
        return h;
    }

    /** trak の中で使う箱の位置（{start, body, end}。無ければ null）。 */
    private static final class TrakBoxes {
        int trackId, handler;
        long timescale, duration = -1, emptyEdit, mediaTime;
        long[] stsd, stts, ctts, stss, stsc, stsz, stco;
        boolean stz2, co64;
    }

    private static long[] at(Mp4Box b) {
        return new long[]{b.start, b.body, b.end};
    }

    private static Mp4Track track(MediaReader r, long from, long end, Mp4Header h, int[] budget) throws IOException {
        TrakBoxes t = new TrakBoxes();
        children(r, from, end, b -> {
            if (b.type == Mp4Box.TKHD) {
                t.trackId = (int) r.u32(b.body + (r.u8(b.body) == 1 ? 20 : 12));
            } else if (b.type == Mp4Box.EDTS) {
                children(r, b.body, b.end, e -> {
                    if (e.type == Mp4Box.ELST) edits(r, e, t);
                });
            } else if (b.type == Mp4Box.MDIA) {
                children(r, b.body, b.end, m -> {
                    if (m.type == Mp4Box.MDHD) {
                        int v = r.u8(m.body);
                        t.timescale = r.u32(m.body + (v == 1 ? 20 : 12));
                        t.duration = v == 1 ? r.u64(m.body + 24) : r.u32(m.body + 16);
                    } else if (m.type == Mp4Box.HDLR) {
                        t.handler = (int) r.u32(m.body + 8);
                    } else if (m.type == Mp4Box.MINF) {
                        children(r, m.body, m.end, n -> {
                            if (n.type == Mp4Box.STBL) children(r, n.body, n.end, s -> stbl(s, t));
                        });
                    }
                });
            }
        });
        if (t.handler != Mp4Box.VIDE && t.handler != Mp4Box.SOUN) return null;
        if (t.timescale <= 0) throw new MediaFormatException("mdhd の時刻の単位が 0（track " + t.trackId + "）");
        if (t.stsd == null) throw new MediaFormatException("stsd が無い（track " + t.trackId + "）");
        boolean video = t.handler == Mp4Box.VIDE;
        MediaTrack info = Mp4SampleEntry.read(r, t.stsd, h.tracks.size(), video, t.timescale, t.duration);
        long shift = t.mediaTime >= 0 ? t.mediaTime - t.emptyEdit * t.timescale / h.movieTimescale : 0;
        Mp4Track track = new Mp4Track(t.trackId, info, shift);
        table(r, t, track, budget);
        return track;
    }

    private static void stbl(Mp4Box s, TrakBoxes t) {
        int ty = s.type;
        if (ty == Mp4Box.STSD) t.stsd = at(s);
        else if (ty == Mp4Box.STTS) t.stts = at(s);
        else if (ty == Mp4Box.CTTS) t.ctts = at(s);
        else if (ty == Mp4Box.STSS) t.stss = at(s);
        else if (ty == Mp4Box.STSC) t.stsc = at(s);
        else if (ty == Mp4Box.STSZ || ty == Mp4Box.STZ2) {
            t.stsz = at(s);
            t.stz2 = ty == Mp4Box.STZ2;
        } else if (ty == Mp4Box.STCO || ty == Mp4Box.CO64) {
            t.stco = at(s);
            t.co64 = ty == Mp4Box.CO64;
        }
    }

    /** elst: 先頭の空の編集（media_time = -1）の長さと、最初に使う media_time。 */
    private static void edits(MediaReader r, Mp4Box e, TrakBoxes t) throws IOException {
        int v = r.u8(e.body);
        long n = r.u32(e.body + 4);
        int entry = v == 1 ? 20 : 12;
        if (n * entry > e.end - e.body - 8) throw new MediaFormatException("elst の数が中身より多い");
        long p = e.body + 8;
        t.mediaTime = -1;
        for (long i = 0; i < n; i++, p += entry) {
            long dur = v == 1 ? r.u64(p) : r.u32(p);
            long mt = v == 1 ? r.u64(p + 8) : (int) r.u32(p + 4);
            if (mt == -1) {
                t.emptyEdit += dur;
            } else {
                t.mediaTime = mt;
                return;
            }
        }
    }

    /** 数を読み、{@code entryBytes × 数} が中身に収まることを確かめる。 */
    private static long count(MediaReader r, long[] box, int countAt, int entryBytes, String what) throws IOException {
        long n = r.u32(box[1] + countAt);
        long room = box[2] - box[1] - countAt - 4;
        if (n < 0 || n * entryBytes > room) throw new MediaFormatException(what + " の数 " + n + " が中身より多い");
        return n;
    }

    /** stbl の表を標本ごとの配列に広げる（普通の MP4。断片の MP4 は {@link Mp4Fragment}）。 */
    private static void table(MediaReader r, TrakBoxes t, Mp4Track track, int[] budget) throws IOException {
        if (t.stsz == null || t.stco == null || t.stsc == null) {
            track.reset(0);
            return;
        }
        // 大きさ
        long n;
        int fixed = 0, field = 32;
        if (t.stz2) {
            field = r.u8(t.stsz[1] + 7);
            if (field != 4 && field != 8 && field != 16) throw new MediaFormatException("stz2 の欄の幅 " + field);
            n = r.u32(t.stsz[1] + 8);
            if ((n * field + 7) / 8 > t.stsz[2] - t.stsz[1] - 12) throw new MediaFormatException("stz2 の数が中身より多い");
        } else {
            fixed = (int) Math.min(Integer.MAX_VALUE, r.u32(t.stsz[1] + 4));
            n = fixed != 0 ? r.u32(t.stsz[1] + 8) : count(r, t.stsz, 8, 4, "stsz");
        }
        if (n > budget[0]) throw new MediaFormatException("標本が多すぎる: " + n);
        budget[0] -= (int) n;
        int count = (int) n;
        track.reset(count);
        long base = t.stsz[1] + 12;
        for (int i = 0; i < count; i++) {
            long s;
            if (fixed != 0) s = fixed;
            else if (field == 32) s = r.u32(base + 4L * i);
            else if (field == 16) s = r.u16(base + 2L * i);
            else if (field == 8) s = r.u8(base + i);
            else s = (r.u8(base + i / 2) >> ((i & 1) == 0 ? 4 : 0)) & 0xF;
            if (s > DemuxLimits.MAX_PACKET_BYTES) throw new MediaFormatException("標本が大きすぎる: " + s);
            track.size[i] = (int) s;
        }
        // 位置（stsc と stco）
        long chunks = count(r, t.stco, 4, t.co64 ? 8 : 4, t.co64 ? "co64" : "stco");
        long entries = count(r, t.stsc, 4, 12, "stsc");
        int s = 0;
        long p = t.stsc[1] + 8;
        for (long e = 0; e < entries && s < count; e++, p += 12) {
            long first = r.u32(p), perChunk = r.u32(p + 4);
            long nextFirst = e + 1 < entries ? r.u32(p + 12) : chunks + 1;
            if (first < 1 || nextFirst < first) throw new MediaFormatException("stsc の塊の番号が戻る");
            for (long c = first; c < nextFirst && c <= chunks && s < count; c++) {
                long off = t.co64 ? r.u64(t.stco[1] + 8 + 8 * (c - 1)) : r.u32(t.stco[1] + 8 + 4 * (c - 1));
                for (long k = 0; k < perChunk && s < count; k++) {
                    track.offset[s] = off;
                    off += track.size[s];
                    s++;
                }
            }
        }
        if (s < count) track.count = count = s; // stsc が足りない分の標本は位置が無いので読まない
        // 復号の時刻（stts）
        long dts = 0, delta = 0;
        int i = 0;
        if (t.stts != null) {
            long m = count(r, t.stts, 4, 8, "stts");
            p = t.stts[1] + 8;
            for (long e = 0; e < m && i < count; e++, p += 8) {
                long k = r.u32(p);
                delta = r.u32(p + 4);
                for (long j = 0; j < k && i < count; j++, i++) {
                    track.dts[i] = dts;
                    dts += delta;
                }
            }
        }
        for (; i < count; i++) {
            track.dts[i] = dts;
            dts += delta;
        }
        // 表示の時刻との差（ctts）
        java.util.Arrays.fill(track.cts, 0, count, 0);
        if (t.ctts != null) {
            long m = count(r, t.ctts, 4, 8, "ctts");
            p = t.ctts[1] + 8;
            i = 0;
            for (long e = 0; e < m && i < count; e++, p += 8) {
                long k = r.u32(p);
                int off = (int) r.u32(p + 4);
                for (long j = 0; j < k && i < count; j++) track.cts[i++] = off;
            }
        }
        // キーフレーム（stss が無ければ全て）
        boolean all = t.stss == null || !track.info.video();
        java.util.Arrays.fill(track.sync, 0, count, all);
        if (!all) {
            long m = count(r, t.stss, 4, 4, "stss");
            p = t.stss[1] + 8;
            for (long e = 0; e < m; e++, p += 4) {
                long k = r.u32(p);
                if (k >= 1 && k <= count) track.sync[(int) k - 1] = true;
            }
        }
    }
}
