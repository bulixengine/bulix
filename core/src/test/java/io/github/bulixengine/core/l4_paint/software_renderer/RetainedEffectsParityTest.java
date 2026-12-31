package io.github.bulixengine.core.l4_paint.software_renderer;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.WorkLayerExtentCheck;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * 計画書 §1.6 の BX-313E の CPU 実測の行の番人: 効果の全種を保つ層（{@code will-change}）に置いた文書（{@link WorkLayerExtentCheck#EFFECTS}。
 * 保つ層を並べた後に保たないフィルターのグループがあり、{@code isolation:isolate} の保つ層の中に {@code mix-blend-mode:multiply} の子がある）を、
 * CPU の描画器が層を保って描いた画素が、層を保たずに描いた画素と一致し、掛け合わせの子が描かれていること（青緑 × マゼンタ = {@code #0000aa}）。
 * 記録した「子が描かれない」は、記録したコミットでも今でも、この条件（1・3 フレーム、画素の比 1・1.5・2）で再現しなかった。
 */
class RetainedEffectsParityTest {
    private static final int W = WorkLayerExtentCheck.W, H = WorkLayerExtentCheck.H;
    /** 掛け合わせの子の中の点（CSS px）と、その色。 */
    private static final int CHILD_X = 194, CHILD_Y = 121, CHILD = 0xFF0000AA;

    @TestFactory
    Stream<DynamicTest> retainedLayersDrawEveryEffectLikeAPlainRepaint() {
        return Stream.of(new float[]{1, 1}, new float[]{3, 1}, new float[]{1, 1.5f}, new float[]{3, 1.5f}, new float[]{1, 2}, new float[]{3, 2})
                .map(c -> DynamicTest.dynamicTest((int) c[0] + " フレーム・画素の比 " + c[1], () -> check((int) c[0], c[1])));
    }

    private static void check(int frames, float dpr) {
        Pixmap kept = render(true, frames, dpr), plain = render(false, frames, dpr);
        int diff = 0, first = -1;
        for (int i = 0; i < kept.pixels().length; i++) {
            if (kept.pixels()[i] != plain.pixels()[i] && diff++ == 0) first = i;
        }
        assertEquals(0, diff, "層を保って描いた画素が保たずに描いた画素と違う（最初は " + (first % kept.width()) + "," + (first / kept.width()) + "）");
        int px = Math.round(CHILD_X * dpr), py = Math.round(CHILD_Y * dpr);
        assertEquals(Integer.toHexString(CHILD), Integer.toHexString(kept.get(px, py)), "保つ層の中の mix-blend-mode の子が描かれていない");
    }

    private static Pixmap render(boolean retain, int frames, float dpr) {
        try (SoftwareRenderBackend be = new SoftwareRenderBackend(W, H, dpr).retainLayers(retain);
             StandaloneHost v = new StandaloneHost(WorkLayerExtentCheck.EFFECTS, W, H, FontResolver.FALLBACK)) {
            for (int i = 0; i < frames; i++) v.frame(1000 + 16L * i, be, true);
            return be.pixmap().copy();
        }
    }
}
