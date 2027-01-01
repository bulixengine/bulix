package io.github.bulixengine.test_support.renderer_checks;

import io.github.bulixengine.test_support.GpuUnderTest;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.Scene3DParityCheck;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneColorCheck;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneMaterialCheck;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneMotionCheck;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.ScenePanelCheck;
import org.junit.jupiter.api.Test;

/**
 * GPU の描画器が描いた 3D のシーンの検証の一覧。期待する色は、式か CPU の描画器で決める。OpenGL（{@code GlScenes3DTest}）と Vulkan
 * （{@code VkScenes3DTest}）が同じ一覧を通る。ここには呼び出しだけを並べ、場面と期待する値は呼び先の型に置く。
 */
public abstract class Scenes3DContract {
    /** 検証する描画器。 */
    protected abstract GpuUnderTest gpu();

    // ---- CPU の描画器と同じ絵

    @Test
    void shapesAndMaterialsMatchTheCpu() { Scene3DParityCheck.shapesAndMaterials(gpu()); }

    @Test
    void bloomMatchesTheCpu() { Scene3DParityCheck.bloom(gpu()); }

    @Test
    void bloomWorksWithMultisampling() { Scene3DParityCheck.bloomWithMultisampling(gpu()); }

    @Test
    void extraLightsMatchTheCpu() { Scene3DParityCheck.extraLights(gpu()); }

    @Test
    void texturedMaterialsMatchTheCpu() { Scene3DParityCheck.textures(gpu()); }

    @Test
    void terrainMatchesTheCpu() { Scene3DParityCheck.terrain(gpu()); }

    @Test
    void eachWorldIsDrawnWithItsOwnInstances() { Scene3DParityCheck.eachWorldWithItsOwnInstances(gpu()); }

    // ---- 材質と色の式

    @Test
    void everyMaterialSettingDrawsTheColorOfItsFormula() { SceneMaterialCheck.sameAsTheCpu(gpu()); }

    @Test
    void anUpdatedTextureDrawsLikeAFreshOne() { gpu().with(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE, SceneMaterialCheck::updates); }

    @Test
    void bothColorSpacesDrawTheColorOfTheFormula() { SceneColorCheck.sameAsTheCpu(gpu()); }

    @Test
    void everyGrayComesOutUnchanged() { gpu().with(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE, SceneColorCheck::everyGrayComesOutUnchanged); }

    @Test
    void switchingTheColorSpaceDrawsLikeAFreshScene() { gpu().with(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE, SceneColorCheck::switching); }

    @Test
    void aChangedLightMapShowsInTheNextFrame() { gpu().with(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE, SceneColorCheck::changingTheLightMap); }

    @Test
    void aLightThatReachesNothingChangesNothing() { gpu().with(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE, SceneColorCheck::aLightThatReachesNothingChangesNothing); }

    @Test
    void switchingLightsDrawsLikeAFreshScene() { gpu().with(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE, SceneColorCheck::switchingLightsDrawsLikeAFreshScene); }

    // ---- 動きと影

    @Test
    void bonesMoveTheShapeLikeTheCpu() { gpu().with(SceneMotionCheck.SIZE, SceneMotionCheck.SIZE, SceneMotionCheck::skin); }

    @Test
    void theShadowFallsWhereTheRayToTheLightIsBlocked() { gpu().with(SceneMotionCheck.SIZE, SceneMotionCheck.SIZE, SceneMotionCheck::shadow); }

    @Test
    void scenesInOneFrameKeepTheirOwnShadows() { gpu().with(SceneMotionCheck.SIZE * 3, SceneMotionCheck.SIZE, SceneMotionCheck::manyWorlds); }

    @Test
    void drawingTheSameScenesDoesNotGrowTheBuffers() { gpu().with(SceneMotionCheck.SIZE * 2, SceneMotionCheck.SIZE, SceneMotionCheck::steady); }

    // ---- 3D の板の中の頁

    @Test
    void aFormInAPanelLooksLikeTheCpuOnEveryFrame() { gpu().with(ScenePanelCheck.W, ScenePanelCheck.H, ScenePanelCheck::everyFrameOfAForm); }
}
