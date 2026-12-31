package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.FontData;
import io.github.bulixengine.core.l1_base.text.font.font_file.font_tables.MalformedFontException;

/**
 * {@code gvar}: 決めた座標での字形の点の変化量。点の番号の列が明示された組は、触れられなかった点を
 * 輪郭ごとに補う（IUP）。変化量は点ごとに足し合わせてから整数に丸める（FreeType と同じ）。
 */
public final class GlyphVariations {

    private static final int SHARED_POINT_NUMBERS = 0x8000;
    private static final int EMBEDDED_PEAK = 0x8000;
    private static final int INTERMEDIATE_REGION = 0x4000;
    private static final int PRIVATE_POINT_NUMBERS = 0x2000;

    private final FontData gvar;
    private final float[] coords;
    private final int axisCount;
    private final int sharedTuples;
    private final int glyphCount;
    private final boolean longOffsets;
    private final int dataArray;

    public GlyphVariations(FontData gvar, float[] coords) {
        this.gvar = gvar;
        this.coords = coords;
        this.axisCount = gvar.u16(4);
        this.sharedTuples = gvar.u32(8);
        this.glyphCount = gvar.u16(12);
        this.longOffsets = (gvar.u16(14) & 1) != 0;
        this.dataArray = gvar.u32(16);
    }

    /**
     * {@code gid} の {@code n} 点（幻の点 4 つを含む）の変化量を {@code dx}・{@code dy} に足す。
     * {@code ox}・{@code oy}・{@code ends}（輪郭の最後の点。幻の点は含めない）は IUP に使う元の座標。
     * 変化量が無ければ false。
     */
    boolean apply(int gid, int n, float[] ox, float[] oy, int[] ends, int contours, float[] dx, float[] dy) {
        if (gid >= glyphCount) return false;
        int start = offset(gid), end = offset(gid + 1);
        if (end <= start) return false;
        FontData d = gvar.slice(dataArray + start, end - start);
        int countField = d.u16(0);
        int tupleCount = countField & 0x0FFF;
        int serialized = d.u16(2);
        int header = 4;
        int dataPos = serialized;
        int[] shared = null;
        if ((countField & SHARED_POINT_NUMBERS) != 0) {
            int[] pos = {dataPos};
            shared = readPoints(d, pos, n);
            dataPos = pos[0];
        }
        float[] tx = new float[n], ty = new float[n];
        boolean any = false;
        for (int t = 0; t < tupleCount; t++) {
            int size = d.u16(header);
            int index = d.u16(header + 2);
            int h = header + 4;
            float[] peak = new float[axisCount];
            if ((index & EMBEDDED_PEAK) != 0) {
                for (int a = 0; a < axisCount; a++) peak[a] = d.f2dot14(h + a * 2);
                h += axisCount * 2;
            } else {
                int at = sharedTuples + (index & 0x0FFF) * axisCount * 2;
                for (int a = 0; a < axisCount; a++) peak[a] = gvar.f2dot14(at + a * 2);
            }
            float[] lo = null, hi = null;
            if ((index & INTERMEDIATE_REGION) != 0) {
                lo = new float[axisCount];
                hi = new float[axisCount];
                for (int a = 0; a < axisCount; a++) lo[a] = d.f2dot14(h + a * 2);
                h += axisCount * 2;
                for (int a = 0; a < axisCount; a++) hi[a] = d.f2dot14(h + a * 2);
                h += axisCount * 2;
            }
            header = h;
            float scalar = scalar(peak, lo, hi);
            int tupleData = dataPos;
            dataPos += size;
            if (scalar == 0f) continue;
            int[] pos = {tupleData};
            int[] points = (index & PRIVATE_POINT_NUMBERS) != 0 ? readPoints(d, pos, n) : shared;
            int count = points == null ? n : points.length;
            int[] xs = readDeltas(d, pos, count);
            int[] ys = readDeltas(d, pos, count);
            if (points == null) {
                for (int i = 0; i < n; i++) {
                    tx[i] += xs[i] * scalar;
                    ty[i] += ys[i] * scalar;
                }
            } else {
                float[] px = new float[n], py = new float[n];
                boolean[] touched = new boolean[n];
                for (int i = 0; i < count; i++) {
                    int p = points[i];
                    if (p < 0 || p >= n) continue;
                    px[p] += xs[i];
                    py[p] += ys[i];
                    touched[p] = true;
                }
                if (ox != null) interpolateUntouched(ox, oy, ends, contours, touched, px, py);
                for (int i = 0; i < n; i++) {
                    tx[i] += px[i] * scalar;
                    ty[i] += py[i] * scalar;
                }
            }
            any = true;
        }
        if (!any) return false;
        for (int i = 0; i < n; i++) {
            dx[i] += Math.round(tx[i]);
            dy[i] += Math.round(ty[i]);
        }
        return true;
    }

