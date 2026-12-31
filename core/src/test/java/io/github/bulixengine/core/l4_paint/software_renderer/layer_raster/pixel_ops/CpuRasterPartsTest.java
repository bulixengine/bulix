package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;

import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.shape_emission.ClipPart;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** SoftwareRenderBackend から切り出した、状態を持たない CPU ラスタの部品（Clip / ClipPart / Ring / Shader / Scratch）の単体検証。 */
class CpuRasterPartsTest {

    /** 恒等姿勢・円の角 {@code r} の矩形のクリップ片（{@code addClipPart} と同じ前提の値）。 */
    private static ClipPart part(float x0, float y0, float x1, float y1, float r) {
        float[] rx = {r, r, r, r};
        float reach = 0.5f + 1e-3f;
        float in = r + reach;
        return new ClipPart(Matrix2D.IDENTITY, 1f, x0, y0, x1, y1, rx, rx,
                (int) Math.floor(x0), (int) Math.floor(y0), (int) Math.ceil(x1), (int) Math.ceil(y1),
                x0 + in, y0 + in, x1 - in, y1 - in, x0 + in + 1e-3, y0 + in + 1e-3, x1 - in - 1e-3, y1 - in - 1e-3);
    }

    private static Clip clipOf(ClipPart... parts) {
        int x0 = 0, y0 = 0, x1 = 200, y1 = 200;
        double ix0 = Double.NEGATIVE_INFINITY, iy0 = ix0, ix1 = Double.POSITIVE_INFINITY, iy1 = ix1;
        for (ClipPart p : parts) {
            x0 = Math.max(x0, p.bx0()); y0 = Math.max(y0, p.by0());
            x1 = Math.min(x1, p.bx1()); y1 = Math.min(y1, p.by1());
            ix0 = Math.max(ix0, p.dix0()); iy0 = Math.max(iy0, p.diy0());
            ix1 = Math.min(ix1, p.dix1()); iy1 = Math.min(iy1, p.diy1());
        }
        return new Clip(List.of(parts), x0, y0, x1, y1, ix0, iy0, ix1, iy1);
    }

    @Test
    void emptyClipCoversEverythingAndBoundsDecideEmptiness() {
        Clip none = clipOf();
        assertEquals(1f, none.coverage(5.5, 7.5));
        assertFalse(none.empty());
        assertTrue(clipOf(part(10, 10, 20, 20, 0), part(30, 30, 40, 40, 0)).empty(), "交わらない 2 片は空");
    }

    @Test
    void clipCoverageMatchesTheRoundRectDistanceEverywhere() {
        ClipPart p = part(10, 20, 90, 70, 12);
        Clip c = clipOf(p);
        Random rnd = new Random(7);
        for (int i = 0; i < 20000; i++) {
            double dx = rnd.nextDouble() * 110, dy = rnd.nextDouble() * 90;
            float expect = SoftShapes.coverage(SoftShapes.sdRoundRect((float) dx, (float) dy, 10, 20, 90, 70, p.rx(), p.ry()), 1f);
            assertEquals(expect, c.coverage(dx, dy), 1e-6f, "(" + dx + "," + dy + ")");
            assertEquals(expect, p.coverage(dx, dy), 1e-6f);
        }
        assertEquals(0f, c.coverage(5, 5));
        assertEquals(1f, c.coverage(50, 45));
    }

    @Test
    void twoPartsMultiplyAndZeroShortCircuits() {
        Clip c = clipOf(part(0, 0, 100, 100, 0), part(50, 0, 150, 100, 0));
        assertEquals(1f, c.coverage(75.5, 50.5), 1e-6f);
        assertEquals(0f, c.coverage(25.5, 50.5));
        assertEquals(0f, c.coverage(125.5, 50.5));
    }

