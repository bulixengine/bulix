package io.github.bulixengine.vulkan.page_pixels;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend;
import io.github.bulixengine.test_support.renderer_checks.PasswordFieldCheck;
import io.github.bulixengine.test_support.renderer_checks.PasswordFieldCheck;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/** Vulkan で描いたパスワードの欄の画素から、値が分からない（BX-410。場面は {@link PasswordFieldCheck}。CPU は {@code PasswordSecrecyTest}）。 */
class VkPasswordFieldTest {
    @Test
    void valuesOfTheSameLengthHaveTheSamePixels() {
        try (GpuRenderBackend probe = VkTestBackends.backend(8, 8, 1f)) {
            probe.pixmap();
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
        assertEquals(List.of(), PasswordFieldCheck.run(VkTestBackends::backend));
    }
}
