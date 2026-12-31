package io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.DemuxLimits;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack.Codec;

import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.EOFException;
import java.io.IOException;
import java.util.List;

/**
 * MP3（MPEG-1・2・2.5 の Layer III）の分離器（計画書 §3.8 BX-216 ②）。ID3v2 を飛ばし、フレームの見出しで区切って 1 フレームを 1 つの包みにする。
 * 先頭の Xing・Info・VBRI のフレームは包みにせず、長さ・目次（TOC）・LAME の符号器の遅れを読む。時刻は ffmpeg と同じく、
 * LAME の遅れがあれば先頭を {@code 遅れ＋529}（復号器の遅れ）標本だけ負にずらす。時刻の単位は標本化の周波数。
 */
public final class Mp3Demuxer implements Demuxer {
    private static final int[] KBPS_V1 = {0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320};
    private static final int[] KBPS_V2 = {0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160};
    private static final int DECODER_DELAY = 529;

    private final MediaReader r;
    private final MediaTrack track;
    private final List<MediaTrack> tracks;
    private final long first;
    private final int samplesPerFrame;
    /** Xing の目次（0〜255 の 100 個。無ければ null）と、全体のフレームの数・バイトの数（分からなければ -1）。 */
    private final int[] toc;
    private final long frames, bytes;
    private long pos;
    private long index;

    private Mp3Demuxer(MediaReader r, MediaTrack track, long first, int samplesPerFrame, int[] toc, long frames, long bytes) {
        this.r = r;
        this.track = track;
        this.tracks = List.of(track);
        this.first = first;
        this.samplesPerFrame = samplesPerFrame;
        this.toc = toc;
        this.frames = frames;
        this.bytes = bytes;
        this.pos = first;
    }

    /** 見出しを解く: {長さ, 標本の数, 周波数, チャンネル, 版（1・2・25）}。Layer III でなければ null。 */
    public static int[] header(int b0, int b1, int b2, int b3) {
        if (b0 != 0xFF || (b1 & 0xE0) != 0xE0) return null;
        int version = b1 >> 3 & 3, layer = b1 >> 1 & 3, bi = b2 >> 4, si = b2 >> 2 & 3, pad = b2 >> 1 & 1;
        if (version == 1 || layer != 1 || bi == 0 || bi == 15 || si == 3) return null;
        boolean v1 = version == 3;
        int rate = new int[]{44100, 48000, 32000}[si] >> (v1 ? 0 : version == 2 ? 1 : 2);
        int kbps = (v1 ? KBPS_V1 : KBPS_V2)[bi];
        int len = (v1 ? 144 : 72) * kbps * 1000 / rate + pad;
        int channels = (b3 >> 6) == 3 ? 1 : 2;
        return new int[]{len, v1 ? 1152 : 576, rate, channels, v1 ? 1 : version == 2 ? 2 : 25};
    }

    private int[] headerAt(long p) throws IOException {
        if (!r.has(p + 3)) return null;
        return header(r.u8(p), r.u8(p + 1), r.u8(p + 2), r.u8(p + 3));
    }

    /** {@code p} から、見出しが正しく次のフレームの見出しも正しい（か終わり）位置を探す。無ければ -1。 */
    private static long sync(MediaReader r, long p, long limit) throws IOException {
        for (long end = p + limit; p < end && r.has(p + 3); p++) {
            if (r.u8(p) != 0xFF) continue;
            int[] h = header(r.u8(p), r.u8(p + 1), r.u8(p + 2), r.u8(p + 3));
            if (h == null) continue;
            long next = p + h[0];
            if (!r.has(next + 3)) return p;
            int[] h2 = header(r.u8(next), r.u8(next + 1), r.u8(next + 2), r.u8(next + 3));
            if (h2 != null && h2[2] == h[2]) return p;
        }
        return -1;
    }

