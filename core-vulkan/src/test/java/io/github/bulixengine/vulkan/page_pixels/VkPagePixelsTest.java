package io.github.bulixengine.vulkan.page_pixels;

import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.renderer_checks.PagePixelsContract;
import io.github.bulixengine.vulkan.VkUnderTest;

/** 頁の画素の検証（一覧は {@link PagePixelsContract}）を Vulkan で通す。 */
class VkPagePixelsTest extends PagePixelsContract {
    @Override
    protected GpuUnderTest gpu() { return VkUnderTest.VULKAN; }
}
