package io.github.bulixengine.platform.gpu;

import static org.junit.jupiter.api.Assertions.assertSame;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.FaultyGpuDevice;
import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.platform.gpu.HostTurn;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.HostGpu;

import io.github.bulixengine.host.BulixEngine;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/** BX-108: API 中立のホストデバイス指定 {@link HostGpu}。値の検証と、{@code gpu()} との食い違いの拒否。 */
class HostGpuTest {

    /** 呼ばれないはずの番（装置に触れる前に決まる検査だけなので）。 */
    private static final HostTurn TURN = work -> { throw new AssertionError("番を求めた"); };
    private static final String PAGE = "<body style=\"margin:0;background:#2040a0\"></body>";

    @Test
    void openGlCarriesTheTurnAndReportsGl() {
        HostGpu h = HostGpu.openGl(TURN);
        assertEquals(GpuApi.GL, h.api());
        assertSame(TURN, h.turn());
        assertEquals(HostGpu.openGl(TURN), h);
    }

    @Test
    void vulkanCarriesAllHandlesAndReportsVulkan() {
        HostGpu h = HostGpu.vulkan(1, 2, 3, 4, 5, TURN);
        assertEquals(GpuApi.VULKAN, h.api());
        var v = (HostGpu.Vulkan) h;
        assertEquals(1, v.instance());
        assertEquals(2, v.physicalDevice());
        assertEquals(3, v.device());
        assertEquals(4, v.queueFamily());
        assertEquals(5, v.queue());
        assertSame(TURN, h.turn());
    }

    @Test
    void aHostDeviceCarriesTheDeviceAndReportsHost() {
        GpuDevice device = new FaultyGpuDevice(new Faults());
        HostGpu h = HostGpu.device(device, TURN);
        assertEquals(GpuApi.HOST, h.api());
        assertSame(device, ((HostGpu.Device) h).device());
        assertSame(TURN, h.turn());
    }

    @Test
    void zeroHandlesAndNegativeQueueFamilyAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> HostGpu.vulkan(0, 2, 3, 0, 5, TURN));
        assertThrows(IllegalArgumentException.class, () -> HostGpu.vulkan(1, 0, 3, 0, 5, TURN));
        assertThrows(IllegalArgumentException.class, () -> HostGpu.vulkan(1, 2, 0, 0, 5, TURN));
        assertThrows(IllegalArgumentException.class, () -> HostGpu.vulkan(1, 2, 3, 0, 0, TURN));
        assertThrows(IllegalArgumentException.class, () -> HostGpu.vulkan(1, 2, 3, -1, 5, TURN));
        assertDoesNotThrow(() -> HostGpu.vulkan(1, 2, 3, 0, 5, TURN), "queueFamily 0 は有効");
    }

    @Test
    void hostDeviceRejectsNull() {
        assertThrows(NullPointerException.class, () -> BulixEngine.html(PAGE).hostDevice((HostGpu) null));
        assertThrows(NullPointerException.class, () -> HostGpu.openGl(null));
        assertThrows(NullPointerException.class, () -> HostGpu.vulkan(1, 2, 3, 0, 5, null));
        assertThrows(NullPointerException.class, () -> HostGpu.device(null, TURN));
    }

    @Test
    void gpuApiThatContradictsTheHostIsRefusedInsteadOfFallingBack() {
        // ハンドルは偽物。食い違いはデバイスに触れる前に判定されるので、GPU の無い環境でも検査できる
        var vkHost = HostGpu.vulkan(1, 2, 3, 0, 5, TURN);
        var glHost = HostGpu.openGl(TURN);
        var e1 = assertThrows(IllegalStateException.class, () -> BulixEngine.html(PAGE)
                .target(BulixEngine.Target.GPU).gpu(GpuApi.GL).hostDevice(vkHost).build());
        assertTrue(e1.getMessage().contains("VULKAN") && e1.getMessage().contains("GL"), e1.getMessage());
        assertThrows(IllegalStateException.class, () -> BulixEngine.html(PAGE)
                .target(BulixEngine.Target.GPU).gpu(GpuApi.VULKAN).hostDevice(glHost).build());
        var e3 = assertThrows(IllegalStateException.class, () -> BulixEngine.html(PAGE)
                .target(BulixEngine.Target.GPU).gpu(GpuApi.HOST).build());
        assertTrue(e3.getMessage().contains("HostGpu.device"), e3.getMessage());
    }
}
