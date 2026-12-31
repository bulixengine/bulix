package io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.DemuxLimits;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack.Codec;

import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.ByteSource;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Ogg（Opus・Vorbis の音声）の分離器（計画書 §3.8 BX-216 ②）。ページを前から読み、ページを跨ぐ包みをつなぐ。Opus・Vorbis 以外の流れ
 * （Theora・FLAC ほか）は読み飛ばす。時刻は ffmpeg と同じく、流れの始め（とシークの後）は最初のページの granule からそのページで終わる包みの
 * 長さの和を引き、Opus はさらに pre-skip を引く。最後のページ（EOS）の包みは granule の終わりで切る。シークは granule の二分探索。
 * Vorbis のシークの後の最初の包みは前の窓を見ていないので長さ（と始まり）が仮で、終わりと次の包みからは通して読んだときと同じ
 * （復号器もこの包みの音は出さない）。
 */
public final class OggDemuxer implements Demuxer {
    private static final long UNKNOWN_PTS = Long.MIN_VALUE;
    /** Opus はシークの先の 80 ms 前から解く（RFC 7845 §4.6。復号器が落ち着くまで）。 */
    private static final int OPUS_PREROLL = 3840;

    private static final class Stream {
        final int serial, track;
        final Codec codec;
        final List<byte[]> headers = new ArrayList<>();
        int preSkip;
        VorbisDurations vorbis;
        byte[] partial = new byte[0];
        int partialLen;
        boolean partialOk = true;
        long lastSeq = -1, nextPts = UNKNOWN_PTS;
        /** 時刻が分からないときに読む次のページの前のページの granule（分からなければ -1）。EOS のページは末尾を切るので終わりから逆算できない。 */
        long anchorGranule = -1;
        MediaTrack info;

        Stream(int serial, int track, Codec codec) {
            this.serial = serial;
            this.track = track;
            this.codec = codec;
        }

        int headersNeeded() {
            return codec == Codec.OPUS ? 2 : 3;
        }

        long offset() {
            return codec == Codec.OPUS ? preSkip : 0;
        }
    }

    private final MediaReader r;
    private final OggPage page = new OggPage();
    private final List<Stream> streams = new ArrayList<>();
    private List<MediaTrack> tracks;
    private long pos, dataStart;
    private boolean ended;
    /** 今のページで終わった包み（1 つの流れの分）。 */
    private byte[] q = new byte[1 << 16];
    private final int[] qOff = new int[256], qLen = new int[256];
    private final long[] qPts = new long[256], qDur = new long[256];
    private int qCount, qNext, qTrack;

    private OggDemuxer(MediaReader r) {
        this.r = r;
    }

    public static OggDemuxer open(MediaReader r) throws IOException {
        OggDemuxer d = new OggDemuxer(r);
        d.readHeaders();
        return d;
    }

    private Stream find(int serial) {
        for (Stream s : streams) if (s.serial == serial) return s;
        return null;
    }

    /** 見出しのページ（BOS と、各流れの残りの見出しの包み）を読み、包みの始まる位置を決める。 */
    private void readHeaders() throws IOException {
        long p = 0, bytes = 0;
        for (int n = 0; ; n++) {
            int status = page.read(r, p);
            if (status != OggPage.OK) throw new MediaFormatException(p == 0 ? "Ogg のページが無い" : "Ogg の見出しが途中で終わる");
            bytes += page.end - page.start;
            if (bytes > DemuxLimits.MAX_HEADER_BYTES || n > DemuxLimits.MAX_CHILDREN) throw new MediaFormatException("Ogg の見出しが長すぎる");
            p = page.end;
            Stream s = find(page.serial);
            if (s == null && (page.flags & OggPage.BOS) != 0) s = newStream();
            if (s == null) {
                if ((page.flags & OggPage.BOS) == 0 && streams.isEmpty()) throw new MediaFormatException("Ogg に Opus・Vorbis の流れが無い");
                continue;
            }
            if (s.info != null) continue;
            collect(s);
            for (int i = 0; i < qCount && s.headers.size() < s.headersNeeded(); i++) {
                s.headers.add(Arrays.copyOfRange(q, qOff[i], qOff[i] + qLen[i]));
            }
            if (s.headers.size() == s.headersNeeded()) s.info = track(s);
            boolean all = true;
            for (Stream x : streams) all &= x.info != null;
            if (all) break;
        }
        qCount = qNext = 0;
        dataStart = pos = p;
        for (Stream s : streams) s.anchorGranule = 0; // 見出しのページの granule は 0
        long[] lastGranule = tailGranules();
        List<MediaTrack> out = new ArrayList<>();
        for (Stream s : streams) {
            MediaTrack t = s.info;
            long g = lastGranule[s.track];
            out.add(new MediaTrack(t.id(), false, t.codec(), t.codecTag(), t.config(), t.timescale(), g < 0 ? -1 : Math.max(0, g - s.offset()), 0, 0,
                    t.sampleRate(), t.channels(), t.delay()));
        }
        tracks = Collections.unmodifiableList(out);
    }

