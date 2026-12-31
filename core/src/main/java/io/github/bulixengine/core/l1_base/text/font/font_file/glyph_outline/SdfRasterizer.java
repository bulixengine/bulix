package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

/**
 * 輪郭から符号付き距離場（SDF）を作る。画素の値は「128 = 輪郭、内側ほど大きい」、{@code spread} 画素の距離を 128 段で表す。
 * 外接矩形を {@code spread} 画素ずつ広げる。距離は線分に分けた輪郭への最短距離、中か外かは同じ大きさの被覆率で見る。
 * 行ごとに距離が {@code spread} に届く線分だけを見るので、費用は画素の数 × 近くの線分の数。
 */
public final class SdfRasterizer {

    private SdfRasterizer() {}

    public static CoverageRasterizer.Coverage rasterize(GlyphOutline o, int spread) {
        int[] box = CoverageRasterizer.pixelBox(o);
        if (box == null) return CoverageRasterizer.Coverage.EMPTY;
        int left = box[0] - spread, top = box[3] + spread;
        long lw = (long) box[2] - box[0] + 2L * spread, lh = (long) box[3] - box[1] + 2L * spread;
        if (lw > CoverageRasterizer.MAX_SIZE || lh > CoverageRasterizer.MAX_SIZE) return CoverageRasterizer.Coverage.EMPTY;
        int w = (int) lw, h = (int) lh;
        CoverageRasterizer.Accumulator acc = new CoverageRasterizer.Accumulator(w, h, left, top);
        acc.keepSegments = true;
        o.emit(acc);
        byte[] coverage = acc.resolve();
        float[] seg = acc.segments;
        int n = acc.segmentCount;

        // 行の帯ごとに、距離が届く線分の番号を集める
        int[][] rows = new int[h][];
        int[] counts = new int[h];
        for (int s = 0; s < n; s++) {
            float y0 = Math.min(seg[s * 4 + 1], seg[s * 4 + 3]), y1 = Math.max(seg[s * 4 + 1], seg[s * 4 + 3]);
            int r0 = Math.max(0, (int) Math.floor(y0 - spread - 0.5f)), r1 = Math.min(h - 1, (int) Math.ceil(y1 + spread - 0.5f));
            for (int r = r0; r <= r1; r++) {
                if (rows[r] == null) rows[r] = new int[8];
                else if (counts[r] == rows[r].length) rows[r] = java.util.Arrays.copyOf(rows[r], counts[r] * 2);
                rows[r][counts[r]++] = s;
            }
        }
        byte[] out = new byte[w * h];
        float scale = 128f / spread;
        float max2 = (float) spread * spread;
        for (int r = 0; r < h; r++) {
            float py = r + 0.5f;
            int[] list = rows[r];
            int cnt = counts[r];
            for (int c = 0; c < w; c++) {
                float px = c + 0.5f;
                float best = max2;
                for (int k = 0; k < cnt; k++) {
                    int at = list[k] * 4;
                    float d2 = segmentDistance2(px, py, seg[at], seg[at + 1], seg[at + 2], seg[at + 3]);
                    if (d2 < best) best = d2;
                }
                float d = (float) Math.sqrt(best);
                boolean inside = (coverage[r * w + c] & 0xFF) >= 128;
                float v = 128f + (inside ? d : -d) * scale;
                out[r * w + c] = (byte) Math.clamp(Math.round(v), 0, 255);
            }
        }
        return new CoverageRasterizer.Coverage(w, h, left, top, out);
    }

    private static float segmentDistance2(float px, float py, float x0, float y0, float x1, float y1) {
        float vx = x1 - x0, vy = y1 - y0;
        float wx = px - x0, wy = py - y0;
        float len2 = vx * vx + vy * vy;
        float t = len2 > 0 ? Math.clamp((wx * vx + wy * vy) / len2, 0f, 1f) : 0f;
        float dx = wx - t * vx, dy = wy - t * vy;
        return dx * dx + dy * dy;
    }
}
