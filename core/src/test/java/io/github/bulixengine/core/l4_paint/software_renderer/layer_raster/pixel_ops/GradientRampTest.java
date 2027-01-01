package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops;

import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations.Rect;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.CssGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradientEmulator;
import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.PaintCostProbe;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.PaintTally.Unit;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 多段の勾配の表（BX-302 ③。{@link GradientRamp}。BX-323B ② から 1 つの命令）: 比べる相手は、シェーダーの式を倍精度の角度で解いた色
 * （{@link ShaderGradientEmulator}。テスト専用の参照）で、以前の描画器の経路ではない（運用ルール 6）。ほかに、7 次の {@code float} の atan2 の
 * 精度・多段の勾配が 1 つの命令であること（別の背景の層は別）・画素を塗るときに確保しないこと。
 */
class GradientRampTest {
    private static final Rect TILE = new Rect(10, 20, 240, 160);

    /** 区間の連なりの見本（多段・ヒント・色の切り替わり・繰り返し・透明・放射・円錐）。 */
    private static final List<String> SAMPLES = List.of(
            "linear-gradient(90deg, #c03 0%, #fc0 20%, #3c6 40%, #39f 60%, #93f 80%, #c03 100%)",
            "linear-gradient(30deg, rgba(255,0,0,0.5), #00f 30%, 60%, rgba(0,255,0,0.2))",
            "linear-gradient(to bottom, #102030 0 30%, #fff 30% 60%, transparent 60%)",
            "repeating-linear-gradient(45deg, #c03 0 8px, #36c 8px 20px, transparent 20px 26px)",
            "radial-gradient(circle at 40% 60%, #fff, #f80 30%, rgba(0,0,0,0.4) 70%, transparent)",
            "repeating-radial-gradient(ellipse at center, #222 0 6px, #eee 6px 9px, #8af 9px 15px)",
            "conic-gradient(red, orange, yellow, green, blue, violet, red)",
            "conic-gradient(from 45deg at 30% 70%, #000 0 25%, #f0f 25% 50%, rgba(0,200,255,0.5) 50% 90%, #000 90%)",
            "repeating-conic-gradient(#ccc 0 15deg, #333 15deg 30deg)");

    /** シェーダーの式で解いた 1 画素の色（事前乗算。被覆率 1）。 */
    private static int reference(ShaderGradient g, float x, float y) {
        int c = ShaderGradientEmulator.colorOf(g, x, y);
        return (c >>> 24) == 0 ? 0 : Pixmap.premultiply(c);
    }

    private static ShaderGradient gradient(String css) {
        return Gradients.shaderGradient(CssGradient.parse(css), TILE.x(), TILE.y(), TILE.w(), TILE.h());
    }

    private static GradientRamp ramp(ShaderGradient g) {
        GradientRamp r = new GradientRamp();
        r.build(g, 0f, 0f);
        return r;
    }

    private static int channelDiff(int a, int b) {
        int d = 0;
        for (int s = 0; s <= 24; s += 8) d = Math.max(d, Math.abs(((a >>> s) & 0xFF) - ((b >>> s) & 0xFF)));
        return d;
    }

    @Test
    void floatAtan2IsAccurateEverywhere() {
        Random r = new Random(5);
        double worst = 0;
        for (int i = 0; i < 2_000_000; i++) {
            float y = (r.nextFloat() - 0.5f) * (i % 3 == 0 ? 1e-3f : 2000f), x = (r.nextFloat() - 0.5f) * (i % 5 == 0 ? 1e-3f : 2000f);
            worst = Math.max(worst, Math.abs(ShaderGradient.atan2(y, x) - Math.atan2(y, x)));
        }
        for (float[] p : new float[][]{{0, 1}, {0, -1}, {1, 0}, {-1, 0}, {1, 1}, {-1, -1}, {0, 0}, {-0f, -1}})
            worst = Math.max(worst, Math.abs(ShaderGradient.atan2(p[0], p[1]) - Math.atan2(p[0], p[1])));
        System.out.println("float atan2 の最大の誤差 " + worst + " rad");
        assertTrue(worst < 1e-4, "atan2 の誤差 " + worst);
    }

