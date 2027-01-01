package io.github.bulixengine.gl.scenes_3d;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;


import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.Scene3DSamples;
import io.github.bulixengine.test_support.renderer_checks.Scene3DSamples;
import java.util.function.Supplier;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * 回帰: 1 フレームに複数の {@code <viewport-3d>} を描くとき、先のワールドが後のワールドの instance データで描かれていた
 * （全ワールドが同じ instance バッファの範囲へ書き、描画の実行は書き込みの後になるため）。
 * ワールドごとに範囲を分け、途中で容量を広げても先のワールドの描画が壊れないことを、ソフトウェアとの一致で確かめる（GL。Vulkan は
 * {@code :core-vulkan} の {@code VkScene3DParityTest}）。
 */
class Scene3DMultiWorldFrameTest {

    private static void check(String name, Supplier<RenderBackend> make, int[] counts) {
        int[] sw = Scene3DSamples.renderMultiWorld(() -> new SoftwareRenderBackend(300, 100, 1f), counts);
        int[] gpu;
        try {
            gpu = Scene3DSamples.renderMultiWorld(make, counts);
        } catch (Throwable t) {
            Assumptions.abort(name + " unavailable: " + t);
            return;
        }
        int far = Scene3DSamples.farFrom(gpu, sw);
        assertTrue(far < sw.length * 0.005, name + " がソフトウェアと食い違う画素: " + far + " / " + sw.length
                + "（counts=" + java.util.Arrays.toString(counts) + "）");
    }

    @Test
    void glDrawsEachWorldWithItsOwnInstances() {
        check("GL", () -> GpuBackends.gl(300, 100, 1f), new int[]{1, 1, 1});
    }

    @Test
    void glSurvivesGrowingTheInstanceBufferMidFrame() {
        // 初期容量は 256。a=1 の後ろへ b=300 を置くと途中で広げる。続く c も正しく描かれる
        check("GL", () -> GpuBackends.gl(300, 100, 1f), new int[]{1, 300, 5});
    }
}
