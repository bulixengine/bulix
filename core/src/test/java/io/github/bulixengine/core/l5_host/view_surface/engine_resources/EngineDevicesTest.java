package io.github.bulixengine.core.l5_host.view_surface.engine_resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.EngineSurface;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * エンジンの GPU の装置（BX-362C）: 同じエンジンの GPU のビューは 1 つの装置を分け合い、ビューを閉じても装置は残り、エンジンを閉じると
 * 子のビューの後に壊す。GL（core-lwjgl）で確かめる。Vulkan は {@code :core-vulkan} の {@code VkSharedDeviceTest}。
 */
class EngineDevicesTest {

    private static final String PAGE = "<body style='margin:0;background:#2040a0'><div style='width:20px;height:10px;background:#e0a020'></div></body>";

    private static View gpuView(BulixEngine engine) {
        try {
            return engine.createView().html(PAGE).size(32, 24).target(BulixEngine.Target.GPU).gpu(GpuApi.GL).build();
        } catch (IllegalStateException | LinkageError e) {
            Assumptions.abort("GPU unavailable in this environment: " + e);
            return null;
        }
    }

    private static EngineDevices devices(View v) {
        return ((EngineSurface) v).engineResources().devices();
    }

    @Test
    void gpuViewsOfOneEngineShareOneDeviceThatOutlivesTheViews() {
        BulixEngine engine = BulixEngine.builder().build();
        try {
            View a = gpuView(engine);
            View b = gpuView(engine);
            EngineDevices d = devices(a);
            assertEquals(1, d.count(), "2 つの GPU のビューで装置は 1 つ");
            a.frame(0, true);
            b.frame(0, true);
            assertEquals(0xFF2040A0, b.pixels()[31], "2 つ目のビューも共有の装置の上で描ける（右上は地の色）");
            assertEquals(0xFFE0A020, b.pixels()[0], "左上は箱の色");
            a.close();
            b.frame(16, true);
            assertEquals(0xFFE0A020, b.pixels()[0], "片方を閉じても装置は残り、もう片方は描ける");
            View c = gpuView(engine);
            assertEquals(1, d.count(), "後から作ったビューも同じ装置");
            c.close();
        } finally {
            engine.close();
        }
        assertThrows(IllegalStateException.class, () -> engine.createView().html(PAGE).target(BulixEngine.Target.GPU).gpu(GpuApi.GL).build(),
                "閉じたエンジンには作れない");
    }

    @Test
    void closingTheEngineClosesItsDeviceAfterItsViews() {
        BulixEngine engine = BulixEngine.builder().build();
        View a = gpuView(engine);
        a.frame(0, true);
        EngineDevices d = devices(a);
        engine.close();
        assertTrue(a.isClosed(), "子のビューを先に閉じる");
        assertEquals(0, d.count(), "装置を壊して手放した");
        assertThrows(IllegalStateException.class, () -> d.device(null), "閉じた後は開かない");
    }

    @Test
    void softwareViewsOpenNoDevice() {
        try (BulixEngine engine = BulixEngine.builder().build(); View v = engine.createView().html(PAGE).size(16, 16).build()) {
            v.frame(0, true);
            assertEquals(0, devices(v).count());
        }
    }
}