    /**
     * 表を引いた色と、シェーダーの式を倍精度で解いた色の差: 最大 3・平均 0.5 未満。円錐の色の切り替わり（幅 0 の停止点）の線の上の画素だけは、
     * 角度の誤差（周の 1.3e-5）で隣の色になってよい（全画素の 0.05% まで）。
     */
    @Test
    void rampMatchesTheShader() {
        for (String css : SAMPLES) {
            ShaderGradient g = gradient(css);
            assertTrue(g.stopCount() >= 3, css + " は多段: " + g.stopCount());
            GradientRamp ramp = ramp(g);
            int worst = 0, n = 0, seam = 0;
            long total = 0;
            for (float y = TILE.y() + 0.5f; y < TILE.y() + TILE.h(); y += 1f) {
                for (float x = TILE.x() + 0.5f; x < TILE.x() + TILE.w(); x += 1f) {
                    int got = ramp.paint(ramp.position(x, y), 0, 1f, 1f), want = reference(g, x, y);
                    int d = channelDiff(got, want);
                    n++;
                    total += d;
                    if (d > 3 && css.contains("conic")) seam++;
                    else worst = Math.max(worst, d);
                }
            }
            double mean = (double) total / n;
            System.out.println(String.format("%-100s 停止点 %2d: 最大の差 %d 平均 %.4f 切り替わりの線 %d 画素", css, g.stopCount(), worst, mean, seam));
            assertTrue(worst <= 3, css + " の最大の差 " + worst);
            assertTrue(mean < 0.5, css + " の平均の差 " + mean);
            assertTrue(seam <= n / 2000, css + " の切り替わりの線で違う画素 " + seam + " / " + n);
        }
    }

    /** 見本の全画素を塗った色。 */
    private static int[] paintAll(GradientRamp ramp) {
        int[] out = new int[(int) (TILE.w() * TILE.h())];
        int i = 0;
        for (float y = TILE.y() + 0.5f; y < TILE.y() + TILE.h(); y += 1f) {
            for (float x = TILE.x() + 0.5f; x < TILE.x() + TILE.w(); x += 1f) out[i++] = ramp.paint(ramp.position(x, y), 0, 1f, 1f);
        }
        return out;
    }

    /** 1 つの表を別の勾配で作り直しても、作ったばかりの表と同じ画素（停止点の数が減ってまた増える順も通す）。 */
    @Test
    void rebuildingTheRampPaintsLikeAFreshRamp() {
        GradientRamp reused = new GradientRamp();
        for (int round = 0; round < 2; round++) {
            for (String css : SAMPLES) {
                ShaderGradient g = gradient(css);
                reused.build(g, 0f, 0f);
                assertTrue(java.util.Arrays.equals(paintAll(ramp(g)), paintAll(reused)), css + " を作り直した表の画素");
            }
        }
    }

    /** 不透明の 2 色の区間の表を固定小数で足した色が、{@code t} ごとに {@code float} の式で解いた色とビットで一致する（透明は式のまま）。 */
    @Test
    void tableFillMatchesTheColorFormula() {
        Random rnd = new Random(11);
        int[] got = new int[GradientRamp.SEG + 1];
        for (int i = 0; i < 20_000; i++) {
            int c0 = rnd.nextInt(), c1 = rnd.nextInt();
            if (i % 4 != 3) { c0 |= 0xFF000000; c1 |= 0xFF000000; }
            GradientRamp.fillTable(c0, c1, got, 0);
            for (int j = 0; j <= GradientRamp.SEG; j++) {
                int want = ShaderGradient.colorAtT(c0, c1, j == GradientRamp.SEG ? 1f : j / (float) GradientRamp.SEG);
                assertEquals(want, got[j], Integer.toHexString(c0) + "→" + Integer.toHexString(c1) + " j=" + j);
            }
        }
    }

