package io.github.bulixengine.whole_page.scenes_3d;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.SceneColorCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck.Target;
import io.github.bulixengine.test_support.renderer_checks.SceneColorCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck;
import org.junit.jupiter.api.Test;

/** BX-213N: 色を計算するときの値と光の表を CPU で描く（{@link SceneColorCheck}）。 */
class SceneColorTest {
    private final SoftwareRenderBackend cpu = new SoftwareRenderBackend(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE);
    private final Target target = new Target(cpu, cpu::pixmap);

    @Test
    void bothColorSpacesDrawTheColorOfTheFormula() { SceneColorCheck.run(target, 1); }

    @Test
    void everyGrayComesOutUnchanged() { SceneColorCheck.everyGrayComesOutUnchanged(target); }

    @Test
    void switchingTheColorSpaceDrawsLikeAFreshScene() { SceneColorCheck.switching(target); }

    @Test
    void aChangedLightMapShowsInTheNextFrame() { SceneColorCheck.changingTheLightMap(target); }

    @Test
    void aLightThatReachesNothingChangesNothing() { SceneColorCheck.aLightThatReachesNothingChangesNothing(target); }

    @Test
    void switchingLightsDrawsLikeAFreshScene() { SceneColorCheck.switchingLightsDrawsLikeAFreshScene(target); }
}
