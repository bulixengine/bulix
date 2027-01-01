package io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.SoftwareRendering;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.ClipPath;
import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.PathEdges;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ClipShape;
import io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHit;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import org.junit.jupiter.api.Test;

/**
 * BX-323B ②: 96 辺を超える {@code clip-path} の多角形・パスは、辺を間引かずにラスタの覆い率（{@code ClipCoverage}）で切る。以前は算出値を作るときに
 * パスの許容誤差を 64px まで広げ、それでも越えれば頂点を間引いてシェーダーの uniform の 96 本に収め、形を変えた（櫛の歯が消える・円が角張る）。
 * GPU の描画器はその層を CPU の層で描き、CPU と同じ画素になる。当たり判定も間引かない辺で測る。
 */
class ClipPathRasterTest {
    private static final int W = 200, H = 200;
    private static final int BLUE = 0xFF3366CC, WHITE = 0xFFFFFFFF;
    private static final int TEETH = 50;

    /** 幅 2px の歯 50 本の櫛（202 辺）: 歯は x = 4i〜4i+2 で上端 0、歯の間は y = 80 まで。 */
    private static String comb() {
        StringBuilder sb = new StringBuilder("polygon(0px 100px");
        for (int i = 0; i < TEETH; i++) {
            int x = i * 4;
            sb.append(", ").append(x).append("px 0px, ").append(x + 2).append("px 0px, ")
                    .append(x + 2).append("px 80px, ").append(x + 4).append("px 80px");
        }
        return sb.append(", 200px 100px)").toString();
    }

    private static String html(String clip) {
        return "<html><body style='margin:0;background:#fff'><div id='target' style='width:200px;height:200px;background:#36c;clip-path:"
                + clip + "'></div></body></html>";
    }

    private static int[] render(String clip) {
        try (StandaloneHost v = new StandaloneHost(html(clip), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f).clearColor(WHITE)) {
            v.frame(1000, b, true);
            return b.pixmap().pixels().clone();
        }
    }

    /** 多角形は頂点を間引かず、辺の数のまま持つ。96 本を越えればラスタで切る印が立つ。 */
    @Test
    void aPolygonKeepsEveryEdge() {
        ClipShape.Context ctx = ClipShape.Context.of(new float[]{0, 0, 200, 200}, new float[]{0, 0, 200, 200}, new float[]{0, 0, 200, 200}, new float[4], null);
        ClipShape shape = ClipShape.of(ClipPath.parse(comb()), ctx);
        assertEquals(TEETH * 4 + 2, shape.data().length / 4, "辺の数");
        assertTrue(shape.rasterized(), "96 本を越える多角形はラスタで切る");
        ClipShape small = ClipShape.of(ClipPath.parse("polygon(0 0, 100% 0, 50% 100%)"), ctx);
        assertFalse(small.rasterized(), "少ない辺は距離で切る（GPU のシェーダーと同じ式）");
    }

    /** 大きな円の弧は許容誤差 0.25px のまま平らにする（以前は 96 本に収めるため 1px まで広げ、円が角張った）。 */
    @Test
    void aLargeArcIsFlattenedAtTheFineTolerance() {
        float r = 1000f;
        float[] e = PathEdges.ofPathData("M 0 1000 A 1000 1000 0 1 0 2000 1000 A 1000 1000 0 1 0 0 1000 Z");
        assertTrue(e.length / 4 > ClipShape.MAX_EDGES, "辺の数: " + e.length / 4);
        float worst = 0f;
        for (int i = 0; i + 3 < e.length; i += 4) {
            float mx = (e[i] + e[i + 2]) / 2f - 1000f, my = (e[i + 1] + e[i + 3]) / 2f - 1000f;
            if (Math.hypot(e[i + 2] - e[i], e[i + 3] - e[i + 1]) < 1e-3) continue;
            worst = Math.max(worst, r - (float) Math.hypot(mx, my)); // 弦の中点の円からの深さ（矢高）
        }
        assertTrue(worst <= 0.26f, "弦の矢高は許容誤差 0.25px まで: " + worst);
    }

    /** 櫛の歯は全部残り、歯の間は切られる（以前は頂点を間引いて歯が崩れた）。 */
    @Test
    void everyToothOfACombSurvives() {
        int[] px = render(comb());
        for (int i = 0; i < TEETH; i++) {
            assertEquals(BLUE, px[40 * W + i * 4 + 1], "歯 " + i);
            assertEquals(WHITE, px[40 * W + i * 4 + 3], "歯の間 " + i);
        }
        assertEquals(BLUE, px[90 * W + 100], "櫛の背");
        assertEquals(WHITE, px[150 * W + 100], "多角形の外");
    }

    /** 塗りの規則: 同じ向きの 2 つの輪は nonzero で埋まり、evenodd で内側が抜ける（辺はそれぞれ 160 本）。 */
    @Test
    void theFillRuleHoldsForARasterizedPath() {
        String rings = ring(20, 180) + ring(60, 140);
        int[] nonzero = render("path(nonzero, \"" + rings + "\")");
        int[] evenodd = render("path(evenodd, \"" + rings + "\")");
        assertEquals(BLUE, nonzero[100 * W + 100], "nonzero は内側も塗る");
        assertEquals(WHITE, evenodd[100 * W + 100], "evenodd は内側が抜ける");
        assertEquals(BLUE, nonzero[100 * W + 40], "外の輪の中");
        assertEquals(BLUE, evenodd[100 * W + 40], "外の輪の中");
        assertEquals(WHITE, evenodd[10 * W + 10], "輪の外");
    }

