package io.github.bulixengine.gl.page_pixels;

import io.github.bulixengine.gl.GlUnderTest;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.renderer_checks.PagePixelsContract;

/** 頁の画素の検証（一覧は {@link PagePixelsContract}）を OpenGL で通す。 */
class GlPagePixelsTest extends PagePixelsContract {
    @Override
    protected GpuUnderTest gpu() { return GlUnderTest.GL; }
}
