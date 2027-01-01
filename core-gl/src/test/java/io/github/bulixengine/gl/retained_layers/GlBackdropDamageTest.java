package io.github.bulixengine.gl.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.renderer_checks.BackdropDamageScenes;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.BackdropDamageScenes;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * BX-313I の番人を GL で: 背景を読む効果のあるシーンを変える手順（{@link BackdropDamageScenes}）で、範囲の鋏で描いた画素（前のフレームの画素を
 * 残す）が毎フレーム全面で描いた画素と一致し、温まった後に全面にしない。GL の鋏はタイルへ広げないので、読む範囲の縁の誤りがそのまま画素に出る。
 * CPU は {@code BackdropDamageTest}、Vulkan は {@code :core-vulkan} の {@code VkBackdropDamageTest}。
 */
class GlBackdropDamageTest {
    @TestFactory
    Stream<DynamicTest> everySceneMatchesAFullRepaintWithoutRepaintingEverything() {
        try (GpuRenderBackend g = GpuBackends.gl(8, 8)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("OpenGL を使えない: " + t);
        }
        return BackdropDamageScenes.all().stream().flatMap(s -> Stream.of(1f, 1.5f).map(dpr -> DynamicTest.dynamicTest(s.name() + " dpr " + dpr, () -> {
            List<String> full = PartialRepaintCheck.script(s.html(), BackdropDamageScenes.W, BackdropDamageScenes.H, dpr, s.steps(), GpuBackends::gl);
            assertEquals(List.of(), full, s.name() + ": 温まった後に全面で描いた");
        })));
    }
}
