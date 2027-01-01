package io.github.bulixengine.vulkan.scenes_3d;

import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.renderer_checks.Scenes3DContract;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.Scene3DParityCheck;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneColorCheck;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneMaterialCheck;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneMotionCheck;
import io.github.bulixengine.vulkan.VkUnderTest;
import org.junit.jupiter.api.Test;

/** 3D のシーンの検証（一覧は {@link Scenes3DContract}）を Vulkan で通し、OpenGL の絵とも比べる。 */
class VkScenes3DTest extends Scenes3DContract {
    @Override
    protected GpuUnderTest gpu() { return VkUnderTest.VULKAN; }

    @Test
    void openGlDrawsTheSameScene() { Scene3DParityCheck.sameAs(gpu(), VkUnderTest.GL); }

    @Test
    void openGlDrawsTheSameMaterials() { SceneMaterialCheck.sameAsOpenGl(gpu(), VkUnderTest.GL); }

    @Test
    void openGlDrawsTheSameColors() { SceneColorCheck.sameAsOpenGl(gpu(), VkUnderTest.GL); }

    @Test
    void moreDrawsAddNoAllocationToASteadyFrame() {
        gpu().with(SceneMotionCheck.SIZE, SceneMotionCheck.SIZE, b -> SceneMotionCheck.moreDrawsAddNoAllocation(VkUnderTest.device(b)));
    }
}