    /**
     * 乱数の停止点（幅 0 の区間・同じ位置の停止点の連なり・ヒント・透明・繰り返し・停止点の数 2〜40）でも、表を引いた色がシェーダーの式と
     * 最大 3 以内（停止点が掛かる升は区間の式を解く。升の番号の丸めで隣の升に入る画素も、停止点の向こうの区間の表を引かない）。
     */
    @Test
    void randomStopsMatchTheShader() {
        Random rnd = new Random(12);
        for (int i = 0; i < 400; i++) {
            int n = 2 + rnd.nextInt(i % 10 == 0 ? 39 : 6);
            float[] pos = new float[n], hints = new float[n - 1];
            int[] colors = new int[n];
            float p = rnd.nextFloat() * 2f - 1f;
            for (int k = 0; k < n; k++) {
                if (k > 0 && rnd.nextInt(4) != 0) p += rnd.nextFloat() * (rnd.nextBoolean() ? 0.002f : 0.6f); // 時々同じ位置
                pos[k] = p;
                colors[k] = rnd.nextInt(3) == 0 ? rnd.nextInt() : 0xFF000000 | rnd.nextInt();
                if (k < n - 1) hints[k] = rnd.nextInt(5) == 0 ? 0.4f + rnd.nextFloat() : 1f;
            }
            float period = rnd.nextInt(4) == 0 && pos[n - 1] > pos[0] ? pos[n - 1] - pos[0] : 0f;
            float angle = rnd.nextFloat() * 6.3f, len = 100f + rnd.nextFloat() * 300f;
            ShaderGradient g = new ShaderGradient(ShaderGradient.LINEAR, (float) Math.cos(angle) / len, (float) Math.sin(angle) / len,
                    rnd.nextFloat() - 0.5f, 0f, period > 0 ? pos[0] : 0f, period, pos, hints, colors);
            GradientRamp ramp = ramp(g);
            int worst = 0;
            for (float y = TILE.y() + 0.5f; y < TILE.y() + TILE.h(); y += 3f) {
                for (float x = TILE.x() + 0.5f; x < TILE.x() + TILE.w(); x += 1f) {
                    worst = Math.max(worst, channelDiff(ramp.paint(ramp.position(x, y), 0, 1f, 1f), reference(g, x, y)));
                }
            }
            assertTrue(worst <= 3, g + " の最大の差 " + worst);
        }
    }

