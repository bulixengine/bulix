package io.github.bulixengine.core.l1_base.text.font.font_file.font_tables;

import java.util.ArrayList;
import java.util.List;

/**
 * カラー字形の表: {@code CPAL}（パレット 0 の色）・{@code COLR} v0（字形を色ごとに重ねる層）と v1（描き方の木）。
 * 読めない・壊れた部分は無いものとして扱う。
 */
public final class ColorTables {

    /** 描き方の木の入れ子の上限と、1 字の節の数の上限。 */
    static final int MAX_DEPTH = 32;
    static final int MAX_NODES = 4096;

    private final FontData colr;
    private final int[] palette;

    private ColorTables(FontData colr, int[] palette) {
        this.colr = colr;
        this.palette = palette;
    }

    /** {@code COLR} と {@code CPAL} の両方があれば読む。無ければ null。 */
    public static ColorTables read(SfntFace face) {
        FontData colr = face.table("COLR"), cpal = face.table("CPAL");
        if (colr == null || cpal == null) return null;
        try {
            int entries = cpal.u16(2);
            int palettes = cpal.u16(4);
            int records = cpal.u32(8);
            if (palettes == 0 || entries == 0) return null;
            int first = cpal.u16(12);
            int[] pal = new int[entries];
            for (int i = 0; i < entries; i++) {
                int at = records + (first + i) * 4;
                if (!cpal.inRange(at, 4)) break;
                int b = cpal.u8(at), g = cpal.u8(at + 1), r = cpal.u8(at + 2), a = cpal.u8(at + 3);
                pal[i] = (a << 24) | (r << 16) | (g << 8) | b;
            }
            return new ColorTables(colr, pal);
        } catch (MalformedFontException e) {
            return null;
        }
    }

    /** パレット 0 の色の数。 */
    public int paletteSize() {
        return palette.length;
    }

    /** パレット 0 の {@code index} の色（非乗算の ARGB）。範囲の外は不透明の黒。 */
    public int color(int index) {
        return index >= 0 && index < palette.length ? palette[index] : 0xFF000000;
    }

