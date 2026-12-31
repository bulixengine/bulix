package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.HorizontalMetrics;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;

/**
 * TrueType の輪郭（{@code glyf}・{@code loca}）。単純な字形と合成字形（入れ子 {@value #MAX_DEPTH} 段まで）を読み、
 * 可変書体なら {@code gvar} の変化量を点と部品の位置に足す。座標は設計単位・y が上向き。
 * 命令（ヒンティング）は読まない。
 */
public final class GlyfReader {

    static final int MAX_DEPTH = 16;

    private static final int OVERLAP_SIMPLE = 0x40, OVERLAP_COMPOUND = 0x0400;
    private static final int ON_CURVE = 0x01, X_SHORT = 0x02, Y_SHORT = 0x04, REPEAT = 0x08, X_SAME = 0x10, Y_SAME = 0x20;
    private static final int ARG_WORDS = 0x0001, ARGS_XY = 0x0002, HAVE_SCALE = 0x0008, MORE = 0x0020,
            HAVE_XY_SCALE = 0x0040, HAVE_2X2 = 0x0080, USE_MY_METRICS = 0x0200, SCALED_OFFSET = 0x0800, UNSCALED_OFFSET = 0x1000;

    private final FontData glyf, loca;
    private final boolean longLoca;
    private final int numGlyphs;
    private final HorizontalMetrics hmtx;
    private final GlyphVariations gvar;

    public GlyfReader(FontData glyf, FontData loca, int indexToLocFormat, int numGlyphs, HorizontalMetrics hmtx, GlyphVariations gvar) {
        this.glyf = glyf;
        this.loca = loca;
        this.longLoca = indexToLocFormat != 0;
        this.numGlyphs = Math.min(numGlyphs, (loca.length() / (longLoca ? 4 : 2)) - 1);
        this.hmtx = hmtx;
        this.gvar = gvar;
    }

    /** 読んだ字形: 輪郭と、変化量を足した送り幅（設計単位）。 */
    public record Loaded(GlyphOutline outline, float advance) {}

    public Loaded load(int gid) {
        return load(gid, 0, new int[]{0});
    }

    private Loaded load(int gid, int depth, int[] budget) {
        if (depth > MAX_DEPTH) throw new MalformedFontException("composite glyph too deep");
        if (++budget[0] > 4096) throw new MalformedFontException("too many components");
        GlyphOutline out = new GlyphOutline();
        int advance = hmtx.advance(gid);
        int lsb = hmtx.leftSideBearing(gid);
        if (gid < 0 || gid >= numGlyphs) return new Loaded(out, advance);
        int start = locaAt(gid), end = locaAt(gid + 1);
        if (end <= start || end - start < 10) {
            return new Loaded(out, varyEmpty(gid, advance, lsb));
        }
        FontData g = glyf.slice(start, end - start);
        int contours = g.s16(0);
        int xMin = g.s16(2);
        if (contours >= 0) return simple(gid, g, contours, xMin, advance, lsb, out);
        return composite(gid, g, xMin, advance, lsb, depth, budget, out);
    }

    private int locaAt(int gid) {
        int v = longLoca ? loca.u32(gid * 4) : loca.u16(gid * 2) * 2;
        if (v > glyf.length()) throw new MalformedFontException("loca out of glyf");
        return v;
    }

    private float varyEmpty(int gid, int advance, int lsb) {
        if (gvar == null) return advance;
        float[] dx = new float[4], dy = new float[4];
        gvar.apply(gid, 4, null, null, null, 0, dx, dy);
        return advance + dx[1] - dx[0];
    }