    /** BOS のページの最初の包みで符号の種類を見分ける。Opus・Vorbis でなければ null（その流れは読み飛ばす）。 */
    private Stream newStream() throws MediaFormatException {
        byte[] b = page.buf;
        int o = page.bodyOffset, n = page.bodySize;
        Codec c = null;
        if (n >= 8 && b[o] == 'O' && b[o + 1] == 'p' && b[o + 2] == 'u' && b[o + 3] == 's' && b[o + 4] == 'H' && b[o + 5] == 'e') c = Codec.OPUS;
        else if (n >= 7 && b[o] == 1 && b[o + 1] == 'v' && b[o + 2] == 'o' && b[o + 3] == 'r' && b[o + 4] == 'b') c = Codec.VORBIS;
        if (c == null) return null;
        if (streams.size() >= DemuxLimits.MAX_TRACKS) throw new MediaFormatException("Ogg の流れが多すぎる");
        Stream s = new Stream(page.serial, streams.size(), c);
        streams.add(s);
        return s;
    }

    private MediaTrack track(Stream s) throws MediaFormatException {
        byte[] h = s.headers.get(0);
        if (s.codec == Codec.OPUS) {
            if (h.length < 19 || (h[8] & 0xF0) != 0) throw new MediaFormatException("OpusHead が壊れている");
            s.preSkip = (h[10] & 0xFF) | (h[11] & 0xFF) << 8;
            return new MediaTrack(s.track, false, Codec.OPUS, "opus", h, 48000, -1, 0, 0, 48000, h[9] & 0xFF, s.preSkip);
        }
        s.vorbis = new VorbisDurations(h, s.headers.get(2));
        int rate = OggPage.le32(h, 12);
        if (rate <= 0) throw new MediaFormatException("Vorbis の周波数 " + rate);
        // Matroska の CodecPrivate と同じ形（2・最初の 2 つの見出しの長さを Xiph の lacing で・3 つの見出し）
        ByteArrayOutputStream c = new ByteArrayOutputStream();
        c.write(2);
        for (int i = 0; i < 2; i++) {
            int len = (i == 0 ? h : commentWithoutTags(s.headers.get(1))).length;
            for (; len >= 255; len -= 255) c.write(255);
            c.write(len);
        }
        c.writeBytes(s.headers.get(0));
        c.writeBytes(commentWithoutTags(s.headers.get(1)));
        c.writeBytes(s.headers.get(2));
        if (c.size() > DemuxLimits.MAX_CONFIG_BYTES) throw new MediaFormatException("Vorbis の見出しが大きすぎる");
        return new MediaTrack(s.track, false, Codec.VORBIS, "vorbis", c.toByteArray(), rate, -1, 0, 0, rate, h[11] & 0xFF, 0);
    }

    /**
     * 注釈の見出しから注釈（表紙の画像を含み、MB になることがある）を外し、符号器の名前だけを残す（ffmpeg と同じ形。復号器は注釈を読まない）。
     */
    private static byte[] commentWithoutTags(byte[] c) {
        if (c.length <= 10 || c[0] != 3) return c;
        long newLen = 7 + 4 + (OggPage.le32(c, 7) & 0xFFFFFFFFL) + 4 + 1;
        if (newLen < 16 || newLen >= c.length) return c;
        byte[] out = Arrays.copyOf(c, (int) newLen);
        Arrays.fill(out, out.length - 5, out.length - 1, (byte) 0);
        out[out.length - 1] = 1;
        return out;
    }

