package io.github.bulixengine.vulkan.gpu_device;

import io.github.bulixengine.vulkan.native_calls.VkStack;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

/**
 * 前のフレームの完了を待って失敗したフレームの後も、次のフレームを始められる（{@code GlFenceTimeoutTest} の Vulkan の側）。以前は待つ前に
 * 「フレームが開いた」印を立て、1 度の時間切れの後は全てのフレームが「フレームが開いたまま」で落ちた。
 */
class VkFenceFailureTest {
    private static Object field(VkDevice d, String name) throws ReflectiveOperationException {
        Field f = VkDevice.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(d);
    }

    @Test
    void aFrameAfterATimeoutStartsOnceTheGpuCatchesUp() throws Exception {
        VkDevice d;
        try {
            d = VkDevice.createHeadless(false);
        } catch (Throwable t) {
            Assumptions.abort("Vulkan 1.1 を使えない: " + t);
            return;
        }
        try {
            long[] fences = (long[]) field(d, "fences");
            boolean[] submitted = (boolean[]) field(d, "fenceSubmitted");
            for (int i = 0; i < fences.length; i++) d.beginFrame().end();
            d.waitIdle();
            // 次の面のフェンスを、出したまま合図の来ないものにする（GPU が読み終えない）
            int seg = (int) field(d, "currentSeg");
            try (VkStack s = new VkStack(256).push()) {
                assertEquals(0, d.context().vk.vkResetFences(d.context().device, 1, s.longs(fences[seg]).address()));
            }
            submitted[seg] = true;
            String first = assertThrows(IllegalStateException.class, d::beginFrame).getMessage();
            assertEquals("Vulkan エラー (vkWaitForFences): VkResult=2", first, "VK_TIMEOUT");
            submitted[seg] = false; // GPU が追いついた
            for (int i = 0; i <= fences.length; i++) d.beginFrame().end();
        } finally {
            d.close();
        }
    }
}
