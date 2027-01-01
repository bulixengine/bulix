package io.github.bulixengine.vulkan;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.vulkan.gpu_device.VkDevice;
import org.lwjgl.opengl.GL11;

/** 検証する Vulkan の描画器: 自前の文脈の窓の無い面 {@link VkSurfaceHost} の上に、製品の道と同じ {@link GpuBackends#renderer} で描画器を載せる。 */
public final class VkUnderTest {
    private VkUnderTest() { }

    public static final GpuUnderTest VULKAN = of("Vulkan", false);
    /** 検証レイヤを入れた文脈（{@link #device} の文脈で知らせの数を読む）。 */
    public static final GpuUnderTest VALIDATED = of("検証レイヤつきの Vulkan", true);
    /** 絵を比べる相手の OpenGL。 */
    public static final GpuUnderTest GL = new GpuUnderTest("OpenGL", GpuBackends::gl, b -> String.valueOf(GL11.glGetString(GL11.GL_RENDERER)).contains("llvmpipe"));

    private static GpuUnderTest of(String name, boolean validation) {
        return new GpuUnderTest(name, (w, h, dpr) -> GpuBackends.renderer(new VkSurfaceHost(validation), w, h, dpr), b -> device(b).context().isCpuDevice());
    }

    /** 描画器の Vulkan の装置（描画器はここで作ったもの）。 */
    public static VkDevice device(GpuRenderBackend backend) {
        return ((VkSurfaceHost) backend.surface()).vkDevice();
    }
}
