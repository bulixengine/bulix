package io.github.bulixengine.vulkan;

import io.github.bulixengine.core.SharedImagesOnGpuContract;
import io.github.bulixengine.core.SharedImagesOnGpuContract;
import io.github.bulixengine.platform.GpuApi;

/** エンジンの Vulkan のビュー（1 つの {@code VkContext} の上の別々の {@code VkDevice}）が画像のテクスチャを分け合う。 */
class VkSharedImagesTest extends SharedImagesOnGpuContract {
    @Override
    protected GpuApi api() {
        return GpuApi.VULKAN;
    }
}
