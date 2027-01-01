package io.github.bulixengine.test_support.renderer_checks;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.extension.HostDrawing;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ErrorReport;
import io.github.bulixengine.host.View;
import io.github.bulixengine.platform.GpuApi;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * 画像の GPU のテクスチャを同じエンジンのビューが分け合うこと（BX-396）と、描き手が返す GPU のテクスチャ（計画書 §1.2 の 31）を、実機の GL と
 * Vulkan へ同じ検査で通す。絵は CPU の描画器と比べる。
 */
public abstract class SharedImagesOnGpuContract {
    private static final int W = 160, H = 120;

    protected abstract GpuApi api();

    /** 描き終えた後に、検証の層などの知らせが無いか確かめる（既定は何もしない）。 */
    protected void check() {
    }

    private static SurfaceImage[] images(int n, int size) {
        SurfaceImage[] all = new SurfaceImage[n];
        for (int i = 0; i < n; i++) {
            int[] px = new int[size * size];
            for (int k = 0; k < px.length; k++) px[k] = 0xFF000000 | (i * 37 & 0xFF) << 16 | (k / size * 11 & 0xFF) << 8 | k % size * 13 & 0xFF;
            all[i] = SurfaceImage.of(size, size, px);
        }
        return all;
    }

    /** {@code from} から {@code to} の前までの画像を、元の大きさのまま並べた頁。 */
    private static String page(int from, int to, int size) {
        StringBuilder sb = new StringBuilder("<body style='margin:0;background:#fff'><div id=r>");
        return sb.append(tiles(from, to, size)).append("</div>").toString();
    }

    private static String tiles(int from, int to, int size) {
        StringBuilder sb = new StringBuilder();
        for (int i = from; i < to; i++) sb.append("<img src='t:").append(i).append("' style='float:left;width:").append(size).append("px;height:").append(size).append("px'>");
        return sb.toString();
    }

    private View open(BulixEngine engine, String html, SurfaceImage[] images, boolean gpu) {
        View.Builder b = engine.createView().html(html).size(W, H).manualTime().images(s -> images[Integer.parseInt(s.substring(2))]);
        if (gpu) b.target(BulixEngine.Target.GPU).gpu(api());
        return build(b);
    }

    private static View build(View.Builder b) {
        try {
            return b.build();
        } catch (IllegalStateException | LinkageError e) {
            Assumptions.abort("GPU unavailable in this environment: " + e);
            return null;
        }
    }

    private static long gpuImages(BulixEngine engine) {
        return engine.budget().usage().categories().get("gpu.images");
    }

