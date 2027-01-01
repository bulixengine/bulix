package io.github.bulixengine.vulkan.scenes_3d;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck.Target;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-213M: 材質の重ね方・縮小した画像・画像の更新・霧の形を Vulkan で描く（{@link SceneMaterialCheck}）。 */
class VkSceneMaterialTest {
    private static final int MESA_LEVELS = 6;

    private static GpuRenderBackend open(boolean vulkan) {
        try {
            int size = SceneMaterialCheck.SIZE;
            return vulkan ? VkTestBackends.backend(size, size, 1f) : GpuBackends.gl(size, size, 1f);
        } catch (Throwable t) {
            Assumptions.abort((vulkan ? "Vulkan" : "OpenGL") + " unavailable: " + t);
            throw new AssertionError(t);
        }
    }

    @Test
    void everySettingDrawsTheColorOfItsFormula() {
        try (GpuRenderBackend b = open(true)) {
            SceneMaterialCheck.run(new Target(b, b::pixmap), 1);
        }
    }

    /**
     * GPU では 1 画素も違わない。CPU で動く Mesa の OpenGL（llvmpipe）だけは、縮小した段を選ぶ log2 を {@code 指数 + (仮数 - 1)} で近似する（最大
     * 0.043 段。Vulkan の lavapipe と、こちらの CPU の描画は正しい log2）ので、段の間を混ぜる場面に {@value #MESA_LEVELS} 階調まで、ほかは丸めの 1 を許す。
     */
    @Test
    void openGlDrawsTheSamePixels() {
        Map<String, int[]> vk, gl;
        String renderer;
        try (GpuRenderBackend b = open(true)) {
            vk = SceneMaterialCheck.run(new Target(b, b::pixmap), 1);
        }
        try (GpuRenderBackend b = open(false)) {
            renderer = String.valueOf(org.lwjgl.opengl.GL11.glGetString(org.lwjgl.opengl.GL11.GL_RENDERER));
            gl = SceneMaterialCheck.run(new Target(b, b::pixmap), 1);
        }
        boolean mesa = renderer.contains("llvmpipe");
        if (mesa) {
            SceneMaterialCheck.agree(Map.of(SceneMaterialCheck.SHRUNK, vk.remove(SceneMaterialCheck.SHRUNK)),
                    Map.of(SceneMaterialCheck.SHRUNK, gl.remove(SceneMaterialCheck.SHRUNK)), MESA_LEVELS, 0);
        }
        SceneMaterialCheck.agree(vk, gl, mesa ? 1 : 0, 0);
    }

    @Test
    void anUpdatedTextureDrawsLikeAFreshOne() {
        try (GpuRenderBackend b = open(true)) {
            SceneMaterialCheck.updates(new Target(b, b::pixmap));
        }
    }
}