    /** v0 の層: {@code [字形番号, パレットの番号]} の並び。無ければ null。 */
    public int[][] layers(int gid) {
        try {
            int n = colr.u16(2);
            int base = colr.u32(4), layers = colr.u32(8), layerCount = colr.u16(12);
            int lo = 0, hi = n - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int rec = base + mid * 6;
                int g = colr.u16(rec);
                if (g < gid) lo = mid + 1;
                else if (g > gid) hi = mid - 1;
                else {
                    int firstLayer = colr.u16(rec + 2), num = Math.min(colr.u16(rec + 4), 512);
                    List<int[]> out = new ArrayList<>(num);
                    for (int i = 0; i < num && firstLayer + i < layerCount; i++) {
                        int at = layers + (firstLayer + i) * 4;
                        out.add(new int[]{colr.u16(at), colr.u16(at + 2)});
                    }
                    return out.isEmpty() ? null : out.toArray(new int[0][]);
                }
            }
        } catch (MalformedFontException e) {
            return null;
        }
        return null;
    }

    /** v1 の描き方の根。v1 でない・この字形に無ければ null。 */
    public ColrPaint paint(int gid) {
        try {
            if (colr.u16(0) < 1) return null;
            int listAt = colr.u32(14);
            if (listAt == 0) return null;
            int n = colr.u32(listAt);
            int lo = 0, hi = n - 1;
            while (lo <= hi) {
                int mid = (lo + hi) >>> 1;
                int rec = listAt + 4 + mid * 6;
                int g = colr.u16(rec);
                if (g < gid) lo = mid + 1;
                else if (g > gid) hi = mid - 1;
                else return new Parser().paint(listAt + colr.u32(rec + 2), 0);
            }
        } catch (MalformedFontException e) {
            return null;
        }
        return null;
    }

    /** 1 字の木を読む（節の数を数えて打ち切る）。 */
    private final class Parser {
        private int nodes;

        ColrPaint paint(int at, int depth) {
            if (depth > MAX_DEPTH || ++nodes > MAX_NODES) return ColrPaint.NONE;
            int format = colr.u8(at);
            return switch (format) {
                case 1 -> layers(at, depth);
                case 2, 3 -> new ColrPaint.Solid(colr.u16(at + 1), colr.f2dot14(at + 3));
                case 4, 5 -> new ColrPaint.LinearGradient(colorLine(at + colr.u24(at + 1), format == 5),
                        colr.s16(at + 4), colr.s16(at + 6), colr.s16(at + 8), colr.s16(at + 10), colr.s16(at + 12), colr.s16(at + 14));
                case 6, 7 -> new ColrPaint.RadialGradient(colorLine(at + colr.u24(at + 1), format == 7),
                        colr.s16(at + 4), colr.s16(at + 6), colr.u16(at + 8), colr.s16(at + 10), colr.s16(at + 12), colr.u16(at + 14));
                case 8, 9 -> new ColrPaint.SweepGradient(colorLine(at + colr.u24(at + 1), format == 9),
                        colr.s16(at + 4), colr.s16(at + 6), colr.f2dot14(at + 8), colr.f2dot14(at + 10));
                case 10 -> new ColrPaint.Glyph(colr.u16(at + 4), child(at, depth));
                case 11 -> new ColrPaint.ColrGlyph(colr.u16(at + 1));
                case 12, 13 -> {
                    int t = at + colr.u24(at + 4);
                    yield new ColrPaint.Transform(colr.fixed(t), colr.fixed(t + 4), colr.fixed(t + 8), colr.fixed(t + 12),
                            colr.fixed(t + 16), colr.fixed(t + 20), child(at, depth));
                }
                case 14, 15 -> new ColrPaint.Transform(1, 0, 0, 1, colr.s16(at + 4), colr.s16(at + 6), child(at, depth));
                case 16, 17 -> scale(colr.f2dot14(at + 4), colr.f2dot14(at + 6), 0, 0, child(at, depth));
                case 18, 19 -> scale(colr.f2dot14(at + 4), colr.f2dot14(at + 6), colr.s16(at + 8), colr.s16(at + 10), child(at, depth));
                case 20, 21 -> scale(colr.f2dot14(at + 4), colr.f2dot14(at + 4), 0, 0, child(at, depth));
                case 22, 23 -> scale(colr.f2dot14(at + 4), colr.f2dot14(at + 4), colr.s16(at + 6), colr.s16(at + 8), child(at, depth));
                case 24, 25 -> rotate(colr.f2dot14(at + 4), 0, 0, child(at, depth));
                case 26, 27 -> rotate(colr.f2dot14(at + 4), colr.s16(at + 6), colr.s16(at + 8), child(at, depth));
                case 28, 29 -> skew(colr.f2dot14(at + 4), colr.f2dot14(at + 6), 0, 0, child(at, depth));
                case 30, 31 -> skew(colr.f2dot14(at + 4), colr.f2dot14(at + 6), colr.s16(at + 8), colr.s16(at + 10), child(at, depth));
                case 32 -> new ColrPaint.Composite(paint(at + colr.u24(at + 1), depth + 1), colr.u8(at + 4),
                        paint(at + colr.u24(at + 5), depth + 1));
                default -> ColrPaint.NONE;
            };
        }

        private ColrPaint child(int at, int depth) {
            return paint(at + colr.u24(at + 1), depth + 1);
        }

        private ColrPaint layers(int at, int depth) {
            int num = colr.u8(at + 1);
            int first = colr.u32(at + 2);
            int listAt = colr.u32(18);
            if (listAt == 0) return ColrPaint.NONE;
            int total = colr.u32(listAt);
            List<ColrPaint> out = new ArrayList<>(num);
            for (int i = 0; i < num && first + i < total; i++) {
                out.add(paint(listAt + colr.u32(listAt + 4 + (first + i) * 4), depth + 1));
            }
            return new ColrPaint.Layers(out);
        }

        private ColrPaint.ColorLine colorLine(int at, boolean var) {
            int extend = colr.u8(at);
            int n = Math.min(colr.u16(at + 1), 256);
            int size = var ? 10 : 6;
            List<ColrPaint.Stop> stops = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                int s = at + 3 + i * size;
                stops.add(new ColrPaint.Stop(colr.f2dot14(s), colr.u16(s + 2), colr.f2dot14(s + 4)));
            }
            return new ColrPaint.ColorLine(extend, stops);
        }
    }

    private static ColrPaint scale(double sx, double sy, double cx, double cy, ColrPaint p) {
        return new ColrPaint.Transform(sx, 0, 0, sy, cx - sx * cx, cy - sy * cy, p);
    }

    private static ColrPaint rotate(double halfTurns, double cx, double cy, ColrPaint p) {
        double a = halfTurns * Math.PI, c = Math.cos(a), s = Math.sin(a);
        return new ColrPaint.Transform(c, s, -s, c, cx - c * cx + s * cy, cy - s * cx - c * cy, p);
    }

    /** y が上向きで {@code x' = x + tan(xa)·y}、{@code y' = y − tan(ya)·x}。 */
    private static ColrPaint skew(double xHalfTurns, double yHalfTurns, double cx, double cy, ColrPaint p) {
        double kx = Math.tan(xHalfTurns * Math.PI), ky = Math.tan(yHalfTurns * Math.PI);
        return new ColrPaint.Transform(1, -ky, kx, 1, -kx * cy, ky * cx, p);
    }
}
