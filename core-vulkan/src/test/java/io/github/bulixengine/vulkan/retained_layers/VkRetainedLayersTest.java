package io.github.bulixengine.vulkan.retained_layers;

import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.renderer_checks.RetainedLayersContract;
import io.github.bulixengine.test_support.renderer_checks.retained_layers.ViewportScrollCheck;
import io.github.bulixengine.vulkan.VkUnderTest;
import org.junit.jupiter.api.Test;

/** 層と画素の使い回しの検証（一覧は {@link RetainedLayersContract}）を Vulkan で通す。層のテクスチャの行の向きは OpenGL と逆。 */
class VkRetainedLayersTest extends RetainedLayersContract {
    @Override
    protected GpuUnderTest gpu() { return VkUnderTest.VULKAN; }

    @Test
    void scrolledFramesAgreeWithOpenGl() { ViewportScrollCheck.sameAs(gpu(), VkUnderTest.GL); }
}
