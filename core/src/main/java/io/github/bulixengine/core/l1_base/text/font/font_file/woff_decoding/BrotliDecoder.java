package io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;

/**
 * Brotli（RFC 7932）の展開。WOFF2 の表の塊を戻すために使い、出力の大きさは呼び手が知っている（WOFF2 の表の長さの和）ので、ちょうどその大きさの
 * 配列へ書く（窓は出力そのもの）。大きさが合わない・壊れた流れは {@link MalformedFontException}。
 *
 * <p>手順は RFC 7932 §10 のとおり: 流れの頭（窓の大きさ）→ メタブロックごとに頭（長さ・区分の種類と数・文脈の写像・前置符号）→ 命令（挿入と
 * 写しの長さ・字・距離）の繰り返し。距離が窓（と書いた量）を越えると静的な辞書の語（{@link BrotliDictionary}）を引く。</p>
 */
public final class BrotliDecoder {

    private static final int[] INSERT_BASE = {0, 1, 2, 3, 4, 5, 6, 8, 10, 14, 18, 26, 34, 50, 66, 98, 130, 194, 322, 578, 1090, 2114, 6210, 22594};
    private static final int[] INSERT_EXTRA = {0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 12, 14, 24};
    private static final int[] COPY_BASE = {2, 3, 4, 5, 6, 7, 8, 9, 10, 12, 14, 18, 22, 30, 38, 54, 70, 102, 134, 198, 326, 582, 1094, 2118};
    private static final int[] COPY_EXTRA = {0, 0, 0, 0, 0, 0, 0, 0, 1, 1, 2, 2, 3, 3, 4, 4, 5, 5, 6, 7, 8, 9, 10, 24};
    /** 挿入と写しの長さの符号の 64 ずつの区画ごとの、挿入の符号・写しの符号の始まり（§5 の表）。 */
    private static final int[] CELL_INSERT = {0, 0, 0, 0, 8, 8, 0, 16, 8, 16, 16};
    private static final int[] CELL_COPY = {0, 8, 0, 8, 0, 8, 16, 0, 16, 8, 16};
    private static final int[] BLOCK_BASE = {1, 5, 9, 13, 17, 25, 33, 41, 49, 65, 81, 97, 113, 145, 177, 209, 241, 305, 369, 497, 753, 1265,
            2289, 4337, 8433, 16625};
    private static final int[] BLOCK_EXTRA = {2, 2, 2, 2, 3, 3, 3, 3, 4, 4, 4, 4, 5, 5, 5, 5, 6, 6, 7, 8, 9, 10, 11, 12, 13, 24};
    /** 字の文脈の表（§7.1 の Lut0・Lut1・Lut2）。 */
    static final byte[] LUT0 = new byte[256], LUT1 = new byte[256], LUT2 = new byte[256];

    static {
        String l0 = "\0\0\0\0\0\0\0\0\0\4\4\0\0\4\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0\0"
                + "\10\14\20\14\14\24\14\20\30\34\14\14\40\14\44\14\54\54\54\54\54\54\54\54\54\54\40\40\30\50\34\14"
                + "\14\60\64\64\64\60\64\64\64\60\64\64\64\64\64\60\64\64\64\64\64\60\64\64\64\64\64\30\14\34\14\14"
                + "\14\70\74\74\74\70\74\74\74\70\74\74\74\74\74\70\74\74\74\74\74\70\74\74\74\74\74\30\14\34\14\0";
        for (int i = 0; i < 128; i++) LUT0[i] = (byte) l0.charAt(i);
        for (int i = 128; i < 256; i++) LUT0[i] = (byte) ((i & 1) + (i >= 192 ? 2 : 0));
        for (int i = 0; i < 256; i++) {
            int v;
            if (i < 0x20) v = 0;
            else if (i < 0x80) {
                boolean digit = i >= '0' && i <= '9', upper = i >= 'A' && i <= 'Z', lower = i >= 'a' && i <= 'z';
                v = i == 0x20 || i == 0x7F ? 0 : digit || upper ? 2 : lower ? 3 : 1;
                if (i == 0x20) v = 0;
            } else v = i >= 0xE0 ? 2 : 0;
            LUT1[i] = (byte) v;
            LUT2[i] = (byte) (i == 0 ? 0 : i < 16 ? 1 : i < 64 ? 2 : i < 128 ? 3 : i < 192 ? 4 : i < 240 ? 5 : i < 255 ? 6 : 7);
        }
    }

    private final BrotliBits in;
    private final byte[] out;
    private int pos;
    private final int window;
    /** 最近の距離（d0 が最後）。 */
    private int d0 = 4, d1 = 11, d2 = 15, d3 = 16;

    private BrotliDecoder(byte[] src, int off, int len, byte[] out) {
        this.in = new BrotliBits(src, off, len);
        this.out = out;
        this.window = (1 << windowBits()) - 16;
    }

