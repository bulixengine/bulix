package io.github.bulixengine.core.l1_base.text.font.font_file.glyph_outline;

/**
 * 輪郭を被覆率（0〜255）の画素にする。線分ごとに画素の符号付きの面積を累積の列へ足し、行ごとに足し上げる
 * （面積の累積の方式。重なりは 1 で飽和する非零の規則）。曲線は誤差 {@value #TOLERANCE} 画素以内の線分に分ける。
 *
 * <p>入力の輪郭は画素の単位で y が上向き。出力の {@code left}・{@code top} は FreeType と同じ規約
 * （制御点を含む外接矩形を画素の境界へ広げ、左端・上端の位置）。</p>
 */
public final class CoverageRasterizer {

    /** 曲線を線分に分けるときの誤差の上限（画素）。 */
    static final double TOLERANCE = 0.08;
    /** 1 字の画素の上限（一辺）。これより大きい字は描かない。 */
    public static final int MAX_SIZE = 4096;

    private CoverageRasterizer() {}

    /** 被覆率の画素。{@code coverage} は行優先・1 画素 1 バイト。 */
    public record Coverage(int width, int height, int left, int top, byte[] coverage) {
        public static final Coverage EMPTY = new Coverage(0, 0, 0, 0, new byte[0]);
    }

    /** 外接矩形を画素の境界へ広げた枠 {@code [left, bottom, right, top]}（y が上向き）。空なら null。 */
    static int[] pixelBox(GlyphOutline o) {
        float[] cb = o.controlBox();
        if (cb == null) return null;
        int x0 = (int) Math.floor(cb[0]), y0 = (int) Math.floor(cb[1]);
        int x1 = (int) Math.ceil(cb[2]), y1 = (int) Math.ceil(cb[3]);
        if (x1 == x0) x1++;
        if (y1 == y0) y1++;
        return new int[]{x0, y0, x1, y1};
    }

    public static Coverage rasterize(GlyphOutline o) {
        int[] box = pixelBox(o);
        if (box == null) return Coverage.EMPTY;
        long w = (long) box[2] - box[0], h = (long) box[3] - box[1];
        if (w <= 0 || h <= 0 || w > MAX_SIZE || h > MAX_SIZE) return Coverage.EMPTY;
        if (o.overlap() && w * OVERSAMPLE <= MAX_SIZE && h * OVERSAMPLE <= MAX_SIZE) return oversampled(o, box, (int) w, (int) h);
        Accumulator acc = new Accumulator((int) w, (int) h, box[0], box[3]);
        o.emit(acc);
        byte[] out = acc.resolve();
        return new Coverage((int) w, (int) h, box[0], box[3], out);
    }

    /** 重なりの印の字形を塗る格子の細かさ（縦横）。 */
    static final int OVERSAMPLE = 4;