    /**
     * 敷き詰め（BX-323B ②。{@link Tiling}）: 表は畳んだ位置で引き、シェーダーの式（{@link ShaderGradientEmulator}）と同じ色
     * （円錐の色の切り替わりの線は {@link #rampMatchesTheShader} と同じく 0.05% まで）、最初のタイルの同じ位置と同じ画素、タイルの間の隙間は塗らない。座標のずれ（描く項目の基準）は格子にも同じだけ足す。列・行で一定の近道は隙間のある軸では使わない。
     */
    @Test
    void tiledGradientsFoldPositionsLikeTheShader() {
        for (String css : SAMPLES) {
            ShaderGradient base = gradient(css);
            ShaderGradient g = base.tiled(new Tiling(TILE.x(), TILE.y(), TILE.w() + 30f, TILE.h(), TILE.w(), TILE.h()));
            GradientRamp ramp = new GradientRamp(), first = ramp(base);
            ramp.build(g, 0f, 0f, 1000f); // 継ぎ目を混ぜる幅を 1/2000 にして、標本の点（.5）を境から離す
            float stepX = TILE.w() + 30f;
            int worst = 0, n = 0, seam = 0;
            for (float y = -300.5f; y < 600f; y += 7f) {
                for (float x = -500.5f; x < 900f; x += 3f) {
                    int got = ramp.colorAtPoint(x, y);
                    double inX = x - TILE.x() - stepX * Math.floor((x - TILE.x()) / stepX); // 隙間かどうかは独立に求める
                    if (inX >= TILE.w()) {
                        assertEquals(0, got, css + " の隙間 (" + x + ", " + y + ") は塗らない");
                        continue;
                    }
                    int d = channelDiff(got, reference(g, x, y));
                    n++;
                    if (d > 3 && css.contains("conic")) seam++;
                    else worst = Math.max(worst, d);
                    // 最初のタイルの座標は製品と同じ丸めで畳む（硬い色の境で double の畳み方と 1 ulp ずれると境の向こうの色を拾う）
                    float fx = ShaderGradientEmulator.wrapX(g.tiling(), x), fy = ShaderGradientEmulator.wrapY(g.tiling(), y);
                    assertTrue(Math.abs(fx - (TILE.x() + inX)) < 1e-3, "x を最初のタイルへ畳む");
                    assertEquals(first.paint(first.position(fx, fy), 0, 1f, 1f), got, css + " (" + x + ", " + y + ") は最初のタイルの同じ位置の色");
                }
            }
            assertTrue(worst <= 3, css + " のシェーダーの式との最大の差 " + worst);
            assertTrue(seam <= n / 2000, css + " の切り替わりの線で違う画素 " + seam + " / " + n);
            GradientRamp shifted = new GradientRamp();
            shifted.build(g, 7f, -4f, 1000f);
            assertEquals(ramp.colorAtPoint(TILE.x() + 12f + 3f * stepX, TILE.y() + 9f), shifted.colorAtPoint(TILE.x() + 19f, TILE.y() + 5f),
                    css + " のずれは格子にも足す");
            assertFalse(ramp.constantAlongRows(), "横に隙間があれば行の近道を使わない");
        }
    }

    /**
     * 同じ色の並びを違う停止点の書き方で書いた勾配は同じ画素（WPT の {@code css-images/gradient-move-stops}）。表が区間の連なり全体の範囲を升に分けて
     * 補っていた間は、最後の区間の有無で升の境目がずれ、同じ区間の同じ位置の色が丸めで 1 違った（BX-302 で入れ、BX-293 の完了ゲートで直した）。
     */
    @Test
    void theSameColorsWrittenWithDifferentStopsPaintTheSamePixels() {
        String[][] pairs = {
                {"linear-gradient(to right, yellow, blue 70%, green 0)", "linear-gradient(to right, yellow 0%, blue 70%, green 70%, green 100%)"},
                {"linear-gradient(to right, red, blue 40%)", "linear-gradient(to right, red 0%, blue 40%, blue 100%)"},
                {"linear-gradient(to bottom, #0c0 10%, #c0c 55%)", "linear-gradient(to bottom, #0c0 0%, #0c0 10%, #c0c 55%, #c0c 80%, #c0c)"},
                {"linear-gradient(30deg, rgba(255,0,0,0.5), #00f 30%)", "linear-gradient(30deg, rgba(255,0,0,0.5) 0%, #00f 30%, #00f 90%)"}};
        for (String[] p : pairs) {
            int[] a = pixels(p[0]), b = pixels(p[1]);
            int differ = 0, worst = 0;
            for (int i = 0; i < a.length; i++) {
                if (a[i] == b[i]) continue;
                differ++;
                worst = Math.max(worst, channelDiff(a[i], b[i]));
            }
            assertEquals(0, differ, p[0] + " と " + p[1] + " の画素が " + differ + " 個違う（最大 " + worst + "）");
        }
    }