    /** 末尾のページから流れごとの最後の granule（長さ）を読む。長さが分からなければ全て -1。 */
    private long[] tailGranules() throws IOException {
        long[] g = new long[streams.size()];
        Arrays.fill(g, -1);
        long length = r.measure();
        if (length == ByteSource.UNKNOWN) return g;
        long from = Math.max(dataStart, length - 2L * OggPage.MAX_PAGE);
        for (long p = page.sync(r, from, length - from); p >= 0; p = page.sync(r, page.end, length - page.end)) {
            Stream s = find(page.serial);
            if (s != null && page.granule != -1) g[s.track] = page.granule;
        }
        return g;
    }

    /** 今のページの本体を流れ {@code s} の包みへ分け、終わった包みを {@code q} へ並べる。 */
    private void collect(Stream s) throws MediaFormatException {
        qCount = qNext = 0;
        qTrack = s.track;
        if (s.lastSeq >= 0 && page.sequence != (s.lastSeq + 1 & 0xFFFFFFFFL)) { // ページが抜けた: 途中の包みを捨てる
            s.partialLen = 0;
            s.partialOk = false;
        }
        s.lastSeq = page.sequence;
        if ((page.flags & OggPage.CONTINUED) == 0) {
            s.partialLen = 0;
            s.partialOk = true;
        } else if (s.partialLen == 0) {
            s.partialOk = false; // 始まりを見ていない包みの続き
        }
        int used = 0;
        for (int i = 0, at = page.bodyOffset; i < page.segments; i++) {
            int n = page.lacing[i];
            if (s.partialOk) {
                if (s.partialLen + n > DemuxLimits.MAX_PACKET_BYTES) throw new MediaFormatException("Ogg の包みが大きすぎる");
                if (s.partial.length < s.partialLen + n) s.partial = Arrays.copyOf(s.partial, Math.max(s.partialLen + n, s.partial.length * 2));
                System.arraycopy(page.buf, at, s.partial, s.partialLen, n);
                s.partialLen += n;
            }
            at += n;
            if (n == 255) continue;
            if (s.partialOk) {
                if (q.length < used + s.partialLen) q = Arrays.copyOf(q, Math.max(used + s.partialLen, q.length * 2));
                System.arraycopy(s.partial, 0, q, used, s.partialLen);
                qOff[qCount] = used;
                qLen[qCount++] = s.partialLen;
                used += s.partialLen;
            }
            s.partialLen = 0;
            s.partialOk = true;
        }
    }

    /** 終わった包みに時刻と長さを付ける。 */
    private void time(Stream s) {
        if (s.nextPts == UNKNOWN_PTS && s.vorbis != null) s.vorbis.reset();
        long sum = 0;
        for (int i = 0; i < qCount; i++) sum += qDur[i] = duration(s, i);
        long pts = s.nextPts;
        if (pts == UNKNOWN_PTS) {
            boolean eos = (page.flags & OggPage.EOS) != 0, continued = (page.flags & OggPage.CONTINUED) != 0;
            if (eos && !continued && s.anchorGranule >= 0) pts = s.anchorGranule - s.offset();
            else pts = (page.granule == -1 ? 0 : page.granule - sum) - s.offset();
        }
        for (int i = 0; i < qCount; i++) {
            qPts[i] = pts;
            pts += qDur[i];
        }
        s.nextPts = pts;
        if ((page.flags & OggPage.EOS) == 0 || page.granule == -1 || qCount == 0) return;
        long end = page.granule - s.offset();
        if (s.codec == Codec.OPUS) {
            for (int i = 0; i < qCount; i++) {
                long skip = Math.min(qPts[i] + qDur[i] - end, qDur[i]);
                if (skip > 0) qDur[i] = skip < qDur[i] ? qDur[i] - skip : 1;
            }
        } else {
            qDur[qCount - 1] = Math.max(0, end - qPts[qCount - 1]);
        }
    }

    private long duration(Stream s, int i) {
        if (s.codec == Codec.VORBIS) return s.vorbis.duration(q, qOff[i], qLen[i]);
        return opusDuration(q, qOff[i], qLen[i]);
    }

