package io.github.bulixengine.core.l1_base.media.container_demux.webm;

import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.DemuxLimits;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack;
import io.github.bulixengine.core.l1_base.media.container_demux.track_and_packet.MediaTrack.Codec;

import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * WebM（Matroska）の Segment の見出し（Info・Tracks・SeekHead・Cues）を読む（計画書 §3.8 BX-216 ②）。時刻は TimestampScale（ns）の単位で、
 * トラックの {@link MediaTrack#timescale} は {@code 1e9 / TimestampScale}（既定の 1,000,000 ns なら 1/1000 秒）。
 */
final class WebmHeader {
    long timestampScale = 1_000_000;
    double duration = -1;
    final List<MediaTrack> tracks = new ArrayList<>();
    /** トラックごとの Matroska の TrackNumber・表示の時刻から引く量（CodecDelay をトラックの単位へ四捨五入）・既定の長さ（単位）。 */
    final List<long[]> trackData = new ArrayList<>();
    /** Cues の位置（絶対。無ければ -1）と最初の Cluster の位置（無ければ -1）。 */
    long cuesPos = -1, firstCluster = -1;

    @FunctionalInterface
    interface Visitor {
        void element(Ebml e) throws IOException;
    }

    /** {@code from} から {@code end} の子を順に訪ねる（大きさの分からない子は {@link MediaFormatException}）。 */
    static void children(MediaReader r, long from, long end, Visitor v) throws IOException {
        Ebml e = new Ebml();
        long pos = from;
        for (int n = 0; e.read(r, pos, end); n++) {
            if (n >= DemuxLimits.MAX_CHILDREN) throw new MediaFormatException("EBML の子が多すぎる");
            if (e.size == Ebml.UNKNOWN_SIZE) throw new MediaFormatException("大きさの分からない要素（ID " + Integer.toHexString(e.id) + "）");
            v.element(e);
            pos = e.body + e.size;
        }
    }

    static void checkHeader(Ebml e) throws MediaFormatException {
        if (e.size == Ebml.UNKNOWN_SIZE || e.size > DemuxLimits.MAX_HEADER_BYTES) {
            throw new MediaFormatException("見出しの要素の大きさ（ID " + Integer.toHexString(e.id) + "）: " + e.size);
        }
    }

    /** Segment の子を最初の Cluster まで読む。 */
    static WebmHeader read(MediaReader r, long segmentBody, long segmentEnd) throws IOException {
        WebmHeader h = new WebmHeader();
        List<long[]> trackElements = new ArrayList<>();
        Ebml e = new Ebml();
        long pos = segmentBody;
        for (int n = 0; e.read(r, pos, segmentEnd); n++) {
            if (n >= DemuxLimits.MAX_CHILDREN) throw new MediaFormatException("Segment の子が多すぎる");
            if (e.id == Ebml.CLUSTER) {
                h.firstCluster = e.start;
                break;
            }
            if (e.size == Ebml.UNKNOWN_SIZE) throw new MediaFormatException("大きさの分からない要素（ID " + Integer.toHexString(e.id) + "）");
            if (e.id == Ebml.INFO) {
                checkHeader(e);
                children(r, e.body, e.body + e.size, c -> {
                    if (c.id == Ebml.TIMESTAMP_SCALE) h.timestampScale = Ebml.uint(r, c);
                    else if (c.id == Ebml.DURATION) h.duration = Ebml.floating(r, c);
                });
            } else if (e.id == Ebml.TRACKS) {
                checkHeader(e);
                trackElements.add(new long[]{e.body, e.body + e.size});
            } else if (e.id == Ebml.SEEK_HEAD) {
                checkHeader(e);
                seekHead(r, e, segmentBody, h);
            } else if (e.id == Ebml.CUES) {
                h.cuesPos = e.start;
            }
            pos = e.body + e.size;
        }
        if (h.timestampScale <= 0 || h.timestampScale > 1_000_000_000L) throw new MediaFormatException("TimestampScale " + h.timestampScale);
        for (long[] t : trackElements) tracks(r, t[0], t[1], h);
        if (h.tracks.isEmpty()) throw new MediaFormatException("WebM にトラックが無い");
        return h;
    }

    private static void seekHead(MediaReader r, Ebml e, long segmentBody, WebmHeader h) throws IOException {
        children(r, e.body, e.body + e.size, s -> {
            if (s.id != Ebml.SEEK) return;
            long[] idPos = {-1, -1};
            children(r, s.body, s.body + s.size, c -> {
                if (c.id == Ebml.SEEK_ID) idPos[0] = Ebml.uint(r, c);
                else if (c.id == Ebml.SEEK_POSITION) idPos[1] = Ebml.uint(r, c);
            });
            if (idPos[0] == Ebml.CUES && idPos[1] >= 0 && h.cuesPos < 0) h.cuesPos = segmentBody + idPos[1];
        });
    }

    private static void tracks(MediaReader r, long from, long end, WebmHeader h) throws IOException {
        long timescale = 1_000_000_000L / h.timestampScale;
        children(r, from, end, te -> {
            if (te.id != Ebml.TRACK_ENTRY) return;
            if (h.tracks.size() >= DemuxLimits.MAX_TRACKS) throw new MediaFormatException("トラックが多すぎる");
            long[] f = new long[9]; // 番号・種類・遅れ（ns）・既定の長さ（ns）・幅・高さ・周波数・チャンネル・符号化あり
            String[] codecId = {""};
            byte[][] priv = {new byte[0]};
            children(r, te.body, te.body + te.size, c -> {
                switch (c.id) {
                    case Ebml.TRACK_NUMBER -> f[0] = Ebml.uint(r, c);
                    case Ebml.TRACK_TYPE -> f[1] = Ebml.uint(r, c);
                    case Ebml.CODEC_ID -> codecId[0] = Ebml.string(r, c);
                    case Ebml.CODEC_PRIVATE -> priv[0] = r.bytes(c.body, c.size, DemuxLimits.MAX_CONFIG_BYTES, "CodecPrivate");
                    case Ebml.CODEC_DELAY -> f[2] = Ebml.uint(r, c);
                    case Ebml.DEFAULT_DURATION -> f[3] = Ebml.uint(r, c);
                    case Ebml.CONTENT_ENCODINGS -> f[8] = 1;
                    case Ebml.VIDEO -> children(r, c.body, c.body + c.size, v -> {
                        if (v.id == Ebml.PIXEL_WIDTH) f[4] = Ebml.uint(r, v);
                        else if (v.id == Ebml.PIXEL_HEIGHT) f[5] = Ebml.uint(r, v);
                    });
                    case Ebml.AUDIO -> children(r, c.body, c.body + c.size, a -> {
                        if (a.id == Ebml.SAMPLING_FREQUENCY) f[6] = (long) Ebml.floating(r, a);
                        else if (a.id == Ebml.CHANNELS) f[7] = Ebml.uint(r, a);
                    });
                    default -> {
                    }
                }
            });
            if (f[1] != 1 && f[1] != 2) return; // 映像（1）と音声（2）だけ
            f[2] = Math.min(f[2], 60_000_000_000L); // CodecDelay・既定の長さは 1 分までで切る（掛け算を溢れさせない）
            f[3] = Math.min(f[3], 60_000_000_000L);
            boolean video = f[1] == 1;
            Codec codec = f[8] != 0 ? Codec.UNSUPPORTED : codec(codecId[0]);
            int rate = (int) Math.min(Integer.MAX_VALUE, f[6]);
            int delay = 0;
            if (codec == Codec.OPUS && priv[0].length >= 12) delay = (priv[0][10] & 0xFF) | (priv[0][11] & 0xFF) << 8;
            else if (!video && f[2] > 0) delay = (int) Math.min(Integer.MAX_VALUE, f[2] * rate / 1_000_000_000L);
            long dur = h.duration >= 0 ? (long) h.duration : -1;
            h.tracks.add(new MediaTrack(h.tracks.size(), video, codec, codecId[0], priv[0], timescale, dur,
                    (int) Math.min(65535, f[4]), (int) Math.min(65535, f[5]), video ? 0 : rate, video ? 0 : (int) Math.min(255, f[7]), delay));
            // ffmpeg と同じく CodecDelay をトラックの単位へ四捨五入して表示の時刻から引く
            long delayTb = (f[2] * timescale + 500_000_000L) / 1_000_000_000L;
            long defaultTb = f[3] * timescale / 1_000_000_000L;
            h.trackData.add(new long[]{f[0], delayTb, defaultTb});
        });
    }

    static Codec codec(String id) {
        return switch (id) {
            case "V_VP8" -> Codec.VP8;
            case "V_VP9" -> Codec.VP9;
            case "V_AV1" -> Codec.AV1;
            case "V_MPEG4/ISO/AVC" -> Codec.H264;
            case "A_OPUS" -> Codec.OPUS;
            case "A_VORBIS" -> Codec.VORBIS;
            case "A_AAC" -> Codec.AAC;
            case "A_MPEG/L3" -> Codec.MP3;
            default -> Codec.UNSUPPORTED;
        };
    }

    /** Cues を読み、{@code trackNumber} の点の {時刻（単位）, Cluster の絶対位置} を時刻の順に返す（その番号の点が無ければ全ての点）。 */
    static long[][] cues(MediaReader r, long cuesPos, long segmentBody, long trackNumber) throws IOException {
        Ebml e = new Ebml();
        if (!e.read(r, cuesPos, Long.MAX_VALUE) || e.id != Ebml.CUES) return new long[2][0];
        checkHeader(e);
        List<long[]> mine = new ArrayList<>(), all = new ArrayList<>();
        children(r, e.body, e.body + e.size, cp -> {
            if (cp.id != Ebml.CUE_POINT) return;
            if (all.size() >= DemuxLimits.MAX_CUE_POINTS) throw new MediaFormatException("Cues の点が多すぎる");
            long[] time = {-1};
            children(r, cp.body, cp.body + cp.size, c -> {
                if (c.id == Ebml.CUE_TIME) {
                    time[0] = Ebml.uint(r, c);
                } else if (c.id == Ebml.CUE_TRACK_POSITIONS) {
                    long[] tp = {-1, -1};
                    children(r, c.body, c.body + c.size, x -> {
                        if (x.id == Ebml.CUE_TRACK) tp[0] = Ebml.uint(r, x);
                        else if (x.id == Ebml.CUE_CLUSTER_POSITION) tp[1] = Ebml.uint(r, x);
                    });
                    if (time[0] >= 0 && tp[1] >= 0) {
                        long[] point = {time[0], segmentBody + tp[1]};
                        all.add(point);
                        if (tp[0] == trackNumber) mine.add(point);
                    }
                }
            });
        });
        List<long[]> use = mine.isEmpty() ? all : mine;
        use.sort((a, b) -> Long.compare(a[0], b[0]));
        long[][] out = new long[2][use.size()];
        for (int i = 0; i < use.size(); i++) {
            out[0][i] = use.get(i)[0];
            out[1][i] = use.get(i)[1];
        }
        return out;
    }
}
