package io.github.bulixengine.core.l1_base.text.font.font_file.woff_decoding;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;

/**
 * WOFF2 の変換した {@code glyf}・{@code loca}・{@code hmtx} を TrueType の表に戻す（W3C WOFF2 §5.1〜§5.4。参照実装 google/woff2 の
 * {@code woff2_dec.cc} と同じ手順）。字形は 7 つの流れ（輪郭の数・点の数・点の印・三つ組の座標・合成・外接箱・命令）に分けてあり、
 * 字形ごとに流れから読んで標準の形に組み直す。外接箱の印の無い単純な字形は点から外接箱を求める。
 */
final class Woff2Glyf {

    /** 戻した {@code glyf}・{@code loca} と、{@code hmtx} を戻すための字形ごとの xMin・{@code head} の indexToLocFormat。 */
    record Result(byte[] glyf, byte[] loca, short[] xMins, int indexFormat) {}

    private static final int ARG_1_AND_2_ARE_WORDS = 0x0001, WE_HAVE_A_SCALE = 0x0008, MORE_COMPONENTS = 0x0020,
            WE_HAVE_AN_X_AND_Y_SCALE = 0x0040, WE_HAVE_A_TWO_BY_TWO = 0x0080, WE_HAVE_INSTRUCTIONS = 0x0100;
    private static final int OVERLAP_SIMPLE = 0x40;

    private Woff2Glyf() {}

    /** 読む位置を持つ流れ。外を読むと {@link MalformedFontException}。 */
    static final class Stream {
        final byte[] b;
        int pos;
        final int end;

        Stream(byte[] b, int pos, int end) {
            if (pos < 0 || end > b.length || pos > end) throw new MalformedFontException("woff2: stream out of range");
            this.b = b;
            this.pos = pos;
            this.end = end;
        }

        private void need(int n) {
            if (n > end - pos) throw new MalformedFontException("woff2: stream overrun");
        }

        int u8() {
            need(1);
            return b[pos++] & 0xFF;
        }

        int u16() {
            need(2);
            int v = (b[pos] & 0xFF) << 8 | (b[pos + 1] & 0xFF);
            pos += 2;
            return v;
        }

        int s16() {
            return (short) u16();
        }

        long u32() {
            need(4);
            long v = (b[pos] & 0xFFL) << 24 | (b[pos + 1] & 0xFF) << 16 | (b[pos + 2] & 0xFF) << 8 | (b[pos + 3] & 0xFF);
            pos += 4;
            return v;
        }

        /** 255UInt16（§4.1）。 */
        int u255() {
            int code = u8();
            return switch (code) {
                case 253 -> u16();
                case 255 -> u8() + 253;
                case 254 -> u8() + 253 * 2;
                default -> code;
            };
        }

        /** 次の {@code n} バイトの流れ（この流れは先へ進む）。 */
        Stream sub(long n) {
            if (n < 0 || n > end - pos) throw new MalformedFontException("woff2: substream out of range");
            Stream s = new Stream(b, pos, pos + (int) n);
            pos += (int) n;
            return s;
        }
    }

    /** 伸びるバイト列。 */
    static final class Out {
        byte[] b;
        int n;

        Out(int cap) {
            b = new byte[Math.max(16, cap)];
        }

        void ensure(int more) {
            if (n + (long) more > Woff.MAX_SFNT_BYTES) throw new MalformedFontException("woff2: output too large");
            if (n + more > b.length) b = java.util.Arrays.copyOf(b, Math.max(n + more, b.length * 2));
        }

        void u8(int v) {
            ensure(1);
            b[n++] = (byte) v;
        }

        void u16(int v) {
            ensure(2);
            b[n++] = (byte) (v >>> 8);
            b[n++] = (byte) v;
        }

        void bytes(byte[] src, int at, int len) {
            ensure(len);
            System.arraycopy(src, at, b, n, len);
            n += len;
        }

        void pad4() {
            while ((n & 3) != 0) u8(0);
        }

        byte[] toArray() {
            return java.util.Arrays.copyOf(b, n);
        }
    }

