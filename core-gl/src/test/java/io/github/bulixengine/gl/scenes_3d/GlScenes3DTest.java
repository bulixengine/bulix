package io.github.bulixengine.gl.scenes_3d;

import io.github.bulixengine.gl.GlUnderTest;
import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.renderer_checks.Scenes3DContract;

/** 3D のシーンの検証（一覧は {@link Scenes3DContract}）を OpenGL で通す。 */
class GlScenes3DTest extends Scenes3DContract {
    @Override
    protected GpuUnderTest gpu() { return GlUnderTest.GL; }
}