    private int offset(int gid) {
        return longOffsets ? gvar.u32(20 + gid * 4) : gvar.u16(20 + gid * 2) * 2;
    }

    private float scalar(float[] peak, float[] lo, float[] hi) {
        float s = 1f;
        for (int a = 0; a < axisCount; a++) {
            float p = peak[a];
            if (p == 0f) continue;
            float c = a < coords.length ? coords[a] : 0f;
            if (c == p) continue;
            if (lo != null) {
                if (c < lo[a] || c > hi[a]) return 0f;
                s *= c < p ? (c - lo[a]) / (p - lo[a]) : (hi[a] - c) / (hi[a] - p);
            } else {
                if (c == 0f || c < Math.min(0f, p) || c > Math.max(0f, p)) return 0f;
                s *= c / p;
            }
        }
        return s;
    }

    /** 詰めた点の番号の列。全ての点なら null。{@code pos[0]} を読んだ先へ進める。 */
    private static int[] readPoints(FontData d, int[] pos, int n) {
        int p = pos[0];
        int count = d.u8(p++);
        if ((count & 0x80) != 0) count = ((count & 0x7F) << 8) | d.u8(p++);
        if (count == 0) {
            pos[0] = p;
            return null;
        }
        if (count > n + 64) throw new MalformedFontException("too many gvar points");
        int[] out = new int[count];
        int i = 0, last = 0;
        while (i < count) {
            int ctl = d.u8(p++);
            int run = (ctl & 0x7F) + 1;
            boolean words = (ctl & 0x80) != 0;
            for (int k = 0; k < run && i < count; k++) {
                int v = words ? d.u16(p) : d.u8(p);
                p += words ? 2 : 1;
                last += v;
                out[i++] = last;
            }
        }
        pos[0] = p;
        return out;
    }

    /** 詰めた変化量の列。 */
    private static int[] readDeltas(FontData d, int[] pos, int count) {
        int p = pos[0];
        int[] out = new int[count];
        int i = 0;
        while (i < count) {
            int ctl = d.u8(p++);
            int run = (ctl & 0x3F) + 1;
            if ((ctl & 0x80) != 0) {
                i += run; // 0 の連なり
            } else {
                boolean words = (ctl & 0x40) != 0;
                for (int k = 0; k < run && i < count; k++) {
                    out[i++] = words ? d.s16(p) : d.s8(p);
                    p += words ? 2 : 1;
                }
            }
        }
        pos[0] = p;
        return out;
    }

    /** 触れられなかった点の変化量を、同じ輪郭の触れられた点の間で補う（TrueType の IUP）。 */
    static void interpolateUntouched(float[] ox, float[] oy, int[] ends, int contours, boolean[] touched, float[] dx, float[] dy) {
        int first = 0;
        for (int c = 0; c < contours; c++) {
            int last = ends[c];
            if (last >= touched.length) break;
            int firstTouched = -1;
            for (int i = first; i <= last; i++) {
                if (touched[i]) {
                    firstTouched = i;
                    break;
                }
            }
            if (firstTouched >= 0) {
                int cur = firstTouched;
                do {
                    int next = cur;
                    do {
                        next = next == last ? first : next + 1;
                    } while (!touched[next]);
                    for (int i = cur == last ? first : cur + 1; i != next; i = i == last ? first : i + 1) {
                        dx[i] = iup(ox[i], ox[cur], ox[next], dx[cur], dx[next]);
                        dy[i] = iup(oy[i], oy[cur], oy[next], dy[cur], dy[next]);
                    }
                    cur = next;
                } while (cur != firstTouched);
            }
            first = last + 1;
        }
    }

    private static float iup(float p, float p1, float p2, float d1, float d2) {
        if (p1 > p2) {
            float t = p1;
            p1 = p2;
            p2 = t;
            t = d1;
            d1 = d2;
            d2 = t;
        }
        if (p1 == p2 && d1 != d2) return 0f;
        if (p <= p1) return d1;
        if (p >= p2) return d2;
        return d1 + (p - p1) * (d2 - d1) / (p2 - p1);
    }
}
