package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;

/**
 * CFF（版 1）の表: 字形の命令の索引・大域と局所の下請け・CID 書体の FD の選び方・{@code FontMatrix}・
 * {@code seac} のための文字集合。字形の輪郭は {@link Type2Charstring} が解く。CFF2 は持たない。
 */
public final class CffFont {

    /** INDEX の 1 つ（項目の位置の表と中身の始まり）。 */
    record Index(FontData data, int count, int offSize, int offsetsAt, int dataAt) {
        static final Index EMPTY = new Index(null, 0, 1, 0, 0);

        static Index at(FontData d, int at) {
            int count = d.u16(at);
            if (count == 0) return new Index(d, 0, 1, at + 2, at + 2);
            int offSize = d.u8(at + 2);
            if (offSize < 1 || offSize > 4) throw new MalformedFontException("bad CFF offSize");
            int offsetsAt = at + 3;
            int dataAt = offsetsAt + (count + 1) * offSize - 1;
            return new Index(d, count, offSize, offsetsAt, dataAt);
        }

        int end() {
            return count == 0 ? offsetsAt : dataAt + offset(count);
        }

        private int offset(int i) {
            int at = offsetsAt + i * offSize, v = 0;
            for (int k = 0; k < offSize; k++) v = (v << 8) | data.u8(at + k);
            if (v < 1) throw new MalformedFontException("bad CFF offset");
            return v;
        }

        /** {@code i} 番目の中身。範囲の外なら null。 */
        FontData item(int i) {
            if (i < 0 || i >= count) return null;
            int s = offset(i), e = offset(i + 1);
            if (e < s) throw new MalformedFontException("bad CFF index");
            return data.slice(dataAt + s, e - s);
        }
    }

    final Index charStrings;
    final Index globalSubrs;
    /** FD ごとの局所の下請け（CID でなければ 1 つ）。 */
    final Index[] localSubrs;
    private final FontData fdSelect;
    private final int numGlyphs;
    /** {@code FontMatrix} × 設計単位。単位行列なら null。 */
    final double[] matrix;
    /** 字形番号 → SID（{@code seac} の標準符号化の字を探す）。CID 書体では null。 */
    private final int[] charsetSids;

    public CffFont(FontData cff, int unitsPerEm) {
        int hdrSize = cff.u8(2);
        Index names = Index.at(cff, hdrSize);
        Index topDicts = Index.at(cff, names.end());
        Index strings = Index.at(cff, topDicts.end());
        globalSubrs = Index.at(cff, strings.end());
        FontData top = topDicts.item(0);
        if (top == null) throw new MalformedFontException("no CFF top dict");
        Dict td = Dict.parse(top);
        int csAt = (int) td.num(17, 0, -1);
        if (csAt <= 0) throw new MalformedFontException("no CharStrings");
        charStrings = Index.at(cff, csAt);
        numGlyphs = charStrings.count();
        double[] fm = td.has(1207) ? td.array(1207) : null;
        matrix = fontMatrix(fm, unitsPerEm);
        boolean cid = td.has(1230);
        if (cid) {
            Index fdArray = Index.at(cff, (int) td.num(1236, 0, 0));
            localSubrs = new Index[Math.min(fdArray.count(), 256)];
            for (int i = 0; i < localSubrs.length; i++) localSubrs[i] = privateSubrs(cff, Dict.parse(fdArray.item(i)));
            int fdsAt = (int) td.num(1237, 0, 0);
            fdSelect = fdsAt > 0 ? cff.sliceFrom(fdsAt) : null;
            charsetSids = null;
        } else {
            localSubrs = new Index[]{privateSubrs(cff, td)};
            fdSelect = null;
            charsetSids = charset(cff, (int) td.num(15, 0, 0));
        }
    }

    private static double[] fontMatrix(double[] fm, int upem) {
        if (fm == null || fm.length < 6 || upem <= 0) return null;
        double[] m = new double[6];
        for (int i = 0; i < 6; i++) m[i] = fm[i] * (i < 4 ? upem : 1);
        boolean identity = Math.abs(m[0] - 1) < 1e-6 && Math.abs(m[1]) < 1e-6 && Math.abs(m[2]) < 1e-6
                && Math.abs(m[3] - 1) < 1e-6 && Math.abs(m[4]) < 1e-6 && Math.abs(m[5]) < 1e-6;
        return identity ? null : m;
    }

    private static Index privateSubrs(FontData cff, Dict dict) {
        if (!dict.has(18)) return Index.EMPTY;
        double[] p = dict.array(18);
        if (p.length < 2) return Index.EMPTY;
        int size = (int) p[0], at = (int) p[1];
        if (size <= 0 || !cff.inRange(at, size)) return Index.EMPTY;
        Dict priv = Dict.parse(cff.slice(at, size));
        int subrs = (int) priv.num(19, 0, 0);
        return subrs > 0 ? Index.at(cff, at + subrs) : Index.EMPTY;
    }

    private int[] charset(FontData cff, int at) {
        int[] sids = new int[numGlyphs];
        if (at <= 2) {
            if (at == 0) for (int g = 0; g < numGlyphs; g++) sids[g] = g; // ISOAdobe: 字形番号 = SID
            return at == 0 ? sids : null;
        }
        int fmt = cff.u8(at);
        int p = at + 1;
        int g = 1;
        if (fmt == 0) {
            for (; g < numGlyphs; g++, p += 2) sids[g] = cff.u16(p);
        } else if (fmt == 1 || fmt == 2) {
            while (g < numGlyphs) {
                int first = cff.u16(p);
                int left = fmt == 1 ? cff.u8(p + 2) : cff.u16(p + 2);
                p += fmt == 1 ? 3 : 4;
                for (int k = 0; k <= left && g < numGlyphs; k++) sids[g++] = first + k;
            }
        } else {
            return null;
        }
        return sids;
    }