    /** 辺を 1 辺あたり 40 個に刻んだ時計回りの正方形 {@code [a, b]²}。 */
    private static String ring(int a, int b) {
        StringBuilder sb = new StringBuilder("M " + a + " " + a);
        int n = 40;
        float step = (b - a) / (float) n;
        for (int i = 1; i <= n; i++) sb.append(" L ").append(a + step * i).append(' ').append(a);
        for (int i = 1; i <= n; i++) sb.append(" L ").append(b).append(' ').append(a + step * i);
        for (int i = 1; i <= n; i++) sb.append(" L ").append(b - step * i).append(' ').append(b);
        for (int i = 1; i < n; i++) sb.append(" L ").append(a).append(' ').append(b - step * i);
        return sb.append(" Z ").toString();
    }

    /**
     * 96 辺の正多角形（距離で切る）と、同じ形の辺の 1 本に頂点を 1 つ足した 97 辺（ラスタで切る）は、同じ位置で切る: 縁の画素の差は小さく、
     * 覆った面積はほぼ同じ（ラスタの座標が半画素ずれると、縁の画素が全て半分ずつ変わる）。
     */
    @Test
    void theRasterMaskMatchesTheDistanceClipAtTheThreshold() {
        int[] sdf = render(regular(false));
        int[] raster = render(regular(true));
        long areaSdf = 0, areaRaster = 0;
        int worst = 0;
        for (int i = 0; i < W * H; i++) {
            int a = 0xFF - (sdf[i] & 0xFF), b = 0xFF - (raster[i] & 0xFF); // 青の成分の減りが覆い率に比例する（白 255・#36c は 0xCC）
            areaSdf += a;
            areaRaster += b;
            worst = Math.max(worst, Math.abs((sdf[i] >>> 16 & 0xFF) - (raster[i] >>> 16 & 0xFF)));
        }
        assertTrue(worst <= 64, "縁の画素の差（赤の成分）: " + worst);
        assertTrue(Math.abs(areaSdf - areaRaster) <= areaSdf / 200, "覆った面積: " + areaSdf + " / " + areaRaster);
    }

    /** 中心 (100.3, 100.7)・半径 70.4 の 96 角形。{@code extra} なら最初の辺の中点に頂点を足す（形は同じで 97 辺）。 */
    private static String regular(boolean extra) {
        StringBuilder sb = new StringBuilder("polygon(");
        for (int i = 0; i < 96; i++) {
            double a0 = 2 * Math.PI * i / 96, a1 = 2 * Math.PI * (i + 1) / 96;
            double x0 = 100.3 + 70.4 * Math.cos(a0), y0 = 100.7 + 70.4 * Math.sin(a0);
            if (i > 0) sb.append(", ");
            sb.append(String.format(java.util.Locale.ROOT, "%.4fpx %.4fpx", x0, y0));
            if (extra && i == 0) {
                double x1 = 100.3 + 70.4 * Math.cos(a1), y1 = 100.7 + 70.4 * Math.sin(a1);
                sb.append(String.format(java.util.Locale.ROOT, ", %.4fpx %.4fpx", (x0 + x1) / 2, (y0 + y1) / 2));
            }
        }
        return sb.append(')').toString();
    }

    /** 当たり判定も間引かない辺で測る: 歯の上は箱に当たり、歯の間は下へ抜ける。 */
    @Test
    void hitTestingFollowsEveryTooth() {
        try (StandaloneHost v = new StandaloneHost(html(comb()), W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend b = new SoftwareRenderBackend(W, H, 1f)) {
            v.frame(1000, b, true);
            for (int i = 0; i < TEETH; i++) {
                SceneHit on = v.ui().hitTest(i * 4 + 1.5, 40), off = v.ui().hitTest(i * 4 + 3.5, 40);
                assertEquals("target", on == null ? null : on.baseId(), "歯 " + i);
                assertFalse(off != null && "target".equals(off.baseId()), "歯の間 " + i);
            }
        }
    }

    /** GPU の描画器は uniform に収まらない図形の層を CPU の層で描き、CPU の描画器と同じ画素になる。 */
    @Test
    void theGpuRendererDrawsTheSameRasterClip() {
        io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend gl;
        try {
            gl = io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends.gl(W, H, 1f);
        } catch (Throwable t) {
            org.junit.jupiter.api.Assumptions.abort("OpenGL を使えない: " + t);
            return;
        }
        try {
            String html = html(comb());
            SoftwareRendering.renderHtml(html, W, H, 10_000L, gl);
            SoftwareRenderBackend ref = SoftwareRendering.renderHtml(html, W, H, 1f, 10_000L);
            for (int i = 0; i < TEETH; i++) {
                for (int dx = 0; dx < 4; dx++) {
                    int x = i * 4 + dx;
                    assertEquals(ref.pixmap().get(x, 40), gl.pixmap().get(x, 40), "(" + x + ", 40)");
                }
            }
            assertEquals(BLUE, gl.pixmap().get(1, 40) | 0xFF000000, "歯");
            assertEquals(WHITE, gl.pixmap().get(3, 40) | 0xFF000000, "歯の間");
        } finally {
            gl.close();
        }
    }
}