    /**
     * 半径が半辺を超える薄い箱（高さ 2px・楕円の角 3px / 7px）の切り抜きでも、縁の画素は被覆率で半分になる。箱の全体を覆う内側の影
     * （切り抜きはパディングの箱）の直線の部分は、縦の半径を半辺に収めた同じ箱（3px / 1px。距離の式は半径を半辺で切るので同じ形）と
     * 同じ画素になる（以前は端末空間の「被覆率 1 の内側」の両端を入れ替えて、空の内側が箱の全体を覆い、縁の行が全部塗られた。
     * GL と CPU の飾りの比較で見つかった）。
     */
    @Test
    void thinClipWithOversizedEllipticalCornersKeepsItsEdgeCoverage() {
        String box = "position:absolute;left:20px;width:81px;height:2px;box-shadow:inset 0 0 0 30px #000;";
        String html = "<html><head><style>body{margin:0;background:#fff}</style></head><body>"
                + "<div style=\"" + box + "top:8.5px;border-radius:3px 0 3px 0 / 1px 0 1px 0\"></div>"
                + "<div style=\"" + box + "top:28.5px;border-radius:3px 0 3px 0 / 7px 0 7px 0\"></div></body></html>";
        Pixmap p = io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering.renderHtml(html, 120, 40, 1f, 10_000L).pixmap();
        for (int x = 30; x < 90; x++)
            for (int y = 6; y < 14; y++) assertEquals(Integer.toHexString(p.get(x, y)), Integer.toHexString(p.get(x, y + 20)), "(" + x + "," + y + ")");
        assertNotEquals(0xff000000, p.get(60, 30), "下の縁の行（中心が縁の上）は半分");
    }

    /** 乱数の形の値（単色の塗り・輪・辺ごとの色の枠線・破線の枠線・穴だけ。円・楕円・直角・半辺を超える角）と、それを描くシェーダー。 */
    private record RingCase(Ring ring, Shader shader, String what) {}

    private static float[] radii(Random rnd, float hx, float hy) {
        float[] r = new float[4];
        int kind = rnd.nextInt(4);
        for (int i = 0; i < 4; i++) {
            r[i] = switch (kind) {
                case 0 -> 0f;
                case 1 -> rnd.nextInt(20);
                case 2 -> rnd.nextInt(Math.max(1, (int) Math.min(hx, hy) + 1));
                default -> rnd.nextInt(60);
            };
        }
        return r;
    }

