package io.github.bulixengine.whole_page.scenes_3d;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneColorCheck;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneMaterialCheck;
import org.junit.jupiter.api.Test;

/** BX-213N: 色を計算するときの値と光の表を CPU で描く（{@link SceneColorCheck}）。 */
class SceneColorTest {
    private final SoftwareRenderBackend cpu = new SoftwareRenderBackend(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE);

    @Test
    void bothColorSpacesDrawTheColorOfTheFormula() { SceneColorCheck.run(cpu, 1); }

    @Test
    void everyGrayComesOutUnchanged() { SceneColorCheck.everyGrayComesOutUnchanged(cpu); }

    @Test
    void switchingTheColorSpaceDrawsLikeAFreshScene() { SceneColorCheck.switching(cpu); }

    @Test
    void aChangedLightMapShowsInTheNextFrame() { SceneColorCheck.changingTheLightMap(cpu); }

    @Test
    void aLightThatReachesNothingChangesNothing() { SceneColorCheck.aLightThatReachesNothingChangesNothing(cpu); }

    @Test
    void switchingLightsDrawsLikeAFreshScene() { SceneColorCheck.switchingLightsDrawsLikeAFreshScene(cpu); }
}
