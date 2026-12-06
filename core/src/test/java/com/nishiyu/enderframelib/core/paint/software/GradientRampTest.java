package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.BoxDecorations.Rect;
import com.nishiyu.enderframelib.core.paint.Gradients;
import com.nishiyu.enderframelib.core.paint.ShaderGradientEmulator;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.software.PaintTally.Unit;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 区間を束ねた勾配の表（M3g-4 ③。{@link GradientRamp}）: 比べる相手は、区間ごとにシェーダーの式を倍精度の角度で解き（{@link ShaderGradientEmulator}。
 * テスト専用の参照）、区間の順に重ねた色で、以前の描画器の経路ではない（運用ルール 6）。ほかに、7 次の {@code float} の atan2 の精度・多段の
 * 勾配が 1 つの命令に束なること（別の背景の層は束ねない）・画素を塗るときに確保しないこと。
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

    /** 区間の順に、各区間の色（事前乗算）を重ねた色（以前の区間ごとの命令の 1 画素の結果。被覆率 1）。 */
    private static int reference(List<ShaderGradient> segs, float x, float y) {
        int dst = 0;
        for (ShaderGradient s : segs) {
            Integer c = ShaderGradientEmulator.colorOf(s, x, y);
            if (c != null) dst = SoftShapes.over(Pixmap.premultiply(c), dst);
        }
        return dst;
    }

    private static GradientRamp ramp(List<ShaderGradient> segs) {
        GradientRamp r = new GradientRamp();
        r.build(segs.toArray(new ShaderGradient[0]), segs.size(), 0f, 0f);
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
            worst = Math.max(worst, Math.abs(GradientRamp.atan2(y, x) - Math.atan2(y, x)));
        }
        for (float[] p : new float[][]{{0, 1}, {0, -1}, {1, 0}, {-1, 0}, {1, 1}, {-1, -1}, {0, 0}, {-0f, -1}})
            worst = Math.max(worst, Math.abs(GradientRamp.atan2(p[0], p[1]) - Math.atan2(p[0], p[1])));
        System.out.println("float atan2 の最大の誤差 " + worst + " rad");
        assertTrue(worst < 1e-4, "atan2 の誤差 " + worst);
    }

    /**
     * 表を引いた色と、区間ごとに倍精度で解いて重ねた色の差: 最大 3・平均 0.5 未満（区間の端の画素は区間ごとに重ねるので同じ式）。円錐の色の
     * 切り替わり（幅 0 の停止点）の線の上の画素だけは、角度の誤差（周の 1.3e-5）で隣の色になってよい（全画素の 0.05% まで）。
     */
    @Test
    void rampMatchesTheLayeredSegments() {
        for (String css : SAMPLES) {
            List<ShaderGradient> segs = Gradients.shaderGradients(Gradients.parse(css), TILE, 800, 600, 16, 16);
            assertTrue(segs.size() >= 2, css + " は多段: " + segs.size());
            GradientRamp ramp = ramp(segs);
            int worst = 0, n = 0, seam = 0;
            long total = 0;
            for (float y = TILE.y() + 0.5f; y < TILE.y() + TILE.h(); y += 1f) {
                for (float x = TILE.x() + 0.5f; x < TILE.x() + TILE.w(); x += 1f) {
                    int got = ramp.paint(ramp.position(x, y), 0, 1f, 1f), want = reference(segs, x, y);
                    int d = channelDiff(got, want);
                    n++;
                    total += d;
                    if (d > 3 && css.contains("conic")) seam++;
                    else worst = Math.max(worst, d);
                }
            }
            double mean = (double) total / n;
            System.out.println(String.format("%-100s 区間 %2d: 最大の差 %d 平均 %.4f 切り替わりの線 %d 画素", css, segs.size(), worst, mean, seam));
            assertTrue(worst <= 3, css + " の最大の差 " + worst);
            assertTrue(mean < 0.5, css + " の平均の差 " + mean);
            assertTrue(seam <= n / 2000, css + " の切り替わりの線で違う画素 " + seam + " / " + n);
        }
    }

    /** 被覆率と強さは区間ごとに掛ける（2 つの区間が重なる縁の画素も、区間ごとの描画〈GPU と同じ〉と同じ色）。 */
    @Test
    void coverageIsAppliedPerSegment() {
        List<ShaderGradient> segs = Gradients.shaderGradients(Gradients.parse(SAMPLES.get(0)), TILE, 800, 600, 16, 16);
        GradientRamp ramp = ramp(segs);
        Random r = new Random(3);
        int worst = 0;
        for (int i = 0; i < 200_000; i++) {
            float x = TILE.x() + r.nextFloat() * TILE.w(), y = TILE.y() + r.nextFloat() * TILE.h();
            float cov = r.nextFloat(), k = r.nextFloat();
            int dst = r.nextInt(4) == 0 ? 0 : 0xFF000000 | r.nextInt(0x1000000);
            int want = dst;
            for (ShaderGradient s : segs) {
                Integer c = ShaderGradientEmulator.colorOf(s, x, y);
                if (c == null) continue;
                int p = SoftShapes.scalePremul(Pixmap.premultiply(c), cov);
                if (p != 0 && k < 1f) p = SoftShapes.scalePremul(p, k);
                if (p != 0) want = SoftShapes.over(p, want);
            }
            worst = Math.max(worst, channelDiff(ramp.paint(ramp.position(x, y), dst, cov, k), want));
        }
        assertTrue(worst <= 3, "被覆率を掛けた色の差 " + worst);
    }

    /** 多段の勾配は 1 つの命令に束ねる（以前は区間ごとに命令を作り、6 色の円錐は画素ごとに atan2 を 6 回解いた）。別の背景の層は束ねない。 */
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
        assertEquals(2, layers.get(Unit.GRADIENT).ops(), "形が同じでも別の背景の層は束ねない: " + layers);
    }

    /** 画素を塗るときに確保しない（表を作った後）。 */
    @Test
    void paintingAllocatesNothing() {
        List<ShaderGradient> segs = Gradients.shaderGradients(Gradients.parse(SAMPLES.get(6)), TILE, 800, 600, 16, 16);
        GradientRamp ramp = ramp(segs);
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
            ramp.build(segs.toArray(new ShaderGradient[0]), segs.size(), 0f, 0f); // 作り直しても配列は使い回す
        }
        assertTrue(sink != 1);
    }
}
