package io.github.bulixengine.gl.scenes_3d;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck.Target;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.SceneMaterialCheck;
import java.util.function.Consumer;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-213M: 材質の重ね方・縮小した画像・画像の更新・霧の形を OpenGL で描く（{@link SceneMaterialCheck}）。 */
class GlSceneMaterialTest {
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
    void everySettingDrawsTheColorOfItsFormula() {
        with(gl -> {
            var cpu = new SoftwareRenderBackend(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE);
            SceneMaterialCheck.agree(SceneMaterialCheck.run(gl, 1), SceneMaterialCheck.run(new Target(cpu, cpu::pixmap), 1), 12, 40);
        });
    }

    @Test
    void anUpdatedTextureDrawsLikeAFreshOne() { with(SceneMaterialCheck::updates); }
}
