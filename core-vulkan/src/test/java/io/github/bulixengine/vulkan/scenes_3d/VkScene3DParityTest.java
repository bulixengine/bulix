package io.github.bulixengine.vulkan.scenes_3d;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.test_support.renderer_checks.Scene3DSamples;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu.SoftwareScene3DRasterizer;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.test_support.renderer_checks.Scene3DSamples;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import java.util.function.Supplier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * X3-2 の 3D の画素一致を Vulkan で（GL は {@code :core} の {@code Scene3DSoftwareParityTest}・{@code Scene3DBloomTest}・
 * {@code Scene3DMultiWorldFrameTest}。シーンは共通の {@link Scene3DSamples}。計画書 §3.8 BX-259 ⑤ で {@code :core} から移した）。
 */
class VkScene3DParityTest {
    private static final int SIZE = 160;

    /** Vulkan で描いた画素。飛ばすのは描画器を作れないときだけ（描く途中の失敗は試験の失敗）。 */
    private static Pixmap vk(Supplier<ViewportState> scene, int size) {
        GpuRenderBackend b;
        try {
            b = VkTestBackends.backend(size, size, 1f);
        } catch (Throwable t) {
            Assumptions.abort("Vulkan unavailable: " + t);
            return null;
        }
        try (b) {
            return b.renderScene3DPixmap(scene.get().snapshot(), size, size).copy();
        }
    }

    @Test
    void vulkanAgreesWithSoftwareAndGl() {
        Pixmap vk = vk(Scene3DSamples::parity, SIZE);
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.parity().snapshot(), SIZE, SIZE);
        int farSw = Scene3DSamples.far(vk, sw, SIZE, 2);
        int farGl = -1;
        GpuRenderBackend gl = null;
        try {
            gl = GpuBackends.gl(SIZE, SIZE, 1f);
        } catch (Throwable t) {
            System.out.println("[scene3d parity] GL unavailable: " + t);
        }
        if (gl != null) {
            try (GpuRenderBackend g = gl) {
                farGl = Scene3DSamples.far(vk, g.renderScene3DPixmap(Scene3DSamples.parity().snapshot(), SIZE, SIZE), SIZE, 2);
            }
        }
        System.out.printf("[scene3d parity] vulkan vs gl >2: %d, vulkan vs software >2: %d of %d%n", farGl, farSw, SIZE * SIZE);
        assertTrue(farSw < SIZE * SIZE * 0.005, "Vulkan とソフトウェア: " + farSw);
        if (farGl >= 0) assertTrue(farGl < SIZE * SIZE * 0.005, "Vulkan と GL: " + farGl);
    }

    @Test
    void bloomAgreesWithSoftware() {
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.bloomParity().snapshot(), SIZE, SIZE);
        int far = Scene3DSamples.far(vk(Scene3DSamples::bloomParity, SIZE), sw, SIZE, 4);
        System.out.printf("[bloom parity] vulkan pixels differing by >4: %d of %d%n", far, SIZE * SIZE);
        assertTrue(far < SIZE * SIZE * 0.01, "Vulkan とソフトウェア: " + far);
    }

    @Test
    void extraLightsAgreeWithSoftware() {
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.multiLight().snapshot(), SIZE, SIZE);
        int far = Scene3DSamples.far(vk(Scene3DSamples::multiLight, SIZE), sw, SIZE, 4);
        System.out.printf("[light parity] vulkan pixels differing by >4: %d of %d%n", far, SIZE * SIZE);
        assertTrue(far < SIZE * SIZE * 0.01, "Vulkan とソフトウェア: " + far);
    }

    @Test
    void texturedMaterialsAgreeWithSoftware() {
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.textured().snapshot(), SIZE, SIZE);
        int far = Scene3DSamples.far(vk(Scene3DSamples::textured, SIZE), sw, SIZE, 4);
        System.out.printf("[texture parity] vulkan pixels differing by >4: %d of %d%n", far, SIZE * SIZE);
        assertTrue(far < SIZE * SIZE * 0.01, "Vulkan とソフトウェア: " + far);
    }

    @Test
    void terrainAgreesWithSoftware() {
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.terrain().snapshot(), SIZE, SIZE);
        int far = Scene3DSamples.far(vk(Scene3DSamples::terrain, SIZE), sw, SIZE, 4);
        System.out.printf("[terrain parity] vulkan pixels differing by >4: %d of %d%n", far, SIZE * SIZE);
        assertTrue(far < SIZE * SIZE * 0.01, "Vulkan とソフトウェア: " + far);
    }

    @Test
    void bloomWorksWithMultisamplingAndMatchesTheSoftwareBrightness() {
        Pixmap msaa = vk(() -> Scene3DSamples.glowingSphere(true).msaaSamples(4), 96);
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.glowingSphere(true).snapshot(), 96, 96);
        assertTrue(Scene3DSamples.far(msaa, sw, 96, 24) < 96 * 96 * 0.02, "MSAA + Bloom (Vulkan): " + Scene3DSamples.far(msaa, sw, 96, 24));
    }

    @Test
    void drawsEachWorldWithItsOwnInstances() {
        // 初期容量は 256。a=1 の後ろへ b=300 を置くと途中で広げる。続く c も正しく描かれる
        for (int[] counts : new int[][]{{1, 1, 1}, {1, 300, 5}}) {
            int[] sw = Scene3DSamples.renderMultiWorld(() -> new SoftwareRenderBackend(300, 100, 1f), counts);
            try (GpuRenderBackend probe = VkTestBackends.backend(8, 8, 1f)) {
                // 作れれば良い
            } catch (Throwable t) {
                Assumptions.abort("Vulkan unavailable: " + t);
            }
            int[] gpu = Scene3DSamples.renderMultiWorld(() -> VkTestBackends.backend(300, 100, 1f), counts);
            int far = Scene3DSamples.farFrom(gpu, sw);
            assertTrue(far < sw.length * 0.005, "Vulkan がソフトウェアと食い違う画素: " + far + " / " + sw.length
                    + "（counts=" + java.util.Arrays.toString(counts) + "）");
        }
    }
}
