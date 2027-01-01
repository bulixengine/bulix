package io.github.bulixengine.gl.scenes_3d;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.SceneMotionCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMotionCheck;
import java.util.function.Consumer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-213K: 骨で動く形と主ライトの影を OpenGL で描く（{@link SceneMotionCheck}）。 */
class GlSceneMotionTest {
    private static void with(int width, Consumer<GpuRenderBackend> check) {
        GpuRenderBackend b;
        try {
            b = GpuBackends.gl(width, SceneMotionCheck.SIZE, 1f);
        } catch (Throwable t) {
            Assumptions.abort("OpenGL unavailable: " + t);
            return;
        }
        try (b) {
            check.accept(b);
        }
    }

    @Test
    void bonesMoveTheShapeLikeTheSoftwarePicture() { with(SceneMotionCheck.SIZE, SceneMotionCheck::skin); }

    @Test
    void theShadowFallsWhereTheRayToTheLightIsBlocked() { with(SceneMotionCheck.SIZE, SceneMotionCheck::shadow); }

    @Test
    void scenesInOneFrameKeepTheirOwnShadows() { with(SceneMotionCheck.SIZE * 3, SceneMotionCheck::manyWorlds); }

    @Test
    void drawingTheSameScenesDoesNotGrowTheBuffers() { with(SceneMotionCheck.SIZE * 2, SceneMotionCheck::steady); }
}