    /** {@code src[off..off+len)} を展開した、ちょうど {@code size} バイトの列。 */
    public static byte[] decode(byte[] src, int off, int len, int size) {
        if (size < 0) throw new MalformedFontException("brotli: bad size");
        byte[] out = new byte[size];
        new BrotliDecoder(src, off, len, out).run();
        return out;
    }

    private int windowBits() {
        if (in.bits(1) == 0) return 16;
        int n = in.bits(3);
        if (n != 0) return 17 + n;
        int m = in.bits(3);
        if (m == 1) throw new MalformedFontException("brotli: bad window");
        return m == 0 ? 17 : 8 + m;
    }

    private void run() {
        boolean last = false;
        while (!last) {
            last = in.bits(1) == 1;
            if (last && in.bits(1) == 1) break;
            int nibbles = in.bits(2);
            if (nibbles == 3) {
                if (in.bits(1) != 0) throw new MalformedFontException("brotli: reserved bit");
                int skipBytes = in.bits(2);
                int skip = 0;
                for (int i = 0; i < skipBytes; i++) {
                    int b = in.bits(8);
                    if (i + 1 == skipBytes && skipBytes > 1 && b == 0) throw new MalformedFontException("brotli: bad metadata length");
                    skip |= b << (8 * i);
                }
                if (skipBytes > 0) skip++;
                in.align();
                in.skipBytes(skip);
                continue;
            }
            nibbles += 4;
            int mlen = 0;
            for (int i = 0; i < nibbles; i++) {
                int nib = in.bits(4);
                if (i + 1 == nibbles && nibbles > 4 && nib == 0) throw new MalformedFontException("brotli: bad meta-block length");
                mlen |= nib << (4 * i);
            }
            mlen++;
            if (mlen > out.length - pos) throw new MalformedFontException("brotli: output too long");
            if (!last && in.bits(1) == 1) {
                in.align();
                in.copyBytes(out, pos, mlen);
                pos += mlen;
                continue;
            }
            metaBlock(mlen);
        }
        in.align();
        in.checkEnd();
        if (pos != out.length) throw new MalformedFontException("brotli: output too short");
    }

    /** 区分（字・命令・距離）ごとの、種類の数・今の種類・前の種類・残りの数と、種類と数の符号。 */
    private static final class Blocks {
        final int types;
        final BrotliPrefix typeCode, countCode;
        int type, prev = 1, left;

        Blocks(BrotliDecoder d) {
            types = d.varLen();
            if (types >= 2) {
                typeCode = BrotliPrefix.read(d.in, types + 2);
                countCode = BrotliPrefix.read(d.in, 26);
                left = d.blockCount(countCode);
            } else {
                typeCode = null;
                countCode = null;
                left = 1 << 24;
            }
        }

        void next(BrotliDecoder d) {
            if (left == 0) {
                int sym = typeCode.read(d.in);
                int t = sym == 0 ? prev : sym == 1 ? (type + 1) % types : sym - 2;
                if (t >= types) throw new MalformedFontException("brotli: bad block type");
                prev = type;
                type = t;
                left = d.blockCount(countCode);
            }
            left--;
        }
    }

    private int blockCount(BrotliPrefix code) {
        int s = code.read(in);
        return BLOCK_BASE[s] + in.bits(BLOCK_EXTRA[s]);
    }

    /** NBLTYPES 型の可変長の数（1〜256。§9.2）。 */
    private int varLen() {
        if (in.bits(1) == 0) return 1;
        int n = in.bits(3);
        return n == 0 ? 2 : (1 << n) + in.bits(n) + 1;
    }

