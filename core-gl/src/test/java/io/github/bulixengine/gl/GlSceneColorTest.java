package io.github.bulixengine.gl;

import io.github.bulixengine.core.l4_paint.gpu.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu.SceneColorCheck;
import io.github.bulixengine.core.l4_paint.gpu.SceneMaterialCheck;
import io.github.bulixengine.core.l4_paint.gpu.SceneMaterialCheck.Target;
import io.github.bulixengine.core.l4_paint.software.SoftwareRenderBackend;
import java.util.function.Consumer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-213N: 色を計算するときの値と光の表を OpenGL で描く（{@link SceneColorCheck}）。 */
class GlSceneColorTest {
    private static void with(Consumer<Target> check) {
        GpuRenderBackend b;
        try {
            b = GpuBackends.gl(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE, 1f);
        } catch (Throwable t) {
            Assumptions.abort("OpenGL unavailable: " + t);
            return;
        }
        try (b) {
            check.accept(new Target(b, b::pixmap));
        }
    }

    @Test
    void bothColorSpacesDrawTheColorOfTheFormula() {
        with(gl -> {
            var cpu = new SoftwareRenderBackend(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE);
            SceneMaterialCheck.agree(SceneColorCheck.run(gl, 1), SceneColorCheck.run(new Target(cpu, cpu::pixmap), 1), 12, 40);
        });
    }

    @Test
    void everyGrayComesOutUnchanged() { with(SceneColorCheck::everyGrayComesOutUnchanged); }

    @Test
    void switchingTheColorSpaceDrawsLikeAFreshScene() { with(SceneColorCheck::switching); }

    @Test
    void aChangedLightMapShowsInTheNextFrame() { with(SceneColorCheck::changingTheLightMap); }

    @Test
    void aLightThatReachesNothingChangesNothing() { with(SceneColorCheck::aLightThatReachesNothingChangesNothing); }

    @Test
    void switchingLightsDrawsLikeAFreshScene() { with(SceneColorCheck::switchingLightsDrawsLikeAFreshScene); }
}
