package io.github.bulixengine.core.l1_base.media.container_demux.webm;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.DemuxLimits;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.Demuxer;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaPacket;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.EOFException;
import java.io.IOException;
import java.util.Collections;
import java.util.List;

/**
 * WebM（Matroska）の分離器（計画書 §3.8 BX-216 ②）。Cluster を前から順に読み、SimpleBlock と BlockGroup の Block を包みにする
 * （lacing の Xiph・EBML・固定長も分ける）。大きさの分からない Segment・Cluster（生配信の形）も読む。時刻は ffmpeg と同じく
 * Cluster の時刻＋ブロックの相対の時刻から CodecDelay を引く。シークは Cues（無ければ Cluster の時刻を前から辿る）で行う。
 */
public final class WebmDemuxer implements Demuxer {
    private final MediaReader r;
    private final WebmHeader h;
    private final List<MediaTrack> tracks;
    private final long segmentBody, segmentEnd;
    private final int videoId;
    private long[][] cues;

    /** 次に読む要素の位置（Cluster の中か、Segment の直下）。 */
    private long pos;
    /** 今の Cluster の終わり（Cluster の外なら -1）・大きさが分からないか・時刻。 */
    private long clusterEnd = -1;
    private boolean clusterUnknown;
    private long clusterTs;
    /** 1 つのブロックを分けたフレームの残り。 */
    private final long[] laceOffset = new long[DemuxLimits.MAX_LACED_FRAMES];
    private final int[] laceSize = new int[DemuxLimits.MAX_LACED_FRAMES];
    private int laceCount, laceNext, laceTrack;
    private long lacePts, laceStep, laceDuration;
    private boolean laceKey;
    /** シークの後、映像のキーフレームまで包みを捨てる。 */
    private boolean skipUntilVideoKey;
    private final Ebml e = new Ebml(), g = new Ebml();

    private WebmDemuxer(MediaReader r, WebmHeader h, long segmentBody, long segmentEnd) {
        this.r = r;
        this.h = h;
        this.tracks = Collections.unmodifiableList(h.tracks);
        this.segmentBody = segmentBody;
        this.segmentEnd = segmentEnd;
        int v = -1;
        for (MediaTrack t : h.tracks) if (t.video() && v < 0) v = t.id();
        this.videoId = v;
        this.pos = h.firstCluster >= 0 ? h.firstCluster : segmentEnd;
    }

    /** EBML の見出し（DocType が webm か matroska）と Segment を読んで開く。 */
    public static WebmDemuxer open(MediaReader r) throws IOException {
        Ebml e = new Ebml();
        if (!e.read(r, 0, Long.MAX_VALUE) || e.id != Ebml.EBML) throw new MediaFormatException("EBML の見出しが無い");
        WebmHeader.checkHeader(e);
        String[] doc = {""};
        WebmHeader.children(r, e.body, e.body + e.size, c -> {
            if (c.id == Ebml.DOC_TYPE) doc[0] = Ebml.string(r, c);
        });
        if (!doc[0].equals("webm") && !doc[0].equals("matroska")) throw new MediaFormatException("DocType が webm でない: " + doc[0]);
        long pos = e.body + e.size;
        for (int n = 0; ; n++) {
            if (n >= DemuxLimits.MAX_CHILDREN || !e.read(r, pos, Long.MAX_VALUE)) throw new MediaFormatException("Segment が無い");
            if (e.id == Ebml.SEGMENT) break;
            if (e.size == Ebml.UNKNOWN_SIZE) throw new MediaFormatException("Segment の前に大きさの分からない要素");
            pos = e.body + e.size;
        }
        long end = e.size == Ebml.UNKNOWN_SIZE ? Long.MAX_VALUE : e.body + e.size;
        return new WebmDemuxer(r, WebmHeader.read(r, e.body, end), e.body, end);
    }

    @Override
    public List<MediaTrack> tracks() {
        return tracks;
    }

    @Override
    public long durationMicros() {
        return h.duration < 0 ? -1 : (long) (h.duration * h.timestampScale / 1000.0);
    }

    @Override
    public boolean next(MediaPacket into) throws IOException {
        try {
            while (true) {
                if (laceNext < laceCount) {
                    int i = laceNext++;
                    if (skipUntilVideoKey && !(laceTrack == videoId && laceKey && i == 0)) continue;
                    skipUntilVideoKey = false;
                    r.readFully(laceOffset[i], into.reserve(laceSize[i]), 0, laceSize[i]);
                    into.track(laceTrack);
                    into.sameTime(lacePts + i * laceStep);
                    into.duration(laceDuration);
                    into.key(laceKey);
                    return true;
                }
                if (!advance()) return false;
            }
        } catch (EOFException truncated) {
            // 途中で切れたファイルは、切れた所で終わる
            pos = segmentEnd;
            clusterEnd = -1;
            laceCount = laceNext = 0;
            return false;
        }
    }