    private static RingCase ringCase(Random rnd, float scale) {
        float x0 = 10 + rnd.nextInt(20), y0 = 10 + rnd.nextInt(20), x1 = x0 + 4 + rnd.nextInt(120), y1 = y0 + 4 + rnd.nextInt(90);
        float hx = (x1 - x0) / 2, hy = (y1 - y0) / 2;
        float[] rx = radii(rnd, hx, hy), ry = rnd.nextBoolean() ? rx.clone() : radii(rnd, hx, hy);
        float sc = scale;
        int kind = rnd.nextInt(5);
        if (kind == 0) {
            int pm = 0xFF000000 | rnd.nextInt(0xFFFFFF);
            return new RingCase(Ring.fill(x0, y0, x1, y1, rx, ry, sc, pm),
                    (lx, ly) -> SoftShapes.scalePremul(pm, SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, x0, y0, x1, y1, rx, ry), sc)), "塗り");
        }
        float[] w = {rnd.nextInt(4) == 0 ? 0 : 1 + rnd.nextInt(12), rnd.nextInt(4) == 0 ? 0 : 1 + rnd.nextInt(12),
                rnd.nextInt(4) == 0 ? 0 : 1 + rnd.nextInt(12), rnd.nextInt(4) == 0 ? 0 : 1 + rnd.nextInt(12)};
        float ix0 = x0 + w[3], iy0 = y0 + w[0], ix1 = x1 - w[1], iy1 = y1 - w[2];
        boolean empty = !(ix1 > ix0) || !(iy1 > iy0);
        float[] irx = new float[4], iry = new float[4];
        for (int i = 0; i < 4; i++) {
            irx[i] = Math.max(0, rx[i] - w[i == 0 || i == 3 ? 3 : 1]);
            iry[i] = Math.max(0, ry[i] - w[i < 2 ? 0 : 2]);
        }
        if (kind == 1 || kind == 2) { // 影の輪（外の形を広げ、穴は箱。ずらす）
            if (empty) return ringCase(rnd, scale);
            float dx = rnd.nextInt(21) - 10, dy = rnd.nextInt(21) - 10;
            float qx0 = ix0 + dx - 6, qy0 = iy0 + dy - 6, qx1 = ix1 + dx + 6, qy1 = iy1 + dy + 6;
            int pm = 0xFF000000 | rnd.nextInt(0xFFFFFF);
            if (kind == 2) {
                return new RingCase(Ring.hole(ix0, iy0, ix1, iy1, irx, iry, sc), (lx, ly) -> {
                    float a = SoftShapes.blurredRoundRect(lx, ly, qx0, qy0, qx1, qy1, rx, ry, 3f);
                    if (a <= 0f) return 0;
                    a *= 1f - SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, ix0, iy0, ix1, iy1, irx, iry), sc);
                    return a <= 0f ? 0 : SoftShapes.scalePremul(pm, a);
                }, "ぼかした影");
            }
            return new RingCase(Ring.ring(qx0, qy0, qx1, qy1, rx, ry, ix0, iy0, ix1, iy1, irx, iry, sc, pm), (lx, ly) -> {
                float a = SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, qx0, qy0, qx1, qy1, rx, ry), sc);
                if (a <= 0f) return 0;
                a *= 1f - SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, ix0, iy0, ix1, iy1, irx, iry), sc);
                return a <= 0f ? 0 : SoftShapes.scalePremul(pm, a);
            }, "影の輪");
        }
        int[] colors = new int[4];
        for (int i = 0; i < 4; i++) colors[i] = rnd.nextInt(5) == 0 ? 0 : 0xFF000000 | rnd.nextInt(0xFFFFFF);
        if (rnd.nextBoolean()) { // 4 辺が同じ色（単色の輪になる）。ときどき 1 辺だけ透明
            int one = 0xFF000000 | rnd.nextInt(0xFFFFFF);
            for (int i = 0; i < 4; i++) colors[i] = rnd.nextInt(6) == 0 ? 0 : one;
        }
        boolean dashed = kind == 4;
        Shader border = (lx, ly) -> { // ItemRaster#drawRoundedBorder と同じ式（破線の位相は省く: 近道は破線の色を埋めない）
            float outer = SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, x0, y0, x1, y1, rx, ry), sc);
            if (outer <= 0f) return 0;
            float inner = empty ? 0f : SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, ix0, iy0, ix1, iy1, irx, iry), sc);
            float cov = outer * (1f - inner);
            if (cov <= 0f) return 0;
            int side = -1, next = -1;
            float best = Float.MAX_VALUE, second = Float.MAX_VALUE;
            for (int k = 0; k < 4; k++) {
                if (w[k] <= 0f) continue;
                float v = (k == 0 ? ly - y0 : k == 1 ? x1 - lx : k == 2 ? y1 - ly : lx - x0) / w[k];
                if (v < best) { second = best; next = side; best = v; side = k; } else if (v < second) { second = v; next = k; }
            }
            if (side < 0) return 0;
            int c = next < 0 ? colors[side] : SoftShapes.joinPremul(colors[side], colors[next],
                    (second - best) / SoftShapes.joinGradient(side, next, w[side], w[next]), sc);
            return SoftShapes.scalePremul(c, cov * (dashed ? 0.5f : 1f));
        };
        return new RingCase(Ring.border(x0, y0, x1, y1, rx, ry, empty, ix0, iy0, ix1, iy1, irx, iry, w, dashed ? null : colors, sc), border,
                dashed ? "破線の枠線" : "枠線");
    }

    /**
     * BX-253: 形の値から導く行ごとの区間（軸平行の姿勢）は、シェーダーが描く画素と同じ: 色の区間ではシェーダーがその色を、飛ばす区間では 0 を
     * 返す。乱数の形（単色・輪・穴だけ・辺ごとの色の枠線・破線）と拡縮で、区間の両端と中の局所の点を全て確かめる。
     */
    @Test
    void ringRowsOnlyPromiseWhatTheShaderPaints() {
        Random rnd = new Random(33);
        Scratch s = new Scratch();
        int spans = 0;
        for (int i = 0; i < 1500; i++) {
            float scale = new float[]{1f, 2.3f, 0.6f}[i % 3];
            RingCase rc = ringCase(rnd, scale);
            for (double ly = 0; ly < 160; ly += 0.29) {
                int n = rc.ring.row(ly, s);
                assertTrue(n <= Ring.MAX_ROW);
                for (int k = 0; k < n; k++) {
                    spans++;
                    double lo = s.lo[k], hi = s.hi[k];
                    for (double lx : new double[]{lo + 1e-3, lo + (hi - lo) * 0.37, (lo + hi) / 2, hi - 1e-3}) {
                        assertEquals(Integer.toHexString(s.rc[k]), Integer.toHexString(rc.shader.shade((float) lx, (float) ly)),
                                rc.what + " " + i + " ly=" + ly + " lx=" + lx);
                    }
                }
            }
        }
        assertTrue(spans > 50_000, "spans=" + spans);
    }

    /**
     * BX-401: 上下の縁の行の「行の中で一定の区間」（{@link Ring#flat}）では、中心の左右それぞれで、シェーダーがどの点でも同じ値を返す
     * （描く側は半分ごとに 1 点だけを評価して埋める）。
     */
    @Test
    void flatSpansAreConstantOnEachHalf() {
        Random rnd = new Random(36);
        double[] out = new double[2];
        int spans = 0;
        for (int i = 0; i < 1500; i++) {
            float scale = new float[]{1f, 2.3f, 0.6f}[i % 3];
            RingCase rc = ringCase(rnd, scale);
            double m0 = Math.min(rc.ring.middle(), rc.ring.holeMiddle()), m1 = Math.max(rc.ring.middle(), rc.ring.holeMiddle());
            for (double ly = 0; ly < 160; ly += 0.17) {
                if (!rc.ring.flat(ly, out)) continue;
                spans++;
                for (double[] half : new double[][]{{out[0], Math.min(out[1], m0 - 1e-3)}, {Math.max(out[0], m1 + 1e-3), out[1]}}) {
                    if (half[1] <= half[0]) continue;
                    int want = rc.shader.shade((float) half[0], (float) ly);
                    for (double f : new double[]{0.13, 0.5, 0.81, 1}) {
                        double lx = half[0] + (half[1] - half[0]) * f;
                        assertEquals(Integer.toHexString(want), Integer.toHexString(rc.shader.shade((float) lx, (float) ly)),
                                rc.what + " " + i + " ly=" + ly + " lx=" + lx);
                    }
                }
            }
        }
        assertTrue(spans > 10_000, "spans=" + spans);
    }

    /** BX-401: 同じ番号の行（{@link Ring#band}）は、どの列でもシェーダーが同じ値を返す（描く側は 1 行だけを評価して写す）。 */
    @Test
    void bandRowsAreTheSameInEveryColumn() {
        Random rnd = new Random(37);
        int rows = 0;
        for (int i = 0; i < 1500; i++) {
            RingCase rc = ringCase(rnd, new float[]{1f, 2.3f, 0.6f}[i % 3]);
            double[] first = {Double.NaN, Double.NaN, Double.NaN};
            for (double ly = 0.5; ly < 160; ly += 1) {
                int k = rc.ring.band((float) ly);
                if (k == 0) continue;
                rows++;
                if (Double.isNaN(first[k])) { first[k] = ly; continue; }
                for (float lx = 0.5f; lx < 170; lx += 1.7f) {
                    assertEquals(Integer.toHexString(rc.shader.shade(lx, (float) first[k])), Integer.toHexString(rc.shader.shade(lx, (float) ly)),
                            rc.what + " " + i + " ly=" + first[k] + " / " + ly + " lx=" + lx);
                }
            }
        }
        assertTrue(rows > 10_000, "rows=" + rows);
    }

    /** BX-401: 切り抜きの行の内側（{@link Ring#clipRow}）では被覆率が 1。角丸の角の行でも、角の列だけを除いた幅になる（空ではない）。 */
    @Test
    void clipRowsLieInsideTheClip() {
        Random rnd = new Random(38);
        Scratch s = new Scratch();
        int corner = 0;
        for (int i = 0; i < 400; i++) {
            float x0 = rnd.nextInt(40), y0 = rnd.nextInt(40), x1 = x0 + 40 + rnd.nextInt(100), y1 = y0 + 40 + rnd.nextInt(100), r = rnd.nextInt(20);
            Clip c = rnd.nextBoolean() ? clipOf(part(x0, y0, x1, y1, r)) : clipOf(part(x0, y0, x1, y1, r), part(x0 + 5, y0 - 9, x1 + 9, y1 - 5, 12));
            for (double dy = 0.5; dy < 180; dy += 1) {
                Ring.clipRow(c, dy, s);
                if (s.clipLo > s.clipHi) continue;
                if (dy < c.iy0() || dy > c.iy1()) corner++;
                for (double f : new double[]{0, 0.3, 1}) {
                    assertEquals(1f, c.coverage(s.clipLo + (s.clipHi - s.clipLo) * f, dy), i + " dy=" + dy + " [" + s.clipLo + ", " + s.clipHi + "]");
                }
            }
        }
        assertTrue(corner > 2_000, "角の高さの行 " + corner);
    }

    /** BX-401: 桁違いに大きい箱は距離の丸めが行ごとに違うので、1 行・1 点で済ませない（高さ 2^31 の箱の WPT の頁で 1 段ずれた）。 */
    @Test
    void hugeBoxesAreEvaluatedPixelByPixel() {
        float[] r = {4, 4, 4, 4};
        double[] out = new double[2];
        Ring small = Ring.fill(0, 0, 300, 200, r, r, 1f, -1), huge = Ring.fill(0, 0, 300, 0x1p31f, r, r, 1f, -1);
        assertTrue(small.flat(0.4, out) && small.band(50) != 0);
        assertFalse(huge.flat(0.4, out));
        assertEquals(0, huge.band(50));
    }

    /** BX-253: 斜めの姿勢の局所の矩形も、中の全ての点でシェーダーがその色（飛ばす矩形は 0）を返す。 */
    @Test
    void ringRectsOnlyPromiseWhatTheShaderPaints() {
        Random rnd = new Random(34);
        float[] r = new float[4 * Ring.MAX_RECTS];
        int[] c = new int[Ring.MAX_RECTS];
        int rects = 0;
        for (int i = 0; i < 1500; i++) {
            RingCase rc = ringCase(rnd, new float[]{1f, 2.3f, 0.6f}[i % 3]);
            int n = rc.ring.rects(r, c);
            for (int k = 0; k < n; k++) {
                rects++;
                for (int j = 0; j < 40; j++) {
                    float lx = r[4 * k] + 1e-3f + rnd.nextFloat() * (r[4 * k + 2] - r[4 * k] - 2e-3f);
                    float ly = r[4 * k + 1] + 1e-3f + rnd.nextFloat() * (r[4 * k + 3] - r[4 * k + 1] - 2e-3f);
                    assertEquals(Integer.toHexString(c[k]), Integer.toHexString(rc.shader.shade(lx, ly)), rc.what + " " + i + " (" + lx + "," + ly + ")");
                }
            }
        }
        assertTrue(rects > 2000, "rects=" + rects);
    }

    /**
     * 楕円の角の近似の距離（{@link SoftShapes#sdRoundRect}）が余白 e を下回る所は、外接矩形から {@code e × (長い半径 / 短い半径)} の内に収まる
     * （{@link Ring} が穴の縁の届く範囲を {@code e × 比 + e} 広げた矩形で囲う前提）。円なら e の内（厳密な距離）。
     */
    @Test
    void ellipticalReachStaysWithinTheRatioBound() {
        Random rnd = new Random(35);
        for (int i = 0; i < 4000; i++) {
            float a = (float) Math.exp(Math.log(0.5) + rnd.nextDouble() * Math.log(400)), b = (float) Math.exp(Math.log(0.5) + rnd.nextDouble() * Math.log(400));
            float e = (float) Math.exp(Math.log(0.05) + rnd.nextDouble() * Math.log(100));
            float x0 = 0, y0 = 0, x1 = 2 * a + 1 + rnd.nextInt(50), y1 = 2 * b + 1 + rnd.nextInt(50);
            float[] rx = {a, a, a, a}, ry = {b, b, b, b};
            float bound = e * Math.max(a, b) / Math.min(a, b);
            for (int j = 0; j < 200; j++) { // 外接矩形から bound 以上離れた点（角の象限を多めに）
                double ang = rnd.nextDouble() * Math.PI / 2, d = bound + 1e-3 + rnd.nextDouble() * (2 * bound + 3);
                float px = (float) (x1 + Math.max(0, d * Math.cos(ang)) - (rnd.nextInt(4) == 0 ? rnd.nextDouble() * a : 0));
                float py = (float) (y1 + d * Math.sin(ang));
                if (px - x1 < bound && py - y1 < bound) continue;
                float sd = SoftShapes.sdRoundRect(px, py, x0, y0, x1, y1, rx, ry);
                assertTrue(sd >= e, "a=" + a + " b=" + b + " e=" + e + " (" + (px - x1) + "," + (py - y1) + ") sd=" + sd);
            }
        }
    }

    @Test
    void scratchSizedForEveryRegionAndMaxOf() {
        Scratch s = new Scratch();
        assertEquals(Math.max(Ring.MAX_ROW, Ring.MAX_RECTS) + 4, s.a.length,
                "形の値の区間（軸平行は行ごと、斜めは局所の矩形）、行の中で一定の区間 2 つ、描く範囲の外の左右 2 つ（PixelOps.MAX_SPANS）");
        assertEquals(2, s.span.length);
        assertEquals(Ring.MAX_ROW, s.lo.length);
        assertEquals(2, s.tmp.length);
        assertEquals(0f, SoftShapes.maxOf(new float[]{-1, -2}));
        assertEquals(3f, SoftShapes.maxOf(new float[]{1, 3, 2}));
        Shader sh = (x, y) -> x > y ? 1 : 0;
        assertEquals(1, sh.shade(2, 1));
    }
}
