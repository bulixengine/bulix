package io.github.bulixengine.whole_page.scenes_3d;

import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.scenes_3d.SceneMaterialCheck;
import org.junit.jupiter.api.Test;

/** BX-213M: 材質の重ね方・縮小した画像・画像の更新・霧の形を CPU で描く（{@link SceneMaterialCheck}）。 */
class SceneMaterialTest {
    private final SoftwareRenderBackend cpu = new SoftwareRenderBackend(SceneMaterialCheck.SIZE, SceneMaterialCheck.SIZE);

    @Test
    void everySettingDrawsTheColorOfItsFormula() { SceneMaterialCheck.run(cpu, 1); }

    @Test
    void anUpdatedTextureDrawsLikeAFreshOne() { SceneMaterialCheck.updates(cpu); }
}
