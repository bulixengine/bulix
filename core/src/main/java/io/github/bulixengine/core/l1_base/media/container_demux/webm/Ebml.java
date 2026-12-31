package io.github.bulixengine.core.l1_base.media.container_demux.webm;

import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaFormatException;
import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.IOException;

/**
 * EBML（Matroska・WebM の入れ物の符号）の 1 つの要素の見出しを読む使い回しの入れ物（計画書 §3.8 BX-216 ②）。
 * ID は印のビットを含めたまま、大きさは印を外した値で持つ（全て 1 の大きさは「分からない」= {@link #UNKNOWN_SIZE}）。
 */
public final class Ebml {
    static final long UNKNOWN_SIZE = -1;

    // 使う ID（印のビットを含む）
    public static final int EBML = 0x1A45DFA3, DOC_TYPE = 0x4282, SEGMENT = 0x18538067, SEEK_HEAD = 0x114D9B74, SEEK = 0x4DBB,
            SEEK_ID = 0x53AB, SEEK_POSITION = 0x53AC, INFO = 0x1549A966, TIMESTAMP_SCALE = 0x2AD7B1, DURATION = 0x4489,
            TRACKS = 0x1654AE6B, TRACK_ENTRY = 0xAE, TRACK_NUMBER = 0xD7, TRACK_TYPE = 0x83, CODEC_ID = 0x86, CODEC_PRIVATE = 0x63A2,
            CODEC_DELAY = 0x56AA, DEFAULT_DURATION = 0x23E383, VIDEO = 0xE0, PIXEL_WIDTH = 0xB0, PIXEL_HEIGHT = 0xBA, AUDIO = 0xE1,
            SAMPLING_FREQUENCY = 0xB5, CHANNELS = 0x9F, CONTENT_ENCODINGS = 0x6D80, CUES = 0x1C53BB6B, CUE_POINT = 0xBB, CUE_TIME = 0xB3,
            CUE_TRACK_POSITIONS = 0xB7, CUE_TRACK = 0xF7, CUE_CLUSTER_POSITION = 0xF1, CLUSTER = 0x1F43B675, CLUSTER_TIMESTAMP = 0xE7,
            SIMPLE_BLOCK = 0xA3, BLOCK_GROUP = 0xA0, BLOCK = 0xA1, BLOCK_DURATION = 0x9B, REFERENCE_BLOCK = 0xFB, TAGS = 0x1254C367,
            CHAPTERS = 0x1043A770, ATTACHMENTS = 0x1941A469;

    int id;
    /** 中身の大きさ（分からなければ {@link #UNKNOWN_SIZE}）。 */
    long size;
    long start, body;

    /** 中身の終わり（大きさが分からなければ {@code fallback}）。 */
    long end(long fallback) {
        return size == UNKNOWN_SIZE ? fallback : body + size;
    }

    /** Segment の直下の要素か（大きさの分からない Cluster は、次のこれらが出た所で終わる）。 */
    static boolean topLevel(int id) {
        return id == CLUSTER || id == CUES || id == TAGS || id == CHAPTERS || id == ATTACHMENTS || id == SEEK_HEAD || id == INFO || id == TRACKS;
    }

    /** {@code pos} から見出しを読む。{@code end} までに収まらなければ false。中身が {@code end} を越えたら {@link MediaFormatException}。 */
    boolean read(MediaReader r, long pos, long end) throws IOException {
        if (pos >= end || !r.has(pos)) return false;
        int first = r.u8(pos);
        int idLen = Integer.numberOfLeadingZeros(first) - 23;
        if (idLen < 1 || idLen > 4) throw new MediaFormatException("EBML の ID が壊れている（pos " + pos + "）");
        if (pos + idLen > end || !r.has(pos + idLen)) return false;
        int v = first;
        for (int i = 1; i < idLen; i++) v = v << 8 | r.u8(pos + i);
        long p = pos + idLen;
        int sFirst = r.u8(p);
        int sLen = Integer.numberOfLeadingZeros(sFirst) - 23;
        if (sLen < 1 || sLen > 8) throw new MediaFormatException("EBML の大きさが壊れている（pos " + p + "）");
        if (p + sLen > end) return false;
        long s = sFirst & (0xFF >> sLen);
        boolean allOnes = s == (0xFF >> sLen);
        for (int i = 1; i < sLen; i++) {
            int b = r.u8(p + i);
            allOnes &= b == 0xFF;
            s = s << 8 | b;
        }
        id = v;
        start = pos;
        body = p + sLen;
        size = allOnes ? UNKNOWN_SIZE : s;
        if (size != UNKNOWN_SIZE && (size > Long.MAX_VALUE - body || body + size > end && end != Long.MAX_VALUE)) {
            throw new MediaFormatException("EBML の要素が親を越える（ID " + Integer.toHexString(v) + "・pos " + pos + "）");
        }
        return true;
    }

    /** 符号なしの整数（8 バイトまで）。 */
    static long uint(MediaReader r, Ebml e) throws IOException {
        if (e.size < 0 || e.size > 8) throw new MediaFormatException("整数の要素の大きさ " + e.size);
        long v = 0;
        for (int i = 0; i < e.size; i++) v = v << 8 | r.u8(e.body + i);
        return v;
    }

    /** 浮動小数点（4 か 8 バイト）。 */
    static double floating(MediaReader r, Ebml e) throws IOException {
        if (e.size == 4) return Float.intBitsToFloat((int) r.u32(e.body));
        if (e.size == 8) return Double.longBitsToDouble(r.u64(e.body));
        if (e.size == 0) return 0;
        throw new MediaFormatException("浮動小数点の要素の大きさ " + e.size);
    }

    static String string(MediaReader r, Ebml e) throws IOException {
        byte[] b = r.bytes(e.body, e.size, 256, "文字列の要素");
        int n = 0;
        while (n < b.length && b[n] != 0) n++;
        return new String(b, 0, n, java.nio.charset.StandardCharsets.US_ASCII);
    }
}