    /** 変換した {@code glyf} の表（{@code data[off..off+len)}）を戻す。{@code locaLength} は目録の loca の元の長さ。 */
    static Result reconstruct(byte[] data, int off, int len, long locaLength) {
        Stream h = new Stream(data, off, off + len);
        h.u16(); // reserved
        int options = h.u16();
        int numGlyphs = h.u16();
        int indexFormat = h.u16();
        if (indexFormat > 1) throw new MalformedFontException("woff2: bad indexFormat");
        long[] sizes = new long[7];
        for (int i = 0; i < 7; i++) sizes[i] = h.u32();
        Stream nContours = h.sub(sizes[0]), nPoints = h.sub(sizes[1]), flags = h.sub(sizes[2]), glyphs = h.sub(sizes[3]),
                composite = h.sub(sizes[4]), bboxAll = h.sub(sizes[5]), instructions = h.sub(sizes[6]);
        Stream overlap = (options & 1) != 0 ? h.sub((numGlyphs + 7) / 8) : null;
        int bitmapLen = 4 * ((numGlyphs + 31) / 32);
        Stream bboxBits = bboxAll.sub(bitmapLen);
        long expectLoca = (long) (numGlyphs + 1) * (indexFormat == 0 ? 2 : 4);
        if (locaLength != expectLoca) throw new MalformedFontException("woff2: loca length mismatch");

        Out glyf = new Out(len * 2);
        Out loca = new Out((int) expectLoca);
        short[] xMins = new short[numGlyphs];
        int[] endPts = new int[16];
        int[] xs = new int[64], ys = new int[64];
        boolean[] on = new boolean[64];
        for (int g = 0; g < numGlyphs; g++) {
            writeLoca(loca, glyf.n, indexFormat);
            boolean hasBox = (bboxBits.b[bboxBits.pos + (g >> 3)] & (0x80 >> (g & 7))) != 0;
            int contours = nContours.s16();
            if (contours == 0) {
                if (hasBox) throw new MalformedFontException("woff2: empty glyph with bbox");
                continue;
            }
            if (contours < 0) {
                if (!hasBox) throw new MalformedFontException("woff2: composite without bbox");
                int start = composite.pos;
                boolean instr = skipComposite(composite);
                glyf.u16(0xFFFF);
                int x0 = bboxAll.s16();
                xMins[g] = (short) x0;
                glyf.u16(x0);
                for (int k = 0; k < 3; k++) glyf.u16(bboxAll.s16());
                glyf.bytes(composite.b, start, composite.pos - start);
                if (instr) {
                    int n = glyphs.u255();
                    glyf.u16(n);
                    Stream ins = instructions.sub(n);
                    glyf.bytes(ins.b, ins.pos, n);
                }
                glyf.pad4();
                continue;
            }
            if (contours > endPts.length) endPts = new int[contours];
            int total = 0;
            for (int c = 0; c < contours; c++) {
                total += nPoints.u255();
                if (total > 0xFFFF) throw new MalformedFontException("woff2: too many points");
                endPts[c] = total - 1;
            }
            if (total > xs.length) {
                xs = new int[total];
                ys = new int[total];
                on = new boolean[total];
            }
            int x = 0, y = 0;
            for (int p = 0; p < total; p++) {
                int flag = flags.u8();
                on[p] = (flag >> 7) == 0;
                flag &= 0x7F;
                int dx, dy;
                if (flag < 10) {
                    dx = 0;
                    dy = sign(flag, ((flag & 14) << 7) + glyphs.u8());
                } else if (flag < 20) {
                    dx = sign(flag, (((flag - 10) & 14) << 7) + glyphs.u8());
                    dy = 0;
                } else if (flag < 84) {
                    int b0 = flag - 20, b1 = glyphs.u8();
                    dx = sign(flag, 1 + (b0 & 0x30) + (b1 >> 4));
                    dy = sign(flag >> 1, 1 + ((b0 & 0x0C) << 2) + (b1 & 0x0F));
                } else if (flag < 120) {
                    int b0 = flag - 84;
                    dx = sign(flag, 1 + ((b0 / 12) << 8) + glyphs.u8());
                    dy = sign(flag >> 1, 1 + (((b0 % 12) >> 2) << 8) + glyphs.u8());
                } else if (flag < 124) {
                    int a = glyphs.u8(), b2 = glyphs.u8(), c = glyphs.u8();
                    dx = sign(flag, (a << 4) + (b2 >> 4));
                    dy = sign(flag >> 1, ((b2 & 0x0F) << 8) + c);
                } else {
                    int a = glyphs.u8(), b2 = glyphs.u8(), c = glyphs.u8(), d = glyphs.u8();
                    dx = sign(flag, (a << 8) + b2);
                    dy = sign(flag >> 1, (c << 8) + d);
                }
                x += dx;
                y += dy;
                xs[p] = x;
                ys[p] = y;
            }
            int instrLen = glyphs.u255();
            int xMin, yMin, xMax, yMax;
            if (hasBox) {
                xMin = bboxAll.s16();
                yMin = bboxAll.s16();
                xMax = bboxAll.s16();
                yMax = bboxAll.s16();
            } else {
                xMin = yMin = Integer.MAX_VALUE;
                xMax = yMax = Integer.MIN_VALUE;
                for (int p = 0; p < total; p++) {
                    xMin = Math.min(xMin, xs[p]);
                    xMax = Math.max(xMax, xs[p]);
                    yMin = Math.min(yMin, ys[p]);
                    yMax = Math.max(yMax, ys[p]);
                }
                if (total == 0) xMin = yMin = xMax = yMax = 0;
            }
            xMins[g] = (short) xMin;
            glyf.u16(contours);
            glyf.u16(xMin);
            glyf.u16(yMin);
            glyf.u16(xMax);
            glyf.u16(yMax);
            for (int c = 0; c < contours; c++) glyf.u16(endPts[c]);
            glyf.u16(instrLen);
            Stream ins = instructions.sub(instrLen);
            glyf.bytes(ins.b, ins.pos, instrLen);
            boolean overlapBit = overlap != null && (overlap.b[overlap.pos + (g >> 3)] & (0x80 >> (g & 7))) != 0;
            writePoints(glyf, xs, ys, on, total, overlapBit);
            glyf.pad4();
        }
        writeLoca(loca, glyf.n, indexFormat);
        return new Result(glyf.toArray(), loca.toArray(), xMins, indexFormat);
    }

