package io.github.bulixengine.vulkan;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.core.paint.RealDocumentScript;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * T2 の実文書の手順（{@link RealDocumentScript}）を Vulkan で流す（GL と SOFTWARE は {@code :core} の {@code RealDocumentFramesTest}。
 * 計画書 §3.8 M6c ⑤ で {@code :core} から移した）。
 */
class VkRealDocumentFramesTest {

    /**
     * T2b: 検証レイヤーつきの Vulkan で実文書 9 本の手順を流して、検証エラーが 0。以前は fx シェーダー（ぼかし・backdrop-filter）の
     * サンプラーと定数ブロックが同じ binding 0 になり、記述子の更新で検証レイヤーごと落ちた（{@code ShaderBindingConsistencyTest}）。
     * Vulkan・検証レイヤーが無い環境と、CPU 上のソフトウェア実装（WSL の lavapipe）では飛ばす。
     */
    @Test
    void validationIsCleanOnRealDocuments() throws Exception {
        try (var probe = VkTestBackends.backend(8, 8, 1f, true)) {
            Assumptions.assumeFalse(VkTestBackends.device(probe).context().isCpuDevice(), "Vulkan のデバイスが CPU 上のソフトウェア実装");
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
     * T2: 同じ手順の Vulkan の画素が SOFTWARE と毎フレーム一致する（許容と既知の差は {@code golden/realdocs-gpu-known.txt}）。
     * CPU 上のソフトウェア実装（WSL の lavapipe）は外す: voidwave の backdrop-filter のぼかしのパイプラインを作るところでネイティブに
     * 落ちる（T2b）。
     */
    @Test
    void vulkanMatchesSoftwareEveryFrame() throws Exception {
        try (var probe = VkTestBackends.backend(8, 8)) {
            Assumptions.assumeFalse(VkTestBackends.device(probe).context().isCpuDevice(), "Vulkan のデバイスが CPU 上のソフトウェア実装");
        } catch (Throwable t) {
            if (t instanceof org.opentest4j.TestAbortedException a) throw a;
            Assumptions.abort("Vulkan を使えない: " + t);
        }
        List<String> bad = new ArrayList<>();
        Map<String, Integer> worst = new LinkedHashMap<>();
        RealDocumentScript.gpuVsSoftware("VK", () -> VkTestBackends.backend(RealDocumentScript.W, RealDocumentScript.H), bad, worst);
        System.out.println("T2 VK vs SOFTWARE max diff per doc: " + worst);
        assertEquals(List.of(), bad);
    }
}