    /** 次のブロックまで進めてフレームを並べる。Segment の終わりなら false。 */
    private boolean advance() throws IOException {
        while (true) {
            if (clusterEnd < 0) {
                if (!e.read(r, pos, segmentEnd)) return false;
                if (e.id == Ebml.CLUSTER) {
                    clusterUnknown = e.size == Ebml.UNKNOWN_SIZE;
                    clusterEnd = e.end(segmentEnd);
                    clusterTs = 0;
                    pos = e.body;
                    continue;
                }
                if (e.size == Ebml.UNKNOWN_SIZE) throw new MediaFormatException("Cluster の外に大きさの分からない要素");
                pos = e.body + e.size;
                continue;
            }
            if (!e.read(r, pos, clusterEnd) || clusterUnknown && Ebml.topLevel(e.id)) {
                if (!clusterUnknown) pos = clusterEnd;
                clusterEnd = -1;
                continue;
            }
            if (e.size == Ebml.UNKNOWN_SIZE) throw new MediaFormatException("Cluster の中に大きさの分からない要素");
            pos = e.body + e.size;
            if (e.id == Ebml.CLUSTER_TIMESTAMP) {
                clusterTs = Ebml.uint(r, e);
            } else if (e.id == Ebml.SIMPLE_BLOCK) {
                if (block(e.body, e.size, true, false, -1)) return true;
            } else if (e.id == Ebml.BLOCK_GROUP) {
                long blockBody = -1, blockSize = 0, duration = -1;
                boolean reference = false;
                long p = e.body, end = e.body + e.size;
                for (int n = 0; g.read(r, p, end); n++) {
                    if (n >= DemuxLimits.MAX_CHILDREN || g.size == Ebml.UNKNOWN_SIZE) throw new MediaFormatException("BlockGroup が壊れている");
                    if (g.id == Ebml.BLOCK) {
                        blockBody = g.body;
                        blockSize = g.size;
                    } else if (g.id == Ebml.BLOCK_DURATION) {
                        duration = Ebml.uint(r, g);
                    } else if (g.id == Ebml.REFERENCE_BLOCK) {
                        reference = true;
                    }
                    p = g.body + g.size;
                }
                if (blockBody >= 0 && block(blockBody, blockSize, false, !reference, duration)) return true;
            }
        }
    }

    /** ブロックを読み、フレームを並べる。知らないトラックなら false。 */
    private boolean block(long body, long size, boolean simple, boolean groupKey, long duration) throws IOException {
        long end = body + size;
        int first = r.u8(body);
        int len = Integer.numberOfLeadingZeros(first) - 23;
        if (len < 1 || len > 8 || body + len + 3 > end) throw new MediaFormatException("ブロックの見出しが壊れている");
        long number = first & (0xFF >> len);
        for (int i = 1; i < len; i++) number = number << 8 | r.u8(body + i);
        int track = -1;
        for (int i = 0; i < h.trackData.size(); i++) if (h.trackData.get(i)[0] == number) track = i;
        if (track < 0) return false;
        int rel = (short) r.u16(body + len);
        int flags = r.u8(body + len + 2);
        long data = body + len + 3;
        int lacing = flags >> 1 & 3;
        int count = 1;
        if (lacing == 0) {
            laceOffset[0] = data;
            laceSize[0] = checkedSize(end - data);
        } else {
            count = r.u8(data++) + 1;
            if (count > DemuxLimits.MAX_LACED_FRAMES) throw new MediaFormatException("lacing のフレームが多すぎる");
            data = lacing == 1 ? xiph(data, end, count) : lacing == 3 ? ebml(data, end, count) : fixed(data, end, count);
        }
        MediaTrack t = h.tracks.get(track);
        long[] td = h.trackData.get(track);
        laceTrack = track;
        laceCount = count;
        laceNext = 0;
        lacePts = clusterTs + rel - td[1];
        laceStep = td[2];
        laceDuration = duration >= 0 ? duration : td[2];
        laceKey = !t.video() || (simple ? (flags & 0x80) != 0 : groupKey);
        return true;
    }

    private int checkedSize(long n) throws MediaFormatException {
        if (n < 0 || n > DemuxLimits.MAX_PACKET_BYTES) throw new MediaFormatException("フレームの大きさ " + n);
        return (int) n;
    }