    /** Opus の包みの長さ（48 kHz の標本。TOC の構成と包みのフレームの数から。RFC 6716 §3.1）。 */
    static int opusDuration(byte[] b, int off, int len) {
        if (len < 1) return 0;
        int toc = b[off] & 0xFF, config = toc >> 3, count = toc & 3;
        int frame = config < 12 ? Math.max(480, 960 * (config & 3)) : config < 16 ? 480 << (config & 1) : 120 << (config & 3);
        int frames = count == 0 ? 1 : count < 3 ? 2 : len < 2 ? 0 : b[off + 1] & 0x3F;
        return frame * frames;
    }

    @Override
    public List<MediaTrack> tracks() {
        return tracks;
    }

    @Override
    public long durationMicros() {
        MediaTrack t = tracks.get(0);
        return t.duration() < 0 ? -1 : t.toMicros(t.duration());
    }

    @Override
    public boolean next(MediaPacket into) throws IOException {
        while (qNext >= qCount) {
            if (!nextPage()) return false;
        }
        int i = qNext++;
        System.arraycopy(q, qOff[i], into.reserve(qLen[i]), 0, qLen[i]);
        into.track(qTrack);
        into.sameTime(qPts[i]);
        into.duration(qDur[i]);
        into.key(true);
        return true;
    }

    private boolean nextPage() throws IOException {
        qCount = qNext = 0;
        if (ended) return false;
        int status = page.read(r, pos);
        if (status == OggPage.NOT_A_PAGE && page.sync(r, pos + 1, DemuxLimits.MAX_SYNC_SCAN) >= 0) status = OggPage.OK;
        if (status != OggPage.OK) {
            ended = true;
            return false;
        }
        pos = page.end;
        Stream s = find(page.serial);
        if (s != null && s.info != null) {
            collect(s);
            time(s);
        }
        return true;
    }

    @Override
    public void seek(long micros) throws IOException {
        qCount = qNext = 0;
        ended = false;
        for (Stream s : streams) {
            s.partialLen = 0;
            s.partialOk = true;
            s.lastSeq = -1;
            s.nextPts = UNKNOWN_PTS;
            s.anchorGranule = -1;
        }
        Stream ref = streams.get(0);
        long target = tracks.get(0).fromMicros(Math.max(0, micros)) + (ref.codec == Codec.OPUS ? ref.preSkip - OPUS_PREROLL : 0);
        long lo = dataStart, hi = r.length();
        if (hi != ByteSource.UNKNOWN) {
            for (int i = 0; i < 64 && hi - lo > 2L * OggPage.MAX_PAGE; i++) {
                long mid = lo + (hi - lo) / 2, g = granuleAfter(ref, mid, hi);
                if (g >= 0 && g <= target) lo = mid;
                else hi = mid;
            }
        }
        // 前から: target 以下の最後の ref のページの次から読む
        long resume = dataStart, anchor = 0;
        long p = lo == dataStart ? (page.read(r, lo) == OggPage.OK ? lo : -1) : page.sync(r, lo, 2L * OggPage.MAX_PAGE + 1);
        for (int n = 0; p >= 0 && n < DemuxLimits.MAX_CHILDREN; n++) {
            if (page.serial == ref.serial && page.granule != -1) {
                if (page.granule > target) break;
                resume = page.end;
                anchor = page.granule;
            }
            p = page.sync(r, page.end, DemuxLimits.MAX_SYNC_SCAN);
        }
        pos = resume;
        ref.anchorGranule = anchor;
    }

    /** {@code from} の後で最初の {@code s} のページの granule（-1 でないもの）。{@code hi} までに無ければ -1。 */
    private long granuleAfter(Stream s, long from, long hi) throws IOException {
        for (long p = page.sync(r, from, hi - from); p >= 0 && p < hi; p = page.sync(r, page.end, hi - page.end)) {
            if (page.serial == s.serial && page.granule != -1) return page.granule;
        }
        return -1;
    }

    @Override
    public void close() throws IOException {
        r.close(); // 入力（ファイルの口ほか）は分離器と一緒に閉じる
    }
}
