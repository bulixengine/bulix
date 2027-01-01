package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Random;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * スクロールしたコンテナの中身を保つ層（BX-313F。補間の層と同じ置き場・簿記）にし、スクロールでは層を重ねる位置を変える（窓がタイルを越えたら
 * 画素をずらして入った帯だけ描く）描画が、同じ状態を一から描いた描画器と同じ画素になること（GL）。
 */
class RetainedScrollTest {
    private static final int W = 420, H = 420;

    private static String html(String containerStyle) {
        StringBuilder rows = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            rows.append("<div class=\"row\" id=\"r").append(i).append("\">row ").append(i).append(" some text ").append(i * 37 % 91).append("</div>");
        }
        return "<style>body{margin:0;font-size:13px;background:#123}.row{height:22px;margin:2px;padding:2px 6px;background:#eef;color:#223;border:1px solid #99a;"
                + "border-radius:4px}.row:nth-child(3n){background:#fed}"
                + "#outer{position:absolute;left:60px;top:90px;width:220px;height:200px;overflow-y:auto;background:#ccd;" + containerStyle + "}</style>"
                + "<div id=\"outer\">" + rows + "</div><div style=\"position:absolute;left:300px;top:20px;width:80px;height:60px;background:#c33\">side</div>";
    }

    private static void requireGl() {
        try (GpuRenderBackend g = GpuBackends.gl(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
    }

    /** {@code steps} 回ランダムに上下へスクロールし、{@code every} フレームごとに一から描いた描画器と比べた最大差を返す（層を使った数も確かめる）。 */
    private static int run(String html, long seed, int steps, int every) {
        StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
        try (GpuRenderBackend g = GpuBackends.gl(W, H)) {
            Random rnd = new Random(seed);
            long now = 1000;
            view.frame(now, g, true);
            view.mouseMove(150, 180);
            int worst = 0;
            for (int step = 0; step < steps; step++) {
                view.scroll(0, rnd.nextInt(5) - 2); // 上下に 0〜2 目盛り
                now += 16;
                view.frame(now, g, true);
                if (step % every != every - 1) continue;
                int[] kept = g.pixmap().pixels().clone();
                try (GpuRenderBackend fresh = GpuBackends.gl(W, H)) {
                    view.frame(now, fresh, true);
                    int[] f = fresh.pixmap().pixels();
                    int d = maxDiff(kept, f);
                    if (d > 0) System.out.println("RETAIN-DIFF seed " + seed + " step " + step + " " + bbox(kept, f));
                    worst = Math.max(worst, d);
                }
            }
            GpuRenderBackend gpu = g;
            assertTrue(gpu.retainedComposites() > 0, "中身の層を重ねた");
            assertTrue(gpu.retainedLayerRedraws() * 4 < steps, "スクロールのたびに中身を描き直していない: redraws " + gpu.retainedLayerRedraws()
                    + " shifts " + gpu.retainedLayerShifts());
            return worst;
        } finally {
            view.close();
        }
    }

    private static String bbox(int[] a, int[] b) {
        int x0 = W, y0 = H, x1 = -1, y1 = -1, n = 0;
        for (int i = 0; i < a.length; i++) {
            if (a[i] != b[i]) { n++; x0 = Math.min(x0, i % W); x1 = Math.max(x1, i % W); y0 = Math.min(y0, i / W); y1 = Math.max(y1, i / W); }
        }
        int[] hist = new int[8];
        StringBuilder worst = new StringBuilder();
        int wv = 0;
        for (int i = 0; i < a.length; i++) {
            int d = 0;
            for (int sh = 0; sh < 32; sh += 8) d = Math.max(d, Math.abs(((a[i] >>> sh) & 0xFF) - ((b[i] >>> sh) & 0xFF)));
            hist[d == 0 ? 0 : d <= 1 ? 1 : d <= 2 ? 2 : d <= 4 ? 3 : d <= 8 ? 4 : d <= 16 ? 5 : d <= 32 ? 6 : 7]++;
            if (d > wv) { wv = d; worst = new StringBuilder(" worst " + d + " at (" + i % W + "," + i / W + ") " + Integer.toHexString(a[i]) + " vs " + Integer.toHexString(b[i])); }
        }
        return "hist[0,1,2,<=4,<=8,<=16,<=32,>32]=" + java.util.Arrays.toString(hist) + worst + " bbox (" + x0 + "," + y0 + ")-(" + x1 + "," + y1 + ") pixels " + n + " example " + Integer.toHexString(a[y0 * W + x0]) + " vs " + Integer.toHexString(b[y0 * W + x0]);
    }

    private static int maxDiff(int[] a, int[] b) {
        int max = 0;
        for (int i = 0; i < a.length; i++) {
            for (int sh = 0; sh < 32; sh += 8) max = Math.max(max, Math.abs(((a[i] >>> sh) & 0xFF) - ((b[i] >>> sh) & 0xFF)));
        }
        return max;
    }

    @Test
    void retainedScrollMatchesAFreshRendererForASquareContainer() {
        requireGl();
        for (long seed : new long[]{1, 2, 3}) assertEquals(0, run(html(""), seed, 60, 6), "seed " + seed);
    }

    @Test
    void contentChangesWhileTheWindowShiftsMatchAFreshRenderer() {
        requireGl();
        // ホバーで中身の行が変わるフレームに窓もずれる: 画素をずらしてから、中身の違いと出た帯を描く（BX-313K。以前は中身が変われば層の全部）
        assertEquals(0, run(html("").replace("</style>", ".row:hover{background:#f80}</style>"), 5, 60, 3));
        // 流れのブロックのコンテナで、ホバーの行が変形して重ねの文脈になる（位置指定の段へ出る子孫を中身と続けて描く）
        String block = html("").replace("#outer{position:absolute;left:60px;top:90px;", "#outer{margin:90px 0 0 60px;")
                .replace("</style>", ".row:hover{background:#8cf;transform:translateX(4px)}</style>");
        assertEquals(0, run(block, 6, 60, 3));
    }

    @Test
    void retainedScrollMatchesAFreshRendererForARoundedContainer() {
        requireGl();
        // 以前は丸い切り取りの角で、層に溜めてから切る場合と項目ごとに切る場合の差（数十）を許した。今は一から描いた描画器も同じ層割り
        assertEquals(0, run(html("border-radius:18px;border:3px solid #446;"), 4, 60, 6));
    }
}