    /** Xiph の lacing: 最後以外の大きさを 255 の続きで書く。 */
    private long xiph(long p, long end, int count) throws IOException {
        long sum = 0;
        for (int i = 0; i < count - 1; i++) {
            long s = 0;
            int b;
            do {
                if (p >= end) throw new MediaFormatException("Xiph の lacing が切れている");
                b = r.u8(p++);
                s += b;
            } while (b == 255);
            laceSize[i] = checkedSize(s);
            sum += s;
        }
        return place(p, end, count, sum);
    }

    /** EBML の lacing: 最初の大きさは符号なし、次からは前との差を符号つきで書く。 */
    private long ebml(long p, long end, int count) throws IOException {
        long[] v = new long[2];
        p = vint(p, end, v);
        long s = v[0], sum = s;
        laceSize[0] = checkedSize(s);
        for (int i = 1; i < count - 1; i++) {
            p = vint(p, end, v);
            s += v[0] - ((1L << (7 * v[1] - 1)) - 1);
            laceSize[i] = checkedSize(s);
            sum += s;
        }
        return place(p, end, count, sum);
    }

    private long fixed(long p, long end, int count) throws MediaFormatException {
        long total = end - p;
        if (total < 0 || total % count != 0) throw new MediaFormatException("固定長の lacing が割り切れない");
        for (int i = 0; i < count - 1; i++) laceSize[i] = checkedSize(total / count);
        return place(p, end, count, total / count * (count - 1));
    }

    /** 最後のフレームの大きさを残りから決め、各フレームの位置を並べる。 */
    private long place(long p, long end, int count, long sumBeforeLast) throws MediaFormatException {
        laceSize[count - 1] = checkedSize(end - p - sumBeforeLast);
        long at = p;
        for (int i = 0; i < count; i++) {
            laceOffset[i] = at;
            at += laceSize[i];
        }
        return p;
    }

    /** 可変長の整数（印を外した値と長さを {@code out} へ）。 */
    private long vint(long p, long end, long[] out) throws IOException {
        if (p >= end) throw new MediaFormatException("lacing の大きさが切れている");
        int first = r.u8(p);
        int len = Integer.numberOfLeadingZeros(first) - 23;
        if (len < 1 || len > 8 || p + len > end) throw new MediaFormatException("lacing の大きさが壊れている");
        long v = first & (0xFF >> len);
        for (int i = 1; i < len; i++) v = v << 8 | r.u8(p + i);
        out[0] = v;
        out[1] = len;
        return p + len;
    }

    @Override
    public void seek(long micros) throws IOException {
        laceCount = laceNext = 0;
        clusterEnd = -1;
        skipUntilVideoKey = videoId >= 0;
        if (h.firstCluster < 0) {
            pos = segmentEnd;
            return;
        }
        long target = Math.max(0, micros) * 1000 / h.timestampScale;
        if (cues == null) {
            long ref = h.trackData.get(videoId >= 0 ? videoId : 0)[0];
            cues = h.cuesPos >= 0 ? WebmHeader.cues(r, h.cuesPos, segmentBody, ref) : new long[2][0];
        }
        if (cues[0].length > 0) {
            pos = cues[1][0];
            for (int i = 0; i < cues[0].length && cues[0][i] <= target; i++) pos = cues[1][i];
            return;
        }
        pos = scanClusters(target);
    }

    /** Cues の無いファイル: Cluster の時刻を前から辿り、{@code target} 以前で最後の Cluster の位置。 */
    private long scanClusters(long target) throws IOException {
        long best = h.firstCluster, p = h.firstCluster;
        for (int n = 0; n < DemuxLimits.MAX_CHILDREN && e.read(r, p, segmentEnd); n++) {
            if (e.id == Ebml.CLUSTER) {
                if (e.size == Ebml.UNKNOWN_SIZE) return best; // 大きさの分からない Cluster は飛べない
                long ts = -1, q = e.body, end = e.body + e.size;
                if (g.read(r, q, end) && g.id == Ebml.CLUSTER_TIMESTAMP) ts = Ebml.uint(r, g);
                if (ts > target) return best;
                if (ts >= 0) best = e.start;
            } else if (e.size == Ebml.UNKNOWN_SIZE) {
                return best;
            }
            p = e.body + e.size;
        }
        return best;
    }

    @Override
    public void close() throws IOException {
        r.close(); // 入力（ファイルの口ほか）は分離器と一緒に閉じる
    }
}
