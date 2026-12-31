package io.github.bulixengine.vulkan.gpu_device;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.platform.gpu.GpuContext;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.vulkan.VkBackendProvider;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * エンジンの Vulkan の装置（BX-362C）: 同じエンジンの Vulkan のビューは 1 つの {@link VkContext} を分け合い、別々のスレッドから同時に
 * 描いてもキューの送出は装置の鍵で直列になる。描画器は装置を壊さず、装置はエンジン（ここでは装置の持ち主）が最後に壊す。
 */
class VkSharedDeviceTest {

    private static final String PAGE = "<body style='margin:0;background:#2040a0'><div style='width:20px;height:10px;background:#e0a020'></div></body>";

    @Test
    void viewsOfOneEngineDrawConcurrentlyOnTheSharedDevice() throws Exception {
        BulixEngine engine = BulixEngine.builder().build();
        try {
            View a = build(engine), b = build(engine);
            CountDownLatch start = new CountDownLatch(1);
            CompletableFuture<int[]> fa = CompletableFuture.supplyAsync(() -> drive(a, start));
            CompletableFuture<int[]> fb = CompletableFuture.supplyAsync(() -> drive(b, start));
            start.countDown();
            for (int[] px : new int[][]{fa.get(60, TimeUnit.SECONDS), fb.get(60, TimeUnit.SECONDS)}) {
                assertEquals(0xFFE0A020, px[0], "左上は箱の色");
                assertEquals(0xFF2040A0, px[31], "右上は地の色");
            }
        } finally {
            engine.close();
        }
    }

    /** 40 フレームを描き、最後の画素を返す（2 つのビューの描画器が同じキューへ交互に送る）。 */
    private static int[] drive(View v, CountDownLatch start) {
        try {
            start.await();
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        for (int i = 0; i < 40; i++) v.frame(i * 16L, true);
        return v.pixels().clone();
    }

    @Test
    void backendsOnTheSharedDeviceDoNotDestroyIt() {
        GpuBackendProvider vk = new VkBackendProvider();
        Assumptions.assumeTrue(vk.available(), "Vulkan のローダが無い");
        GpuContext device;
        try {
            device = vk.openContext();
        } catch (RuntimeException | LinkageError e) {
            Assumptions.abort("Vulkan unavailable in this environment: " + e);
            return;
        }
        VkContext ctx = (VkContext) device;
        try (RenderBackend one = GpuBackends.open(vk, 32, 24, 1f, null, device);
             RenderBackend two = GpuBackends.open(vk, 32, 24, 1f, null, device)) {
            new StandaloneHost(PAGE, 32, 24).frame(0, one, true);
            new StandaloneHost(PAGE, 32, 24).frame(0, two, true);
            assertEquals(one.pixmap().pixels()[0], two.pixmap().pixels()[0]);
        }
        assertFalse(ctx.isClosed(), "描画器を閉じても装置は残る（エンジンの持ち物）");
        device.close();
        assertTrue(ctx.isClosed(), "持ち主が壊す");
        device.close(); // 2 度目は何もしない
    }

    private static View build(BulixEngine engine) {
        try {
            return engine.createView().html(PAGE).size(32, 24).target(BulixEngine.Target.GPU).gpu(GpuApi.VULKAN).build();
        } catch (IllegalStateException | LinkageError e) {
            Assumptions.abort("GPU unavailable in this environment: " + e);
            return null;
        }
    }
}