    private Loaded simple(int gid, FontData g, int contours, int xMin, int advance, int lsb, GlyphOutline out) {
        int[] ends = new int[contours];
        int n = 0;
        for (int c = 0; c < contours; c++) {
            ends[c] = g.u16(10 + c * 2);
            if (c > 0 && ends[c] < ends[c - 1]) throw new MalformedFontException("contour ends not increasing");
            n = ends[c] + 1;
        }
        int insLen = g.u16(10 + contours * 2);
        int p = 12 + contours * 2 + insLen;
        if (n > g.length()) throw new MalformedFontException("too many points");
        byte[] flags = new byte[n];
        for (int i = 0; i < n; ) {
            int f = g.u8(p++);
            flags[i++] = (byte) f;
            if ((f & REPEAT) != 0) {
                int r = g.u8(p++);
                for (int k = 0; k < r && i < n; k++) flags[i++] = (byte) f;
            }
        }
        float[] xs = new float[n + 4], ys = new float[n + 4];
        int v = 0;
        for (int i = 0; i < n; i++) {
            int f = flags[i];
            if ((f & X_SHORT) != 0) {
                int d = g.u8(p++);
                v += (f & X_SAME) != 0 ? d : -d;
            } else if ((f & X_SAME) == 0) {
                v += g.s16(p);
                p += 2;
            }
            xs[i] = v;
        }
        v = 0;
        for (int i = 0; i < n; i++) {
            int f = flags[i];
            if ((f & Y_SHORT) != 0) {
                int d = g.u8(p++);
                v += (f & Y_SAME) != 0 ? d : -d;
            } else if ((f & Y_SAME) == 0) {
                v += g.s16(p);
                p += 2;
            }
            ys[i] = v;
        }
        xs[n] = xMin - lsb;
        xs[n + 1] = xs[n] + advance;
        float adv = advance;
        if (gvar != null) {
            float[] dx = new float[n + 4], dy = new float[n + 4];
            if (gvar.apply(gid, n + 4, xs, ys, ends, contours, dx, dy)) {
                for (int i = 0; i < n + 4; i++) {
                    xs[i] += dx[i];
                    ys[i] += dy[i];
                }
                adv = xs[n + 1] - xs[n];
            }
        }
        if (n > 0 && (flags[0] & OVERLAP_SIMPLE) != 0) out.overlap = true;
        int first = 0;
        for (int c = 0; c < contours; c++) {
            for (int i = first; i <= ends[c]; i++) out.addPoint(xs[i], ys[i], (flags[i] & ON_CURVE) != 0 ? GlyphOutline.ON : GlyphOutline.QUAD);
            out.endContour();
            first = ends[c] + 1;
        }
        return new Loaded(out, adv);
    }

    private Loaded composite(int gid, FontData g, int xMin, int advance, int lsb, int depth, int[] budget, GlyphOutline out) {
        // 部品を先に数える（gvar は部品ごとの位置を 1 点として変える）
        int count = 0;
        int p = 10;
        int flags;
        do {
            flags = g.u16(p);
            p += 4 + ((flags & ARG_WORDS) != 0 ? 4 : 2);
            if ((flags & HAVE_SCALE) != 0) p += 2;
            else if ((flags & HAVE_XY_SCALE) != 0) p += 4;
            else if ((flags & HAVE_2X2) != 0) p += 8;
            if (++count > 1024) throw new MalformedFontException("too many components");
        } while ((flags & MORE) != 0);
        float[] dx = new float[count + 4], dy = new float[count + 4];
        boolean varied = gvar != null && gvar.apply(gid, count + 4, null, null, null, 0, dx, dy);
        float adv = varied ? advance + dx[count + 1] - dx[count] : advance;
        p = 10;
        for (int k = 0; k < count; k++) {
            flags = g.u16(p);
            int child = g.u16(p + 2);
            p += 4;
            int a1, a2;
            if ((flags & ARG_WORDS) != 0) {
                a1 = (flags & ARGS_XY) != 0 ? g.s16(p) : g.u16(p);
                a2 = (flags & ARGS_XY) != 0 ? g.s16(p + 2) : g.u16(p + 2);
                p += 4;
            } else {
                a1 = (flags & ARGS_XY) != 0 ? g.s8(p) : g.u8(p);
                a2 = (flags & ARGS_XY) != 0 ? g.s8(p + 1) : g.u8(p + 1);
                p += 2;
            }
            double xx = 1, xy = 0, yx = 0, yy = 1;
            if ((flags & HAVE_SCALE) != 0) {
                xx = yy = g.f2dot14(p);
                p += 2;
            } else if ((flags & HAVE_XY_SCALE) != 0) {
                xx = g.f2dot14(p);
                yy = g.f2dot14(p + 2);
                p += 4;
            } else if ((flags & HAVE_2X2) != 0) {
                xx = g.f2dot14(p);
                yx = g.f2dot14(p + 2);
                xy = g.f2dot14(p + 4);
                yy = g.f2dot14(p + 6);
                p += 8;
            }
            Loaded sub = load(child, depth + 1, budget);
            GlyphOutline part = sub.outline().transformed(xx, yx, xy, yy, 0, 0);
            double ox, oy;
            if ((flags & ARGS_XY) != 0) {
                ox = a1 + dx[k];
                oy = a2 + dy[k];
                if ((flags & SCALED_OFFSET) != 0 && (flags & UNSCALED_OFFSET) == 0) {
                    double tx = xx * ox + xy * oy, ty = yx * ox + yy * oy;
                    ox = tx;
                    oy = ty;
                }
            } else {
                if (a1 >= out.points || a2 >= part.points) throw new MalformedFontException("bad anchor point");
                ox = out.x[a1] - part.x[a2];
                oy = out.y[a1] - part.y[a2];
            }
            if (ox != 0 || oy != 0) part = part.transformed(1, 0, 0, 1, ox, oy);
            out.append(part);
            if ((flags & OVERLAP_COMPOUND) != 0) out.overlap = true;
            if ((flags & USE_MY_METRICS) != 0) adv = sub.advance();
        }
        return new Loaded(out, adv);
    }
}
