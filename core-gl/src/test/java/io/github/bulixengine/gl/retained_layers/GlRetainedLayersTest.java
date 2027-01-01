package io.github.bulixengine.gl.retained_layers;

import io.github.bulixengine.gl.GlUnderTest;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.renderer_checks.RetainedLayersContract;

/** 層と画素の使い回しの検証（一覧は {@link RetainedLayersContract}）を OpenGL で通す。 */
class GlRetainedLayersTest extends RetainedLayersContract {
    @Override
    protected GpuUnderTest gpu() { return GlUnderTest.GL; }
}
