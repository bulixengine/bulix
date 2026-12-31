package io.github.bulixengine.gl;

import io.github.bulixengine.core.l4_paint.gpu.GpuBackends;
import io.github.bulixengine.core.l4_paint.gpu.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu.ScenePanelCheck;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** BX-213J: 3D の板の中のフォームの操作を GL で描く（{@link ScenePanelCheck}）。 */
class GlScenePanelTest {
    @Test
    void aFormInAPanelLooksLikeTheSoftwarePictureOnEveryFrame() {
        GpuRenderBackend b;
        try {
            b = GpuBackends.gl(ScenePanelCheck.W, ScenePanelCheck.H, 1f);
        } catch (Throwable t) {
            Assumptions.abort("GL unavailable: " + t);
            return;
        }
        try (b) {
            ScenePanelCheck.run(b);
        }
    }
}