    public static Mp3Demuxer open(MediaReader r) throws IOException {
        long p = 0;
        if (r.has(9) && r.u8(0) == 'I' && r.u8(1) == 'D' && r.u8(2) == '3') {
            p = 10 + ((r.u8(6) & 0x7F) << 21 | (r.u8(7) & 0x7F) << 14 | (r.u8(8) & 0x7F) << 7 | (r.u8(9) & 0x7F));
            if ((r.u8(5) & 0x10) != 0) p += 10; // フッターあり
        }
        long start = sync(r, p, DemuxLimits.MAX_SYNC_SCAN);
        if (start < 0) throw new MediaFormatException("MP3 のフレームが見つからない");
        int[] h = header(r.u8(start), r.u8(start + 1), r.u8(start + 2), r.u8(start + 3));
        int spf = h[1], rate = h[2], channels = h[3];
        // Xing・Info（MPEG-1 は副情報 32 / 17 バイト、MPEG-2・2.5 は 17 / 9 バイトの後）か VBRI（見出しの 32 バイト後）
        int side = h[4] == 1 ? (channels == 1 ? 17 : 32) : (channels == 1 ? 9 : 17);
        long x = start + 4 + side;
        long frames = -1, bytes = -1;
        int[] toc = null;
        int delay = 0;
        boolean infoFrame = false;
        if (r.has(x + 7) && tag(r, x, "Xing", "Info")) {
            infoFrame = true;
            long flags = r.u32(x + 4);
            long q = x + 8;
            if ((flags & 1) != 0) {
                frames = r.u32(q);
                q += 4;
            }
            if ((flags & 2) != 0) {
                bytes = r.u32(q);
                q += 4;
            }
            if ((flags & 4) != 0 && r.has(q + 99)) {
                toc = new int[100];
                for (int i = 0; i < 100; i++) toc[i] = r.u8(q + i);
                q += 100;
            }
            if ((flags & 8) != 0) q += 4;
            // LAME の拡張: 21 バイト目から符号器の遅れ（12 ビット）と末尾の詰め物（12 ビット）
            if (q + 24 <= start + h[0] && r.has(q + 23)) {
                int d = r.u8(q + 21) << 4 | r.u8(q + 22) >> 4;
                if (d > 0) delay = d + DECODER_DELAY;
            }
        } else if (r.has(start + 4 + 32 + 17) && tag(r, start + 4 + 32, "VBRI", "VBRI")) {
            infoFrame = true;
            bytes = r.u32(start + 4 + 32 + 10);
            frames = r.u32(start + 4 + 32 + 14);
        }
        long duration = frames > 0 ? Math.max(0, frames * spf - delay) : -1;
        if (duration < 0 && r.measure() != ByteSource.UNKNOWN) {
            long kbps = (h[4] == 1 ? KBPS_V1 : KBPS_V2)[r.u8(start + 2) >> 4];
            duration = (r.length() - start) * 8 * rate / (kbps * 1000);
        }
        MediaTrack t = new MediaTrack(0, false, Codec.MP3, "mp3", new byte[0], rate, duration, 0, 0, rate, channels, delay);
        Mp3Demuxer d = new Mp3Demuxer(r, t, infoFrame ? start + h[0] : start, spf, toc, frames, bytes);
        return d;
    }

    private static boolean tag(MediaReader r, long p, String a, String b) throws IOException {
        for (String s : new String[]{a, b}) {
            boolean ok = true;
            for (int i = 0; i < 4 && ok; i++) ok = r.u8(p + i) == s.charAt(i);
            if (ok) return true;
        }
        return false;
    }

    @Override
    public List<MediaTrack> tracks() {
        return tracks;
    }

    @Override
    public long durationMicros() {
        return track.duration() < 0 ? -1 : track.toMicros(track.duration());
    }

    @Override
    public boolean next(MediaPacket into) throws IOException {
        try {
            int[] h = headerAt(pos);
            if (h == null) {
                // 同期が外れた（壊れた・ID3v1 の TAG）: 先を探す
                long p = sync(r, pos, DemuxLimits.MAX_SYNC_SCAN);
                if (p < 0) return false;
                pos = p;
                h = headerAt(pos);
            }
            r.readFully(pos, into.reserve(h[0]), 0, h[0]);
            pos += h[0];
            into.track(0);
            into.sameTime(index * samplesPerFrame - track.delay());
            into.duration(h[1]);
            into.key(true);
            index++;
            return true;
        } catch (EOFException truncated) {
            return false;
        }
    }

    @Override
    public void seek(long micros) throws IOException {
        long length = r.length();
        long target = Math.max(0, track.fromMicros(Math.max(0, micros)) + track.delay());
        long i = target / samplesPerFrame;
        long at;
        if (toc != null && frames > 0 && bytes > 0) {
            // VBR: 目次の百分率から位置、フレームの番号は百分率から
            double pct = Math.min(99.999, 100.0 * i / frames);
            int k = (int) pct;
            double fa = toc[k], fb = k < 99 ? toc[k + 1] : 256;
            at = first + (long) ((fa + (fb - fa) * (pct - k)) / 256.0 * bytes);
            i = (long) (pct / 100 * frames);
        } else {
            // 固定のビットレート: 平均のフレームの長さから
            int[] h = headerAt(first);
            if (h == null) {
                pos = first;
                index = 0;
                return;
            }
            int kbps = (h[4] == 1 ? KBPS_V1 : KBPS_V2)[r.u8(first + 2) >> 4];
            double frameBytes = (h[4] == 1 ? 144.0 : 72.0) * kbps * 1000 / h[2];
            at = first + (long) (i * frameBytes);
        }
        if (length != ByteSource.UNKNOWN && at >= length) {
            pos = length;
            index = frames > 0 ? frames : i;
            return;
        }
        long p = sync(r, Math.max(first, at), 64 * 1024);
        pos = p < 0 ? (length == ByteSource.UNKNOWN ? at : length) : p;
        index = i;
    }

    @Override
    public void close() throws IOException {
        r.close(); // 入力（ファイルの口ほか）は分離器と一緒に閉じる
    }
}