    @Test
    void viewsOfOneEngineShareTheTexturesOfAnImage() {
        SurfaceImage[] images = images(6, 40);
        long all = 6L * 40 * 40 * 4;
        try (BulixEngine engine = BulixEngine.builder().build()) {
            View cpu = open(engine, page(0, 6, 40), images, false);
            cpu.frame(0, true);
            int[] want = cpu.pixels().clone();
            List<View> views = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                View v = open(engine, page(0, 6, 40), images, true);
                views.add(v);
                v.frame(0, true);
                assertArrayEquals(want, v.pixels(), i + " 枚目のビュー");
                assertEquals(all, gpuImages(engine), (i + 1) + " ビュー: 1 枚分だけ持つ");
            }
            assertEquals(all, engine.budget().usage().categories().get("cpu.images"), "描ける画素も 1 枚分");
            views.remove(0).close(); // 送ったビューが先に閉じる
            for (View v : views) {
                for (int k = 1; k <= 5; k++) v.frame(k * 16L, true);
                assertArrayEquals(want, v.pixels(), "残ったビューはそのまま描ける");
            }
            assertEquals(all, gpuImages(engine));
            for (View v : views) v.close();
            assertEquals(0, gpuImages(engine), "最後のビューが閉じれば放す");
            cpu.close();
            assertEquals(0, engine.budget().usage().categories().get("cpu.images"));
        }
        check();
    }

    /** 1 回の描く命令が貼れる枚数（8）を超える画像が、間の図形と重なり合っても、描く順と画素は同じ（BX-371 ③）。 */
    @Test
    void moreImagesThanOneDrawHoldsKeepTheirOrder() {
        SurfaceImage[] images = images(21, 24);
        StringBuilder html = new StringBuilder("<body style='margin:0;background:#fff'><style>*{position:absolute}img{width:24px;height:24px}</style>");
        for (int i = 0; i < 90; i++) {
            int x = i * 29 % 130, y = i * 17 % 90;
            html.append("<img src='t:").append(i * i % 21).append("' style='left:").append(x).append("px;top:").append(y).append("px'>");
            if (i % 3 == 0) html.append("<div style='width:20px;height:9px;background:#").append(100 + i * 9).append(";left:").append(x + 9).append("px;top:").append(y + 9).append("px'></div>");
        }
        try (BulixEngine engine = BulixEngine.builder().build()) {
            View cpu = open(engine, html.toString(), images, false), gpu = open(engine, html.toString(), images, true);
            cpu.frame(0, true);
            for (int k = 0; k < 4; k++) {
                gpu.frame(k * 16L, true);
                assertArrayEquals(cpu.pixels(), gpu.pixels(), "フレーム " + k);
            }
            gpu.close();
            cpu.close();
        }
        check();
    }

    /** 低メモリの知らせ: 描いている画像は残し、描いていない画像だけを放す。 */
    @Test
    void trimReleasesOnlyTheImagesNoViewDraws() {
        SurfaceImage[] images = images(12, 40);
        long one = 40L * 40 * 4;
        try (BulixEngine engine = BulixEngine.builder().build()) {
            View v = open(engine, page(0, 8, 40), images, true);
            v.frame(0, true);
            v.window().getDocument().getElementById("r").setInnerHTML(tiles(8, 12, 40));
            for (int k = 1; k <= 20; k++) v.frame(k * 16L, true);
            int[] want = v.pixels().clone();
            engine.budget().trim();
            for (int k = 21; k <= 24; k++) v.frame(k * 16L, true);
            assertEquals(4 * one, gpuImages(engine), "描いている 4 枚だけ");
            assertEquals(4 * one, engine.budget().usage().categories().get("cpu.images"));
            assertArrayEquals(want, v.pixels());
            v.window().getDocument().getElementById("r").setInnerHTML(tiles(0, 8, 40));
            v.frame(25 * 16L, true);
            View cpu = open(engine, page(0, 8, 40), images, false);
            cpu.frame(0, true);
            assertArrayEquals(cpu.pixels(), v.pixels(), "放した画像も、また描ける");
            cpu.close();
            v.close();
        }
        check();
    }

    /** 2 つのビューを別々のスレッドから同時に描き、画像を出し入れする（送る・分け合う・放すが重なる）。 */
    @Test
    void viewsDrawingOnDifferentThreadsKeepTheRightPictures() throws Exception {
        int size = 20, n = 90, shown = 48;
        SurfaceImage[] images = images(n, size);
        try (BulixEngine engine = BulixEngine.builder().build()) {
            View cpu = open(engine, page(0, shown, size), images, false);
            int[][] want = new int[7][];
            for (int k = 0; k < want.length; k++) {
                cpu.window().getDocument().getElementById("r").setInnerHTML(tiles(k * 7, k * 7 + shown, size));
                cpu.frame(k * 16L, true);
                want[k] = cpu.pixels().clone();
            }
            View a = open(engine, page(0, shown, size), images, true), b = open(engine, page(0, shown, size), images, true);
            CountDownLatch start = new CountDownLatch(1);
            CompletableFuture<Void> fa = CompletableFuture.runAsync(() -> drive(a, start, want, 1, shown, size));
            CompletableFuture<Void> fb = CompletableFuture.runAsync(() -> drive(b, start, want, 3, shown, size));
            start.countDown();
            fa.get(60, TimeUnit.SECONDS);
            fb.get(60, TimeUnit.SECONDS);
            a.close();
            b.close();
            assertEquals(0, gpuImages(engine));
            cpu.close();
        }
        check();
    }

    private static void drive(View v, CountDownLatch start, int[][] want, int step, int shown, int size) {
        try {
            start.await();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        for (int i = 0; i < 28; i++) {
            int k = i * step % want.length;
            v.window().getDocument().getElementById("r").setInnerHTML(tiles(k * 7, k * 7 + shown, size));
            v.frame(i * 16L, true);
            assertArrayEquals(want[k], v.pixels(), "フレーム " + i);
        }
    }

    /** 計画書 §1.2 の 31: 描き手が返した GPU のテクスチャ（同じエンジンの別のビューの絵）を貼る。 */
    @Test
    void aTextureReturnedByAnElementRendererIsDrawn() {
        String inner = "<body style='margin:0;background:#2060a0'><div style='width:20px;height:12px;background:#e0a020'></div>"
                + "<div style='width:9px;height:9px;background:#10d040;margin-left:30px'></div>";
        String outer = "<body style='margin:0;background:#fff'><x-item style='display:block;width:48px;height:32px;margin:8px'></x-item>";
        try (BulixEngine engine = BulixEngine.builder().build()) {
            View source = build(engine.createView().html(inner).size(48, 32).manualTime().target(BulixEngine.Target.GPU).gpu(api()));
            View copy = build(engine.createView().html(inner).size(48, 32).manualTime());
            source.frame(0, true);
            copy.frame(0, true);
            SurfaceImage picture = SurfaceImage.of(48, 32, copy.pixels().clone());
            List<ErrorReport> errors = new ArrayList<>();
            Extension texture = ctx -> ctx.elements().define("x-item").renderer(s -> HostDrawing.texture(source.texture().orElseThrow().handle(), 48, 32)).register();
            Extension pixels = ctx -> ctx.elements().define("x-item").renderer(s -> HostDrawing.pixels(picture)).register();
            View want = build(engine.createView().html(outer).size(W, H).manualTime().extension(pixels));
            View got = build(engine.createView().html(outer).size(W, H).manualTime().extension(texture).onError(errors::add)
                    .target(BulixEngine.Target.GPU).gpu(api()));
            want.frame(0, true);
            for (int i = 0; i < 6; i++) {
                got.frame(i * 16L, true);
                assertArrayEquals(want.pixels(), got.pixels(), "フレーム " + i);
            }
            // 元のビューが描き直した（別のテクスチャになってもよい）後の絵も貼る
            source.window().getDocument().getBody().setAttribute("style", "margin:0;background:#a02060");
            source.frame(16, true);
            got.frame(6 * 16L, true);
            assertEquals(0xFFA02060, got.pixels()[(8 + 30) * W + 8 + 2], "新しい絵の地の色");
            assertFalse(java.util.Arrays.equals(want.pixels(), got.pixels()));
            assertTrue(errors.isEmpty(), errors.toString());
            got.close();
            want.close();
            copy.close();
            source.close();
        }
        check();
    }
}
