package io.github.bulixengine.vulkan.gpu_device;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.frame.GpuApi;
import io.github.bulixengine.spi.gpu.HostGpu;
import io.github.bulixengine.api.frame.TextureHandle;
import io.github.bulixengine.api.frame.TextureKind;
import io.github.bulixengine.api.View;
import io.github.bulixengine.vulkan.native_calls.VkConst;
import java.util.Arrays;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-108: ホストが持つ Vulkan デバイスの上に描く。ホスト役は {@link VkContext}（エンジンの外で作った instance・device・queue）。
 * 結果がホストのデバイスのコピーなしのハンドルで返ること、自前デバイスと同じ画素になること、面を閉じてもホストのデバイスが壊れないことを見る。
 */
class VkHostDeviceTest {

    private static final String PAGE = "<body style=\"margin:0;background:#2040a0\">"
            + "<div style=\"width:40px;height:30px;background:#e0a020;border-radius:6px\"></div>"
            + "<p style=\"color:#fff;font:14px sans-serif\">host</p></body>";

    private static VkContext openHost() {
        try {
            return VkContext.createHeadless(true);
        } catch (Throwable t) {
            Assumptions.abort("Vulkan 1.1 を使えない: " + t);
            return null;
        }
    }

    private static HostGpu hostGpu(VkContext c) {
        return HostGpu.vulkan(c.instanceHandle(), c.physicalDeviceHandle(), c.deviceHandle(), c.queueFamily(), c.queueHandle(), Runnable::run);
    }

    private static int[] capture(View.Builder b, int[] size) {
        int[][] out = new int[1][];
        try (View s = b.sink((px, w, h) -> {
            out[0] = Arrays.copyOf(px, w * h);
            size[0] = w;
            size[1] = h;
        }).build()) {
            s.frame(0, true);
        }
        assertNotNull(out[0], "sink が呼ばれていない");
        return out[0];
    }

    @Test
    void surfaceOnTheHostDeviceReturnsAVulkanImageWithoutPickingGl() {
        VkContext host = openHost();
        try {
            // AUTO でも、Vulkan のホストデバイスなら GL を先に試さず Vulkan が選ばれる
            try (View s = BulixEngine.html(PAGE).size(64, 48).devicePixelRatio(2f)
                    .target(BulixEngine.Target.GPU).hostDevice(hostGpu(host)).build()) {
                s.frame(0, true);
                TextureHandle t = s.texture().orElseThrow();
                assertEquals(TextureKind.VULKAN_IMAGE, t.kind());
                assertNotEquals(0L, t.handle());
                assertEquals(128, t.width());
                assertEquals(96, t.height());
            }
            assertEquals(0, host.validationErrorCount(), "検証レイヤ: " + host.validationMessages());
        } finally {
            host.close();
        }
    }

    @Test
    void pixelsMatchTheEnginesOwnDevice() {
        VkContext host = openHost();
        try {
            int[] sa = new int[2], sb = new int[2];
            int[] own = capture(BulixEngine.html(PAGE).size(64, 48).target(BulixEngine.Target.GPU).gpu(GpuApi.VULKAN), sa);
            int[] shared = capture(BulixEngine.html(PAGE).size(64, 48).target(BulixEngine.Target.GPU)
                    .gpu(GpuApi.VULKAN).hostDevice(hostGpu(host)), sb);
            assertArrayEquals(sa, sb);
            assertArrayEquals(own, shared, "ホストのデバイスでも自前のデバイスと同じ画素");
        } finally {
            host.close();
        }
    }

    @Test
    void closingTheSurfaceLeavesTheHostDeviceUsable() {
        VkContext host = openHost();
        try {
            for (int round = 0; round < 3; round++) { // 閉じたあと同じデバイスへ繰り返し作れる（ホストのハンドルが生きている）
                try (View s = BulixEngine.html(PAGE).size(32, 32).target(BulixEngine.Target.GPU)
                        .hostDevice(hostGpu(host)).build()) {
                    s.frame(round, true);
                    assertNotEquals(0L, s.texture().orElseThrow().handle());
                }
                assertEquals(VkConst.VK_SUCCESS, host.vk.vkDeviceWaitIdle(host.device), "round " + round + ": ホストのデバイスが壊れている");
            }
            assertEquals(0, host.validationErrorCount(), "検証レイヤ: " + host.validationMessages());
        } finally {
            host.close();
        }
    }

    /** 同じ装置のビューが、シェーダーと作業用の層を分け合っても、絵は 1 枚だけで描いたものと同じ（BX-403）。検証レイヤも何も言わない。 */
    @Test
    void viewsOfOneHostDrawTheSamePicturesAsAlone() {
        VkContext c = openHost();
        try {
            io.github.bulixengine.test_support.renderer_checks.SharedPlaceCheck.check(() -> {
                Object place = new Object();
                return HostGpu.vulkan(c.instanceHandle(), c.physicalDeviceHandle(), c.deviceHandle(), c.queueFamily(), c.queueHandle(), work -> {
                    synchronized (place) {
                        work.run();
                    }
                });
            });
            assertEquals(0, c.validationErrorCount(), "検証レイヤ: " + c.validationMessages());
        } finally {
            c.close();
        }
    }

    @Test
    void twoSurfacesShareOneHostDevice() {
        VkContext host = openHost();
        try (View a = BulixEngine.html(PAGE).size(32, 32).target(BulixEngine.Target.GPU).hostDevice(hostGpu(host)).build();
             View b = BulixEngine.html(PAGE).size(48, 24).target(BulixEngine.Target.GPU).hostDevice(hostGpu(host)).build()) {
            a.frame(0, true);
            b.frame(0, true);
            TextureHandle ta = a.texture().orElseThrow();
            TextureHandle tb = b.texture().orElseThrow();
            assertNotEquals(ta.handle(), tb.handle(), "面ごとに別のテクスチャ");
            assertEquals(48, tb.width());
        } finally {
            host.close();
        }
    }

    @Test
    void adoptRejectsAQueueFamilyThatDoesNotExist() {
        VkContext host = openHost();
        try {
            assertThrows(IllegalArgumentException.class, () -> VkContext.adopt(host.instanceHandle(),
                    host.physicalDeviceHandle(), host.deviceHandle(), 9999, host.queueHandle()));
        } finally {
            host.close();
        }
    }

    @Test
    void adoptedContextExposesTheHostsHandlesAndCloseKeepsThemAlive() {
        VkContext host = openHost();
        try {
            VkContext c = VkContext.adopt(host.instanceHandle(), host.physicalDeviceHandle(), host.deviceHandle(),
                    host.queueFamily(), host.queueHandle());
            assertEquals(host.instanceHandle(), c.instanceHandle());
            assertEquals(host.deviceHandle(), c.deviceHandle());
            assertEquals(host.queueFamily(), c.queueFamily());
            c.close();
            assertEquals(VkConst.VK_SUCCESS, host.vk.vkDeviceWaitIdle(host.device), "借りたコンテキストの close はホストのデバイスを壊さない");
        } finally {
            host.close();
        }
    }
}
