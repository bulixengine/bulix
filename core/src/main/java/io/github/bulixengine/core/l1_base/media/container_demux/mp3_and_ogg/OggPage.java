package io.github.bulixengine.core.l1_base.media.container_demux.mp3_and_ogg;

import io.github.bulixengine.core.l1_base.media.container_demux.byte_source.MediaReader;
import java.io.EOFException;
import java.io.IOException;

/**
 * Ogg の 1 ページ（{@code OggS}・27 バイトの見出し・区切りの表・本体）を読む使い回しの入れ物（計画書 §3.8 BX-216 ②）。CRC を確かめ、
 * 合わないページは読めなかったことにする（壊れた所から同期し直す。ffmpeg は既定で確かめないので、壊れていないファイルの出力は同じ）。
 */
final class OggPage {
    static final int HEADER = 27, MAX_PAGE = HEADER + 255 + 255 * 255;
    static final int CONTINUED = 1, BOS = 2, EOS = 4;
    /** 読めた・ページでない（印が無い・CRC が合わない）・入力の終わり。 */
    static final int OK = 0, NOT_A_PAGE = 1, END = 2;


    private static int[] crcTable() {
        int[] t = new int[256];
        for (int i = 0; i < 256; i++) {
            int c = i << 24;
            for (int k = 0; k < 8; k++) c = (c & 0x80000000) != 0 ? c << 1 ^ 0x04C11DB7 : c << 1;
            t[i] = c;
        }
        return t;
    }

    /** CRC-32 の表（読み手ごとに持つ。プロセス共有の static を足さない）。 */
    private final int[] crcTable = crcTable();
    final byte[] buf = new byte[MAX_PAGE];
    final int[] lacing = new int[255];
    int flags, serial, segments, bodyOffset, bodySize;
    long granule, sequence, start, end;

    /** {@code p} のページを読む。 */
    int read(MediaReader r, long p) throws IOException {
        if (!r.has(p + HEADER - 1)) return END;
        try {
            r.readFully(p, buf, 0, HEADER);
        } catch (EOFException e) {
            return END;
        }
        if (buf[0] != 'O' || buf[1] != 'g' || buf[2] != 'g' || buf[3] != 'S' || buf[4] != 0) return NOT_A_PAGE;
        segments = buf[26] & 0xFF;
        int body = 0;
        try {
            r.readFully(p + HEADER, buf, HEADER, segments);
            for (int i = 0; i < segments; i++) body += lacing[i] = buf[HEADER + i] & 0xFF;
            r.readFully(p + HEADER + segments, buf, HEADER + segments, body);
        } catch (EOFException e) {
            return END;
        }
        int size = HEADER + segments + body;
        int stored = le32(buf, 22);
        int crc = 0;
        for (int i = 0; i < size; i++) crc = crc << 8 ^ crcTable[(crc >>> 24 ^ (i >= 22 && i < 26 ? 0 : buf[i] & 0xFF)) & 0xFF];
        if (crc != stored) return NOT_A_PAGE;
        flags = buf[5] & 0xFF;
        granule = (le32(buf, 6) & 0xFFFFFFFFL) | (long) le32(buf, 10) << 32;
        serial = le32(buf, 14);
        sequence = le32(buf, 18) & 0xFFFFFFFFL;
        bodyOffset = HEADER + segments;
        bodySize = body;
        start = p;
        end = p + size;
        return OK;
    }

    /** {@code from} から {@code limit} バイトの内で、次に読めるページの位置（このページに読み込む）。無ければ -1。 */
    long sync(MediaReader r, long from, long limit) throws IOException {
        for (long p = from, stop = from + limit; p < stop && r.has(p + 3); p++) {
            if (r.u8(p) != 'O' || r.u8(p + 1) != 'g' || r.u8(p + 2) != 'g' || r.u8(p + 3) != 'S') continue;
            int s = read(r, p);
            if (s == OK) return p;
            if (s == END) return -1;
        }
        return -1;
    }

    static int le32(byte[] b, int o) {
        return b[o] & 0xFF | (b[o + 1] & 0xFF) << 8 | (b[o + 2] & 0xFF) << 16 | (b[o + 3] & 0xFF) << 24;
    }
}