    /**
     * 輪郭どうしが重なる字形は、面積の累積だと重なった所の縁を二重に数えて濃くなるので、縦横 {@value #OVERSAMPLE} 倍の格子で
     * 塗ってから平均する（FreeType の重なりの印の扱いと同じ）。
     */
    private static Coverage oversampled(GlyphOutline o, int[] box, int w, int h) {
        int s = OVERSAMPLE;
        GlyphOutline big = o.transformed(s, 0, 0, s, 0, 0);
        Accumulator acc = new Accumulator(w * s, h * s, box[0] * s, box[3] * s);
        big.emit(acc);
        byte[] fine = acc.resolve();
        byte[] out = new byte[w * h];
        int fw = w * s;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int sum = 0;
                for (int dy = 0; dy < s; dy++) {
                    int row = (y * s + dy) * fw + x * s;
                    for (int dx = 0; dx < s; dx++) sum += fine[row + dx] & 0xFF;
                }
                out[y * w + x] = (byte) ((sum + s * s / 2) / (s * s));
            }
        }
        return new Coverage(w, h, box[0], box[3], out);
    }

    /** 線分を受けて面積を累積する（y は下向きの画素の行に直して持つ）。 */
    static final class Accumulator implements GlyphOutline.PathSink {
        final int w, h;
        private final int stride;
        private final float[] a;
        private final float originX, originTop;
        private float sx, sy, cx, cy;

        Accumulator(int w, int h, float originX, float originTop) {
            this.w = w;
            this.h = h;
            this.stride = w + 2;
            this.a = new float[stride * h];
            this.originX = originX;
            this.originTop = originTop;
        }

        private float px(float x) {
            return x - originX;
        }

        private float py(float y) {
            return originTop - y;
        }

        @Override
        public void moveTo(float x, float y) {
            sx = cx = px(x);
            sy = cy = py(y);
        }

        @Override
        public void lineTo(float x, float y) {
            float nx = px(x), ny = py(y);
            line(cx, cy, nx, ny);
            cx = nx;
            cy = ny;
        }

        @Override
        public void quadTo(float x1, float y1, float x, float y) {
            float ax = px(x1), ay = py(y1), bx = px(x), by = py(y);
            double ddx = cx - 2 * ax + bx, ddy = cy - 2 * ay + by;
            int n = segments(Math.hypot(ddx, ddy) / 4);
            float x0 = cx, y0 = cy;
            for (int i = 1; i <= n; i++) {
                float t = i / (float) n, u = 1 - t;
                float qx = u * u * x0 + 2 * u * t * ax + t * t * bx;
                float qy = u * u * y0 + 2 * u * t * ay + t * t * by;
                line(cx, cy, qx, qy);
                cx = qx;
                cy = qy;
            }
        }

        @Override
        public void cubicTo(float x1, float y1, float x2, float y2, float x, float y) {
            float ax = px(x1), ay = py(y1), bx = px(x2), by = py(y2), ex = px(x), ey = py(y);
            double d1 = Math.hypot(cx - 2 * ax + bx, cy - 2 * ay + by);
            double d2 = Math.hypot(ax - 2 * bx + ex, ay - 2 * by + ey);
            int n = segments(Math.max(d1, d2) * 0.75);
            float x0 = cx, y0 = cy;
            for (int i = 1; i <= n; i++) {
                float t = i / (float) n, u = 1 - t;
                float b0 = u * u * u, b1 = 3 * u * u * t, b2 = 3 * u * t * t, b3 = t * t * t;
                float qx = b0 * x0 + b1 * ax + b2 * bx + b3 * ex;
                float qy = b0 * y0 + b1 * ay + b2 * by + b3 * ey;
                line(cx, cy, qx, qy);
                cx = qx;
                cy = qy;
            }
        }

        private static int segments(double err) {
            if (!(err > TOLERANCE)) return 1;
            return (int) Math.min(256, Math.ceil(Math.sqrt(err / TOLERANCE)));
        }

        @Override
        public void close() {
            if (cx != sx || cy != sy) line(cx, cy, sx, sy);
            cx = sx;
            cy = sy;
        }

        /** 線分 1 本の面積を足す（y が下向き。左から右へ進む行の累積）。 */
        void line(float x0, float y0, float x1, float y1) {
            if (keepSegments && (x0 != x1 || y0 != y1)) keep(x0, y0, x1, y1);
            if (y0 == y1) return;
            float dir;
            if (y0 < y1) {
                dir = 1f;
            } else {
                dir = -1f;
                float t = x0;
                x0 = x1;
                x1 = t;
                t = y0;
                y0 = y1;
                y1 = t;
            }
            float dxdy = (x1 - x0) / (y1 - y0);
            float x = x0;
            if (y0 < 0) {
                x -= y0 * dxdy;
                y0 = 0;
            }
            int yStart = (int) y0;
            int yEnd = Math.min(h, (int) Math.ceil(y1));
            for (int row = yStart; row < yEnd; row++) {
                int base = row * stride;
                float dy = Math.min(row + 1f, y1) - Math.max(row, y0);
                float xNext = x + dxdy * dy;
                float d = dy * dir;
                float xa = Math.min(x, xNext), xb = Math.max(x, xNext);
                xa = Math.clamp(xa, 0f, w);
                xb = Math.clamp(xb, 0f, w);
                float xaFloor = (float) Math.floor(xa);
                int xai = (int) xaFloor;
                float xbCeil = (float) Math.ceil(xb);
                int xbi = (int) xbCeil;
                if (xbi <= xai + 1) {
                    float xmf = 0.5f * (xa + xb) - xaFloor;
                    a[base + xai] += d - d * xmf;
                    a[base + xai + 1] += d * xmf;
                } else {
                    float s = 1f / (xb - xa);
                    float xaf = xa - xaFloor;
                    float a0 = 0.5f * s * (1f - xaf) * (1f - xaf);
                    float xbf = xb - xbCeil + 1f;
                    float am = 0.5f * s * xbf * xbf;
                    a[base + xai] += d * a0;
                    if (xbi == xai + 2) {
                        a[base + xai + 1] += d * (1f - a0 - am);
                    } else {
                        float a1 = s * (1.5f - xaf);
                        a[base + xai + 1] += d * (a1 - a0);
                        for (int xi = xai + 2; xi < xbi - 1; xi++) a[base + xi] += d * s;
                        float a2 = a1 + (xbi - xai - 3) * s;
                        a[base + xbi - 1] += d * (1f - a2 - am);
                    }
                    a[base + xbi] += d * am;
                }
                x = xNext;
            }
        }

        /** 行ごとに足し上げて被覆率にする。 */
        byte[] resolve() {
            byte[] out = new byte[w * h];
            for (int row = 0; row < h; row++) {
                float sum = 0f;
                int base = row * stride;
                for (int col = 0; col < w; col++) {
                    sum += a[base + col];
                    float v = Math.min(1f, Math.abs(sum));
                    out[row * w + col] = (byte) (int) (v * 255f + 0.5f);
                }
            }
            return out;
        }

        /** 線分（y が下向きの画素の座標 x0, y0, x1, y1 の並び）。{@code keepSegments} のときだけ積む。 */
        float[] segments = new float[0];
        int segmentCount;
        boolean keepSegments;

        private void keep(float x0, float y0, float x1, float y1) {
            if (segmentCount * 4 + 4 > segments.length) {
                segments = java.util.Arrays.copyOf(segments, Math.max(64, segments.length * 2));
            }
            int at = segmentCount * 4;
            segments[at] = x0;
            segments[at + 1] = y0;
            segments[at + 2] = x1;
            segments[at + 3] = y1;
            segmentCount++;
        }
    }
}
