package io.github.bulixengine.vulkan.scenes_3d;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.SceneColorCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck.Target;
import io.github.bulixengine.test_support.renderer_checks.SceneColorCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import java.util.Map;
import java.util.function.Function;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-213N: 色を計算するときの値と光の表を Vulkan で描く（{@link SceneColorCheck}）。 */
class VkSceneColorTest {
    private static <T> T with(boolean vulkan, Function<Target, T> check) {
        GpuRenderBackend b;
        try {
            int size = SceneMaterialCheck.SIZE;
            b = vulkan ? VkTestBackends.backend(size, size, 1f) : GpuBackends.gl(size, size, 1f);
        } catch (Throwable t) {
            Assumptions.abort((vulkan ? "Vulkan" : "OpenGL") + " unavailable: " + t);
            throw new AssertionError(t);
        }
        try (b) {
            return check.apply(new Target(b, b::pixmap));
        }
    }

    /** OpenGL と、丸めの 1 まで同じ絵。 */
    @Test
    void bothColorSpacesDrawTheColorOfTheFormula() {
        Map<String, int[]> vk = with(true, t -> SceneColorCheck.run(t, 1)), gl = with(false, t -> SceneColorCheck.run(t, 1));
        SceneMaterialCheck.agree(vk, gl, 1, 0);
    }

    @Test
    void everyGrayComesOutUnchanged() {
        with(true, t -> {
            SceneColorCheck.everyGrayComesOutUnchanged(t);
            return null;
        });
    }

    @Test
    void switchingTheColorSpaceDrawsLikeAFreshScene() {
        with(true, t -> {
            SceneColorCheck.switching(t);
            return null;
        });
    }

    @Test
    void aChangedLightMapShowsInTheNextFrame() {
        with(true, t -> {
            SceneColorCheck.changingTheLightMap(t);
            return null;
        });
    }

    @Test
    void aLightThatReachesNothingChangesNothing() {
        with(true, t -> {
            SceneColorCheck.aLightThatReachesNothingChangesNothing(t);
            return null;
        });
    }

    @Test
    void switchingLightsDrawsLikeAFreshScene() {
        with(true, t -> {
            SceneColorCheck.switchingLightsDrawsLikeAFreshScene(t);
            return null;
        });
    }
}
