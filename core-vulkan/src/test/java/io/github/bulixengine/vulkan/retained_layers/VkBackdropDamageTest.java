package io.github.bulixengine.vulkan.retained_layers;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.renderer_checks.BackdropDamageScenes;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.test_support.renderer_checks.BackdropDamageScenes;
import io.github.bulixengine.test_support.renderer_checks.PartialRepaintCheck;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

/**
 * BX-313I の番人を Vulkan で: 背景を読む効果のあるシーンを変える手順（{@link BackdropDamageScenes}）で、範囲の鋏で描いた画素が毎フレーム全面で
 * 描いた画素と一致し、温まった後に全面にしない。CPU は {@code :core} の {@code BackdropDamageTest}、GL は {@code GlBackdropDamageTest}。
 */
class VkBackdropDamageTest {
    @TestFactory
    Stream<DynamicTest> everySceneMatchesAFullRepaintWithoutRepaintingEverything() {
        try (GpuRenderBackend v = VkTestBackends.backend(8, 8, 1f)) {
            // 作れれば良い
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
        return BackdropDamageScenes.all().stream().flatMap(s -> Stream.of(1f, 1.5f).map(dpr -> DynamicTest.dynamicTest(s.name() + " dpr " + dpr, () -> {
            List<String> full = PartialRepaintCheck.script(s.html(), BackdropDamageScenes.W, BackdropDamageScenes.H, dpr, s.steps(), VkTestBackends::backend);
            assertEquals(List.of(), full, s.name() + ": 温まった後に全面で描いた");
        })));
    }
}
