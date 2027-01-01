package io.github.bulixengine.gl.page_pixels;

import io.github.bulixengine.test_support.renderer_checks.SharedImagesOnGpuContract;
import io.github.bulixengine.test_support.renderer_checks.SharedImagesOnGpuContract;
import io.github.bulixengine.platform.GpuApi;

/** エンジンの GL のビュー（文脈はビューごとに別で、物を分け合う）が画像のテクスチャを分け合う。 */
class GlSharedImagesTest extends SharedImagesOnGpuContract {
    @Override
    protected GpuApi api() {
        return GpuApi.GL;
    }
}