    private void metaBlock(int mlen) {
        Blocks lit = new Blocks(this), cmd = new Blocks(this), dist = new Blocks(this);
        int npostfix = in.bits(2);
        int ndirect = in.bits(4) << npostfix;
        int[] modes = new int[lit.types];
        for (int i = 0; i < lit.types; i++) modes[i] = in.bits(2);
        int litTrees = varLen();
        int[] litMap = contextMap(64 * lit.types, litTrees);
        int distTrees = varLen();
        int[] distMap = contextMap(4 * dist.types, distTrees);
        BrotliPrefix[] litCodes = codes(litTrees, 256);
        BrotliPrefix[] cmdCodes = codes(cmd.types, 704);
        BrotliPrefix[] distCodes = codes(distTrees, 16 + ndirect + (48 << npostfix));
        int end = pos + mlen;
        int postfixMask = (1 << npostfix) - 1;
        while (pos < end) {
            cmd.next(this);
            int c = cmdCodes[cmd.type].read(in);
            int cell = c >>> 6;
            int insCode = CELL_INSERT[cell] + ((c >>> 3) & 7);
            int copyCode = CELL_COPY[cell] + (c & 7);
            int insert = INSERT_BASE[insCode] + in.bits(INSERT_EXTRA[insCode]);
            int copy = COPY_BASE[copyCode] + in.bits(COPY_EXTRA[copyCode]);
            if (insert > end - pos) throw new MalformedFontException("brotli: insert too long");
            for (int i = 0; i < insert; i++) {
                lit.next(this);
                int p1 = pos > 0 ? out[pos - 1] & 0xFF : 0, p2 = pos > 1 ? out[pos - 2] & 0xFF : 0;
                int ctx = switch (modes[lit.type]) {
                    case 0 -> p1 & 0x3F;
                    case 1 -> p1 >>> 2;
                    case 2 -> LUT0[p1] | LUT1[p2];
                    default -> (LUT2[p1] << 3) | LUT2[p2];
                };
                out[pos++] = (byte) litCodes[litMap[64 * lit.type + ctx]].read(in);
            }
            if (pos >= end) break;
            int distance;
            boolean push;
            if (c < 128) {
                distance = d0;
                push = false;
            } else {
                dist.next(this);
                int dcode = distCodes[distMap[4 * dist.type + (copy > 4 ? 3 : copy - 2)]].read(in);
                push = dcode != 0;
                if (dcode < 16) {
                    distance = shortDistance(dcode);
                    if (distance <= 0) throw new MalformedFontException("brotli: bad distance");
                } else if (dcode < 16 + ndirect) {
                    distance = dcode - 15;
                } else {
                    int x = dcode - ndirect - 16;
                    int nbits = 1 + (x >>> (npostfix + 1));
                    int hcode = x >>> npostfix;
                    int lcode = x & postfixMask;
                    long offset = ((2L + (hcode & 1)) << nbits) - 4;
                    long d = ((offset + in.bits(nbits)) << npostfix) + lcode + ndirect + 1;
                    if (d > Integer.MAX_VALUE) throw new MalformedFontException("brotli: bad distance");
                    distance = (int) d;
                }
            }
            int max = Math.min(pos, window);
            if (distance > max) {
                // 静的な辞書の語（距離は最近の距離へ入れない）
                long wordId = (long) distance - max - 1;
                if (copy < 4 || copy > 24 || wordId > Integer.MAX_VALUE) throw new MalformedFontException("brotli: bad dictionary reference");
                if (end - pos < BrotliDictionary.MAX_WORD) {
                    byte[] tmp = new byte[BrotliDictionary.MAX_WORD];
                    int n = BrotliDictionary.write(tmp, 0, copy, (int) wordId);
                    if (n < 0 || n > end - pos) throw new MalformedFontException("brotli: bad dictionary reference");
                    System.arraycopy(tmp, 0, out, pos, n);
                    pos += n;
                } else {
                    int n = BrotliDictionary.write(out, pos, copy, (int) wordId);
                    if (n < 0) throw new MalformedFontException("brotli: bad dictionary reference");
                    pos += n;
                }
                continue;
            }
            if (push) {
                d3 = d2;
                d2 = d1;
                d1 = d0;
                d0 = distance;
            }
            if (copy > end - pos) throw new MalformedFontException("brotli: copy too long");
            int from = pos - distance;
            if (distance >= copy) {
                System.arraycopy(out, from, out, pos, copy);
                pos += copy;
            } else {
                for (int i = 0; i < copy; i++) out[pos++] = out[from + i];
            }
        }
        if (pos != end) throw new MalformedFontException("brotli: meta-block overrun");
    }

    private int shortDistance(int code) {
        return switch (code) {
            case 0 -> d0;
            case 1 -> d1;
            case 2 -> d2;
            case 3 -> d3;
            default -> {
                int base = code < 10 ? d0 : d1;
                int k = code < 10 ? code - 4 : code - 10;
                int delta = (k >>> 1) + 1;
                yield (k & 1) == 0 ? base - delta : base + delta;
            }
        };
    }

    private BrotliPrefix[] codes(int n, int alphabet) {
        BrotliPrefix[] c = new BrotliPrefix[n];
        for (int i = 0; i < n; i++) c[i] = BrotliPrefix.read(in, alphabet);
        return c;
    }

    /** 文脈の写像（§7.3）。木が 1 つなら全部 0。 */
    private int[] contextMap(int size, int trees) {
        int[] map = new int[size];
        if (trees < 2) return map;
        int rlemax = in.bits(1) == 0 ? 0 : in.bits(4) + 1;
        BrotliPrefix code = BrotliPrefix.read(in, trees + rlemax);
        for (int i = 0; i < size; ) {
            int s = code.read(in);
            if (s == 0) {
                map[i++] = 0;
            } else if (s <= rlemax) {
                int reps = (1 << s) + in.bits(s);
                if (i + reps > size) throw new MalformedFontException("brotli: context map overflow");
                i += reps; // 0 のまま
            } else {
                map[i++] = s - rlemax;
            }
        }
        if (in.bits(1) == 1) {
            int[] mtf = new int[256];
            for (int i = 0; i < 256; i++) mtf[i] = i;
            for (int i = 0; i < size; i++) {
                int index = map[i];
                int value = mtf[index];
                map[i] = value;
                System.arraycopy(mtf, 0, mtf, 1, index);
                mtf[0] = value;
            }
        }
        for (int v : map) if (v >= trees) throw new MalformedFontException("brotli: bad context map");
        return map;
    }
}