    public int numGlyphs() {
        return numGlyphs;
    }

    /** {@code gid} の局所の下請け（CID は FD の選び方で選ぶ）。 */
    Index localSubrs(int gid) {
        if (fdSelect == null) return localSubrs.length > 0 ? localSubrs[0] : Index.EMPTY;
        int fd = fdIndex(gid);
        return fd >= 0 && fd < localSubrs.length ? localSubrs[fd] : Index.EMPTY;
    }

    private int fdIndex(int gid) {
        int fmt = fdSelect.u8(0);
        if (fmt == 0) return fdSelect.u8(1 + gid);
        if (fmt == 3) {
            int n = fdSelect.u16(1);
            int lo = 0, hi = n - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int first = fdSelect.u16(3 + mid * 3);
                int next = fdSelect.u16(3 + (mid + 1) * 3);
                if (gid < first) hi = mid - 1;
                else if (gid >= next) lo = mid + 1;
                else return fdSelect.u8(5 + mid * 3);
            }
        }
        return -1;
    }

    /** 標準符号化の {@code code} の字の字形番号（{@code seac}）。無ければ -1。 */
    int standardGlyph(int code) {
        if (charsetSids == null || code < 0 || code > 255) return -1;
        int sid = STANDARD_ENCODING_SID[code];
        if (sid == 0) return -1;
        for (int g = 0; g < charsetSids.length; g++) if (charsetSids[g] == sid) return g;
        return -1;
    }

    /** Adobe の標準符号化: 文字の番号 → SID。 */
    private static final int[] STANDARD_ENCODING_SID = standardEncoding();

    private static int[] standardEncoding() {
        int[] t = new int[256];
        for (int c = 32; c <= 126; c++) t[c] = c - 31;
        int[] hi = {161, 96, 162, 97, 163, 98, 164, 99, 165, 100, 166, 101, 167, 102, 168, 103, 169, 104, 170, 105,
                171, 106, 172, 107, 173, 108, 174, 109, 175, 110, 177, 111, 178, 112, 179, 113, 180, 114, 182, 115,
                183, 116, 184, 117, 185, 118, 186, 119, 187, 120, 188, 121, 189, 122, 191, 123, 193, 124, 194, 125,
                195, 126, 196, 127, 197, 128, 198, 129, 199, 130, 200, 131, 202, 132, 203, 133, 205, 134, 206, 135,
                207, 136, 208, 137, 225, 138, 227, 139, 232, 140, 233, 141, 234, 142, 235, 143, 241, 144, 245, 145,
                248, 146, 249, 147, 250, 148, 251, 149};
        for (int i = 0; i < hi.length; i += 2) t[hi[i]] = hi[i + 1];
        return t;
    }

    /** DICT（演算子 → 数の列）。 */
    static final class Dict {
        private final java.util.Map<Integer, double[]> entries = new java.util.HashMap<>();

        static Dict parse(FontData d) {
            Dict out = new Dict();
            if (d == null) return out;
            double[] stack = new double[48];
            int sp = 0;
            int p = 0, n = d.length();
            while (p < n) {
                int b0 = d.u8(p++);
                if (b0 <= 21) {
                    int op = b0;
                    if (b0 == 12) op = 1200 + d.u8(p++);
                    out.entries.put(op, java.util.Arrays.copyOf(stack, sp));
                    sp = 0;
                    continue;
                }
                double v;
                if (b0 == 28) {
                    v = d.s16(p);
                    p += 2;
                } else if (b0 == 29) {
                    v = d.s32(p);
                    p += 4;
                } else if (b0 == 30) {
                    StringBuilder sb = new StringBuilder();
                    boolean done = false;
                    while (!done) {
                        int b = d.u8(p++);
                        for (int nib : new int[]{b >> 4, b & 0xF}) {
                            if (nib <= 9) sb.append((char) ('0' + nib));
                            else if (nib == 0xA) sb.append('.');
                            else if (nib == 0xB) sb.append('E');
                            else if (nib == 0xC) sb.append("E-");
                            else if (nib == 0xE) sb.append('-');
                            else if (nib == 0xF) {
                                done = true;
                                break;
                            }
                        }
                        if (sb.length() > 64) throw new MalformedFontException("bad CFF real");
                    }
                    try {
                        v = Double.parseDouble(sb.toString());
                    } catch (NumberFormatException e) {
                        v = 0;
                    }
                } else if (b0 >= 32 && b0 <= 246) {
                    v = b0 - 139;
                } else if (b0 >= 247 && b0 <= 250) {
                    v = (b0 - 247) * 256 + d.u8(p++) + 108;
                } else if (b0 >= 251 && b0 <= 254) {
                    v = -(b0 - 251) * 256 - d.u8(p++) - 108;
                } else {
                    throw new MalformedFontException("bad CFF dict byte " + b0);
                }
                if (sp < stack.length) stack[sp++] = v;
            }
            return out;
        }

        boolean has(int op) {
            return entries.containsKey(op);
        }

        double[] array(int op) {
            double[] v = entries.get(op);
            return v == null ? new double[0] : v;
        }

        double num(int op, int i, double fallback) {
            double[] v = entries.get(op);
            return v == null || i >= v.length ? fallback : v[i];
        }
    }
}
