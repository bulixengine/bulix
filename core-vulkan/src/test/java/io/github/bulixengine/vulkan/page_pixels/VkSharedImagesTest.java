package io.github.bulixengine.vulkan.page_pixels;

import io.github.bulixengine.test_support.renderer_checks.SharedImagesOnGpuContract;
import io.github.bulixengine.test_support.renderer_checks.SharedImagesOnGpuContract;
import io.github.bulixengine.platform.GpuApi;

/** エンジンの Vulkan のビュー（1 つの {@code VkContext} の上の別々の {@code VkDevice}）が画像のテクスチャを分け合う。 */
class VkSharedImagesTest extends SharedImagesOnGpuContract {
    @Override
    protected GpuApi api() {
        return GpuApi.VULKAN;
    }
}
