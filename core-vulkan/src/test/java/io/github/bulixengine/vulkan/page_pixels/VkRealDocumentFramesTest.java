package io.github.bulixengine.vulkan.page_pixels;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.page_samples.RealDocumentScript;
import io.github.bulixengine.test_support.page_samples.RealDocumentScript;
import io.github.bulixengine.vulkan.gpu_device.VkTestBackends;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * BX-133 の実文書の手順（{@link RealDocumentScript}）を Vulkan で流す（GL と SOFTWARE は {@code :core} の {@code RealDocumentFramesTest}。
 * 計画書 §3.8 BX-259 ⑤ で {@code :core} から移した）。
 */
class VkRealDocumentFramesTest {

    /**
     * BX-133A: 検証レイヤーつきの Vulkan で実文書 9 本の手順を流して、検証エラーが 0。以前は fx シェーダー（ぼかし・backdrop-filter）の
     * サンプラーと定数ブロックが同じ binding 0 になり、記述子の更新で検証レイヤーごと落ちた（{@code ShaderBindingConsistencyTest}）。
     * Vulkan・検証レイヤーが無い環境では飛ばす。
     */
    @Test
    void validationIsCleanOnRealDocuments() throws Exception {
        try (var probe = VkTestBackends.backend(8, 8, 1f, true)) {
            // 層が無いと数えるエラーがいつも 0 で、何も見ずに合格する（BX-372 まで中断していなかった）
            Assumptions.assumeTrue(VkTestBackends.device(probe).context().validationActive, "Vulkan の検証レイヤーが無い");
        } catch (Throwable t) {
            if (t instanceof org.opentest4j.TestAbortedException a) throw a;
            Assumptions.abort("検証レイヤーつきの Vulkan を使えない: " + t);
        }
        Map<String, Integer> errors = new LinkedHashMap<>();
        for (String doc : RealDocumentScript.DOCS) {
            try (var vk = VkTestBackends.backend(RealDocumentScript.W, RealDocumentScript.H, 1f, true)) {
                RealDocumentScript.script(doc, vk, false, false, f -> { });
                int n = VkTestBackends.device(vk).context().validationErrorCount();
                if (n > 0) errors.put(doc + " " + VkTestBackends.device(vk).context().validationMessages().stream().limit(2).toList(), n);
            }
        }
        assertEquals(Map.of(), errors, "検証エラーのあった文書");
    }

    /**
     * BX-133: 同じ手順の Vulkan の画素が SOFTWARE と毎フレーム一致する（許容と既知の差は {@code golden/realdocs-gpu-known.txt}）。
     * CPU で動く lavapipe も同じ許容で比べる（BX-372。以前は BX-133A の不具合で落ちたので外していた）。
     */
    @Test
    void vulkanMatchesSoftwareEveryFrame() throws Exception {
        try (var probe = VkTestBackends.backend(8, 8)) {
            // 作れれば良い（CPU で動く lavapipe でも描く。BX-372）
        } catch (Throwable t) {
            Assumptions.abort("Vulkan を使えない: " + t);
        }
        List<String> bad = new ArrayList<>();
        Map<String, Integer> worst = new LinkedHashMap<>();
        RealDocumentScript.gpuVsSoftware("VK", () -> VkTestBackends.backend(RealDocumentScript.W, RealDocumentScript.H), bad, worst);
        System.out.println("BX-133 VK vs SOFTWARE max diff per doc: " + worst);
        assertEquals(List.of(), bad);
    }
}
