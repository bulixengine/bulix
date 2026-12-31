package io.github.bulixengine.core.l4_paint.software_renderer;

import io.github.bulixengine.core.l4_paint.gpu_renderer.SceneMaterialCheck;
import io.github.bulixengine.core.l4_paint.gpu_renderer.SceneMaterialCheck.Target;
import org.junit.jupiter.api.Test;

/** BX-213M: 材質の重ね方・縮小した画像・画像の更新・霧の形を CPU で描く（{@link SceneMaterialCheck}）。 */
class SceneMaterialTest {
    private final SoftwareRenderBackend cpu = new SoftwareRenderBackend(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE);
    private final Target target = new Target(cpu, cpu::pixmap);

    @Test
    void everySettingDrawsTheColorOfItsFormula() { SceneMaterialCheck.run(target, 1); }

    @Test
    void anUpdatedTextureDrawsLikeAFreshOne() { SceneMaterialCheck.updates(target); }
}
