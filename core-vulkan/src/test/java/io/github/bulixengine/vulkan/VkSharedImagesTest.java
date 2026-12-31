package io.github.bulixengine.vulkan;

import io.github.bulixengine.core.SharedImagesOnGpuContract;
import io.github.bulixengine.core.SharedImagesOnGpuContract;
import io.github.bulixengine.platform.GpuApi;

/** エンジンの Vulkan のビュー（1 つの {@link VkContext} の上の別々の {@link VkDevice}）が画像のテクスチャを分け合う。 */
class VkSharedImagesTest extends SharedImagesOnGpuContract {
    @Override
    protected GpuApi api() {
        return GpuApi.VULKAN;
    }
}
