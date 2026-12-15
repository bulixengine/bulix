package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.BoxDecorations.Rect;
import com.nishiyu.enderframelib.core.css.CssGradient;
import com.nishiyu.enderframelib.core.paint.Gradients;
import com.nishiyu.enderframelib.core.paint.ShaderGradientEmulator;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.software.PaintTally.Unit;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import com.nishiyu.enderframelib.common.StandaloneHost;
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
            List<ShaderGradient> segs = Gradients.shaderGradients(CssGradient.parse(css), TILE, 800, 600, 16, 16);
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

    /** 見本の全画素を塗った色。 */
    private static int[] paintAll(GradientRamp ramp) {
        int[] out = new int[(int) (TILE.w() * TILE.h())];
        int i = 0;
        for (float y = TILE.y() + 0.5f; y < TILE.y() + TILE.h(); y += 1f) {
            for (float x = TILE.x() + 0.5f; x < TILE.x() + TILE.w(); x += 1f) out[i++] = ramp.paint(ramp.position(x, y), 0, 1f, 1f);
        }
        return out;
    }

    /** 1 つの表を別の勾配で作り直しても、作ったばかりの表と同じ画素（区間の数が減ってまた増える順も通す）。 */
    @Test
    void rebuildingTheRampPaintsLikeAFreshRamp() {
        GradientRamp reused = new GradientRamp();
        for (int round = 0; round < 2; round++) {
            for (String css : SAMPLES) {
                List<ShaderGradient> segs = Gradients.shaderGradients(CssGradient.parse(css), TILE, 800, 600, 16, 16);
                reused.build(segs.toArray(new ShaderGradient[0]), segs.size(), 0f, 0f);
                assertTrue(java.util.Arrays.equals(paintAll(ramp(segs)), paintAll(reused)), css + " を作り直した表の画素");
            }
        }
    }

    /** 不透明の 2 色の区間の表を固定小数で足した色が、{@code t} ごとに {@code float} の式で解いた色とビットで一致する（透明・ヒントは式のまま）。 */
    @Test
    void tableFillMatchesTheColorFormula() {
        Random rnd = new Random(11);
        int[] got = new int[GradientRamp.SEG + 1];
        for (int i = 0; i < 20_000; i++) {
            int c0 = rnd.nextInt(), c1 = rnd.nextInt();
            if (i % 4 != 3) { c0 |= 0xFF000000; c1 |= 0xFF000000; }
            float hint = i % 7 == 6 ? 0.5f + rnd.nextFloat() : 1f;
            ShaderGradient s = ShaderGradient.of(ShaderGradient.LINEAR, 1f, 0f, 0f, 0f, 0f, 1f, hint, 0f, 0f, c0, c1, 0);
            GradientRamp.fillTable(s, got, 0);
            for (int j = 0; j <= GradientRamp.SEG; j++) {
                int want = GradientRamp.colorAtT(s, j == GradientRamp.SEG ? 1f : j / (float) GradientRamp.SEG);
                assertEquals(want, got[j], Integer.toHexString(c0) + "→" + Integer.toHexString(c1) + " j=" + j);
            }
        }
    }

    /**
     * 状態が変わる升を二分探索で求めて埋めた索引が、升ごとに解いた索引とビットで一致する: 見本の区間の連なりと、乱数の区間（幅 0〈逆数が無限〉・
     * 閉じた端・ヒント・重なり）を、連なり全体・一部・遠い範囲の升に分けて比べる。
     */
    @Test
    void indexBySearchMatchesCellByCell() {
        Random rnd = new Random(12);
        int[] onlyA = new int[GradientRamp.CELLS], onlyB = new int[GradientRamp.CELLS], events = new int[4 * 16 + 2];
        boolean[] exactA = new boolean[GradientRamp.CELLS], exactB = new boolean[GradientRamp.CELLS];
        java.util.List<ShaderGradient[]> cases = new java.util.ArrayList<>();
        for (String css : SAMPLES) cases.add(Gradients.shaderGradients(CssGradient.parse(css), TILE, 800, 600, 16, 16).toArray(new ShaderGradient[0]));
        for (int i = 0; i < 3_000; i++) {
            int n = 1 + rnd.nextInt(6);
            ShaderGradient[] segs = new ShaderGradient[n];
            float p = rnd.nextFloat() * 4f - 2f;
            for (int k = 0; k < n; k++) {
                float span = rnd.nextInt(5) == 0 ? 0f : rnd.nextFloat() * 2f;
                float start = rnd.nextInt(4) == 0 ? p - rnd.nextFloat() * 0.01f : p; // 時々重ねる
                segs[k] = ShaderGradient.of(ShaderGradient.LINEAR, 1f, 0f, 0f, 0f, start, 1f / span, rnd.nextInt(6) == 0 ? 0.7f : 1f,
                        0f, 0f, rnd.nextInt(), rnd.nextInt(), rnd.nextInt(4));
                p = start + span;
            }
            cases.add(segs);
        }
        for (ShaderGradient[] segs : cases) {
            float uLo = Float.MAX_VALUE, uHi = -Float.MAX_VALUE;
            for (ShaderGradient s : segs) {
                uLo = Math.min(uLo, s.gradB()[1]);
                uHi = Math.max(uHi, s.gradB()[1] + 1f / s.gradB()[2]);
            }
            if (!Float.isFinite(uHi)) uHi = uLo + 1f;
            float pad = Math.max(1e-6f, 0.004f * (uHi - uLo));
            float[][] ranges = {{uLo - pad, uHi + pad}, {uLo + (uHi - uLo) * 0.3f, uLo + (uHi - uLo) * 0.31f}, {uLo - 5f, uLo - 4f}};
            for (float[] r : ranges) {
                float lo = r[0], step = (r[1] - r[0]) / GradientRamp.CELLS;
                GradientRamp.index(segs, segs.length, lo, step, onlyA, exactA, events);
                for (int c = 0; c < GradientRamp.CELLS; c++) GradientRamp.indexCell(segs, segs.length, lo, step, c, onlyB, exactB);
                assertTrue(java.util.Arrays.equals(onlyA, onlyB) && java.util.Arrays.equals(exactA, exactB),
                        segs.length + " 区間・範囲 " + lo + "〜" + r[1] + " の索引");
            }
        }
    }

    /**
     * 同じ色の並びを違う停止点の書き方で書いた勾配は同じ画素（WPT の {@code css-images/gradient-move-stops}）。表が区間の連なり全体の範囲を升に分けて
     * 補っていた間は、最後の区間の有無で升の境目がずれ、同じ区間の同じ位置の色が丸めで 1 違った（M3g-4 で入れ、M3g の完了ゲートで直した）。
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

    /** 被覆率と強さは区間ごとに掛ける（2 つの区間が重なる縁の画素も、区間ごとの描画〈GPU と同じ〉と同じ色）。 */
    @Test
    void coverageIsAppliedPerSegment() {
        List<ShaderGradient> segs = Gradients.shaderGradients(CssGradient.parse(SAMPLES.get(0)), TILE, 800, 600, 16, 16);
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
        List<ShaderGradient> segs = Gradients.shaderGradients(CssGradient.parse(SAMPLES.get(6)), TILE, 800, 600, 16, 16);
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