    private static int sign(int flag, int v) {
        return (flag & 1) != 0 ? v : -v;
    }

    private static void writeLoca(Out loca, int offset, int format) {
        if (format == 0) {
            if (offset > 0x1FFFE) throw new MalformedFontException("woff2: glyf too large for short loca");
            loca.u16(offset >>> 1);
        } else {
            loca.u16(offset >>> 16);
            loca.u16(offset);
        }
    }

    /** 合成の字形の部品を読み飛ばす。命令があれば true。 */
    private static boolean skipComposite(Stream s) {
        boolean instr = false;
        int flags;
        do {
            flags = s.u16();
            instr |= (flags & WE_HAVE_INSTRUCTIONS) != 0;
            int n = 2 + ((flags & ARG_1_AND_2_ARE_WORDS) != 0 ? 4 : 2);
            if ((flags & WE_HAVE_A_SCALE) != 0) n += 2;
            else if ((flags & WE_HAVE_AN_X_AND_Y_SCALE) != 0) n += 4;
            else if ((flags & WE_HAVE_A_TWO_BY_TWO) != 0) n += 8;
            s.sub(n);
        } while ((flags & MORE_COMPONENTS) != 0);
        return instr;
    }

    /** 点の印と座標を標準の形で書く（差が 0 は省き、255 以内は 1 バイト。繰り返しの印は使わない）。 */
    private static void writePoints(Out out, int[] xs, int[] ys, boolean[] on, int n, boolean overlap) {
        int px = 0, py = 0;
        for (int p = 0; p < n; p++) {
            int dx = xs[p] - px, dy = ys[p] - py;
            int f = on[p] ? 1 : 0;
            if (p == 0 && overlap) f |= OVERLAP_SIMPLE;
            if (dx == 0) f |= 0x10;
            else if (Math.abs(dx) < 256) f |= 0x02 | (dx > 0 ? 0x10 : 0);
            if (dy == 0) f |= 0x20;
            else if (Math.abs(dy) < 256) f |= 0x04 | (dy > 0 ? 0x20 : 0);
            out.u8(f);
            px = xs[p];
            py = ys[p];
        }
        px = 0;
        for (int p = 0; p < n; p++) {
            int dx = xs[p] - px;
            if (dx != 0) {
                if (Math.abs(dx) < 256) out.u8(Math.abs(dx));
                else out.u16(dx);
            }
            px = xs[p];
        }
        py = 0;
        for (int p = 0; p < n; p++) {
            int dy = ys[p] - py;
            if (dy != 0) {
                if (Math.abs(dy) < 256) out.u8(Math.abs(dy));
                else out.u16(dy);
            }
            py = ys[p];
        }
    }

    /** 変換した {@code hmtx}（§5.4）を戻す。 */
    static byte[] reconstructHmtx(byte[] data, int off, int len, int numGlyphs, int numHMetrics, short[] xMins) {
        Stream s = new Stream(data, off, off + len);
        int flags = s.u8();
        boolean noLsb = (flags & 1) != 0, noLeft = (flags & 2) != 0;
        if ((flags & 0xFC) != 0 || !(noLsb || noLeft)) throw new MalformedFontException("woff2: bad hmtx flags");
        if (numHMetrics < 1 || numHMetrics > numGlyphs || xMins == null || xMins.length != numGlyphs) {
            throw new MalformedFontException("woff2: bad hmtx counts");
        }
        int[] adv = new int[numHMetrics];
        for (int i = 0; i < numHMetrics; i++) adv[i] = s.u16();
        Out out = new Out(4 * numHMetrics + 2 * (numGlyphs - numHMetrics));
        int[] lsb = new int[numGlyphs];
        for (int i = 0; i < numHMetrics; i++) lsb[i] = noLsb ? xMins[i] : s.s16();
        for (int i = numHMetrics; i < numGlyphs; i++) lsb[i] = noLeft ? xMins[i] : s.s16();
        for (int i = 0; i < numHMetrics; i++) {
            out.u16(adv[i]);
            out.u16(lsb[i]);
        }
        for (int i = numHMetrics; i < numGlyphs; i++) out.u16(lsb[i]);
        return out.toArray();
    }
}