    private static int[] pixels(String gradient) {
        int w = 400, h = 120;
        String html = "<style>body{margin:0}div{width:400px;height:120px;background-image:" + gradient + "}</style><div></div>";
        try (SoftwareRenderBackend sw = new SoftwareRenderBackend(w, h, 1f);
             StandaloneHost host = new StandaloneHost(html, w, h, FontResolver.FALLBACK)) {
            host.frame(1000, sw, true);
            int[] out = new int[w * h];
            for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) out[y * w + x] = sw.pixmap().get(x, y);
            return out;
        }
    }

    /** 被覆率と強さを掛けて重ねた色が、シェーダーの色に同じ順で掛けた色と最大 3 以内。 */
    @Test
    void coverageAndOpacityAreApplied() {
        ShaderGradient g = gradient(SAMPLES.get(0));
        GradientRamp ramp = ramp(g);
        Random r = new Random(3);
        int worst = 0;
        for (int i = 0; i < 200_000; i++) {
            float x = TILE.x() + r.nextFloat() * TILE.w(), y = TILE.y() + r.nextFloat() * TILE.h();
            float cov = r.nextFloat(), k = r.nextFloat();
            int dst = r.nextInt(4) == 0 ? 0 : 0xFF000000 | r.nextInt(0x1000000);
            int want = dst, c = reference(g, x, y);
            if (c != 0) {
                int p = SoftShapes.scalePremul(c, cov);
                if (p != 0 && k < 1f) p = SoftShapes.scalePremul(p, k);
                if (p != 0) want = SoftShapes.over(p, want);
            }
            worst = Math.max(worst, channelDiff(ramp.paint(ramp.position(x, y), dst, cov, k), want));
        }
        assertTrue(worst <= 3, "被覆率を掛けた色の差 " + worst);
    }

    /** 多段の勾配は 1 つの命令（BX-323B ② で描く項目も 1 つ。以前は区間ごとに項目を作り、CPU の描画器が束ね直した）。別の背景の層は別の命令。 */
    @Test
    void multiStopGradientIsOneOp() {
        Map<Unit, PaintCostProbe.Cost> conic = PaintCostProbe.measure(PaintCostProbe.doc(
                "<div style=\"width:300px;height:200px;background:conic-gradient(red, orange, yellow, green, blue, violet, red)\"></div>"));
        assertEquals(1, conic.get(Unit.GRADIENT).ops(), "6 区間の円錐の勾配: " + conic);
        Map<Unit, PaintCostProbe.Cost> linear = PaintCostProbe.measure(PaintCostProbe.doc(
                "<div style=\"width:300px;height:200px;background:linear-gradient(#c03, #fc0 20%, #3c6 40%, #39f 60%, #93f)\"></div>"));
        assertEquals(1, linear.get(Unit.GRADIENT).ops(), "4 区間の線形の勾配: " + linear);
        Map<Unit, PaintCostProbe.Cost> layers = PaintCostProbe.measure(PaintCostProbe.doc(
                "<div style=\"width:300px;height:200px;background:linear-gradient(rgba(255,0,0,0.5), #00f), linear-gradient(#0f0, #ff0)\"></div>"));
        assertEquals(2, layers.get(Unit.GRADIENT).ops(), "形が同じでも別の背景の層は別の命令: " + layers);
    }

    /** 画素を塗るときに確保しない（表を作った後）。 */
    @Test
    void paintingAllocatesNothing() {
        ShaderGradient g = gradient(SAMPLES.get(6));
        GradientRamp ramp = ramp(g);
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().getId();
        int sink = 0;
        for (int warm = 0; warm < 2; warm++) {
            long a0 = mx.getThreadAllocatedBytes(tid);
            for (int i = 0; i < 400_000; i++) {
                float x = TILE.x() + (i % 240) + 0.5f, y = TILE.y() + (i / 240 % 160) + 0.5f;
                sink += ramp.paint(ramp.position(x, y), sink, 0.75f, 1f);
            }
            long bytes = mx.getThreadAllocatedBytes(tid) - a0;
            if (warm == 1) assertTrue(bytes < 4096, "40 万画素で " + bytes + " B を確保した");
            ramp.build(g, 0f, 0f); // 作り直しても配列は使い回す
        }
        assertTrue(sink != 1);
    }
}
