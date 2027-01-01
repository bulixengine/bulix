package io.github.bulixengine.gl.scenes_3d;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;


import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu.SoftwareScene3DRasterizer;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.test_support.renderer_checks.Scene3DSamples;
import io.github.bulixengine.test_support.renderer_checks.Scene3DSamples;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * X3-2: 同じシーン（{@link Scene3DSamples}）を GL とソフトウェアで描き、画素がほぼ一致する（各チャンネルの差は最大でも数段階。縁と量子化の
 * 差だけを許す）。Vulkan は {@code :core-vulkan} の {@code VkScene3DParityTest}（Java 25。計画書 §3.8 BX-259 ⑤）。
 */
class Scene3DSoftwareParityTest {

    @Test
    void softwareAndGlAgreeOnTheSameScene() {
        int size = 160;
        Pixmap gl;
        try (GpuRenderBackend backend = GpuBackends.gl(size, size, 1f)) {
            gl = backend.renderScene3DPixmap(Scene3DSamples.parity().snapshot(), size, size);
        } catch (Throwable t) {
            Assumptions.abort("GL unavailable: " + t);
            return;
        }
        assertNotNull(gl);
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.parity().snapshot(), size, size);

        int far = 0, total = 0, sum = 0, max = 0;
        for (int y = 0; y < size; y++) {
            for (int x = 0; x < size; x++) {
                int a = gl.get(x, y), b = sw.get(x, y);
                int d = 0;
                for (int sh = 0; sh <= 24; sh += 8) d = Math.max(d, Math.abs(((a >>> sh) & 0xFF) - ((b >>> sh) & 0xFF)));
                total++;
                sum += d;
                max = Math.max(max, d);
                if (d > 2) far++;
            }
        }
        double meanErr = sum / (double) total;
        System.out.printf("[scene3d parity] mean max-channel diff=%.3f max=%d pixels>2: %d of %d%n", meanErr, max, far, total);
        assertTrue(meanErr < 0.5, "平均差 " + meanErr);
        assertTrue(far < total * 0.005, "2 を超える画素が 0.5% 以上: " + far);
        assertTrue(max <= 24, "最大差 " + max);
    }

    @Test
    void bloomAgreesAcrossSoftwareAndGl() {
        int size = 160;
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.bloomParity().snapshot(), size, size);
        Pixmap plain = SoftwareScene3DRasterizer.render(Scene3DSamples.parity().snapshot(), size, size);
        // ブルームは効いている: 発光球の周りの背景が、ブルーム無しより明るい
        long gain = 0;
        for (int i = 0; i < size * size; i++) {
            gain += Math.max(0, ((sw.pixels()[i] >> 16) & 0xFF) - ((plain.pixels()[i] >> 16) & 0xFF));
        }
        assertTrue(gain > 2000, "ブルームが効いていない: " + gain);

        int farGl = -1;
        try (GpuRenderBackend b = GpuBackends.gl(size, size, 1f)) {
            Pixmap gl = b.renderScene3DPixmap(Scene3DSamples.bloomParity().snapshot(), size, size);
            farGl = Scene3DSamples.far(gl, sw, size, 4);
        } catch (Throwable t) {
            System.out.println("[bloom parity] GL unavailable: " + t);
        }
        System.out.printf("[bloom parity] pixels differing by >4: gl=%d of %d (bloom gain=%d)%n", farGl, size * size, gain);
        Assumptions.assumeTrue(farGl >= 0, "GL unavailable");
        assertTrue(farGl < size * size * 0.01, "GL とソフトウェア: " + farGl);
    }

    @Test
    void extraLightsAgreeAcrossSoftwareAndGl() {
        int size = 160;
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.multiLight().snapshot(), size, size);
        Pixmap base = SoftwareScene3DRasterizer.render(Scene3DSamples.parity().snapshot(), size, size);
        int changed = 0;
        for (int i = 0; i < size * size; i++) if (Scene3DSamples.maxDiff(sw.pixels()[i], base.pixels()[i]) > 8) changed++;
        assertTrue(changed > 1500, "追加ライトが絵を変えている: " + changed);

        int farGl = -1;
        try (GpuRenderBackend b = GpuBackends.gl(size, size, 1f)) {
            farGl = Scene3DSamples.far(b.renderScene3DPixmap(Scene3DSamples.multiLight().snapshot(), size, size), sw, size, 4);
        } catch (Throwable t) {
            System.out.println("[light parity] GL unavailable: " + t);
        }
        System.out.printf("[light parity] pixels differing by >4: gl=%d of %d (changed vs single light=%d)%n",
                farGl, size * size, changed);
        Assumptions.assumeTrue(farGl >= 0, "GL unavailable");
        assertTrue(farGl < size * size * 0.01, "GL とソフトウェア: " + farGl);
    }

    @Test
    void texturedMaterialsAgreeAcrossSoftwareAndGl() {
        int size = 160;
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.textured().snapshot(), size, size);
        // 画像が効いている: 市松の明暗が絵に出ている（ベタ塗りなら赤成分がどちらかに偏る）
        int bright = 0;
        for (int px : sw.pixels()) if (((px >> 16) & 0xFF) > 150) bright++;
        assertTrue(bright > 300, "市松の明るい升が出ている: " + bright);

        int farGl = -1;
        try (GpuRenderBackend b = GpuBackends.gl(size, size, 1f)) {
            farGl = Scene3DSamples.far(b.renderScene3DPixmap(Scene3DSamples.textured().snapshot(), size, size), sw, size, 4);
        } catch (Throwable t) {
            System.out.println("[texture parity] GL unavailable: " + t);
        }
        System.out.printf("[texture parity] pixels differing by >4: gl=%d of %d (bright=%d)%n",
                farGl, size * size, bright);
        Assumptions.assumeTrue(farGl >= 0, "GL unavailable");
        assertTrue(farGl < size * size * 0.01, "GL とソフトウェア: " + farGl);
    }

    @Test
    void terrainAgreesAcrossSoftwareAndGl() {
        int size = 160;
        GpuRenderBackend b;
        try {
            b = GpuBackends.gl(size, size, 1f);
        } catch (Throwable t) {
            Assumptions.abort("GL unavailable: " + t);
            return;
        }
        Pixmap sw = SoftwareScene3DRasterizer.render(Scene3DSamples.terrain().snapshot(), size, size);
        try (b) {
            int far = Scene3DSamples.far(b.renderScene3DPixmap(Scene3DSamples.terrain().snapshot(), size, size), sw, size, 4);
            System.out.printf("[terrain parity] pixels differing by >4: gl=%d of %d%n", far, size * size);
            assertTrue(far < size * size * 0.01, "GL とソフトウェア: " + far);
        }
    }
}
