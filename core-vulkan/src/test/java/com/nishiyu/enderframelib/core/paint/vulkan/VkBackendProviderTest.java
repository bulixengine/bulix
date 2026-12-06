package com.nishiyu.enderframelib.core.paint.vulkan;

import static org.junit.jupiter.api.Assertions.*;

import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.GpuApi;
import com.nishiyu.enderframelib.api.TextureHandle;
import com.nishiyu.enderframelib.api.TextureKind;
import com.nishiyu.enderframelib.api.WebViewSurface;
import com.nishiyu.enderframelib.core.paint.gpu.GpuApiKind;
import com.nishiyu.enderframelib.core.paint.gpu.GpuBackendProvider;
import com.nishiyu.enderframelib.core.paint.gpu.GpuBackends;
import java.util.List;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * G4 の Vulkan の分（計画書 §3.8 M6c ⑤ で {@code :core} の {@code GpuModulesTest} から移した。Java 25 のこのモジュールは Java 21 の
 * {@code :core} の試験のクラスパスに載らない）: FFM 版の Vulkan の描画器が ServiceLoader で GL の次に見つかり、公開 API から使える。
 */
class VkBackendProviderTest {
    private static final String PAGE =
            "<body style=\"margin:0;background:#2040a0\"><div style=\"width:40px;height:30px;background:#e0a020\"></div></body>";

    @Test
    void providersAreDiscoveredInPriorityOrder() {
        List<GpuBackendProvider> found = GpuBackends.providers();
        assertEquals(List.of("gl", "vulkan"), found.stream().map(GpuBackendProvider::id).toList());
        assertEquals(List.of(GpuApiKind.GL, GpuApiKind.VULKAN), found.stream().map(GpuBackendProvider::api).toList());
    }

    @Test
    void gpuTargetWithVulkanGivesAVulkanImage() {
        WebViewSurface s = buildOrSkip(EnderEngine.html(PAGE).size(64, 48).target(EnderEngine.Target.GPU).gpu(GpuApi.VULKAN));
        try (s) {
            s.frame(0, true);
            TextureHandle t = s.texture().orElseThrow();
            assertEquals(TextureKind.VULKAN_IMAGE, t.kind());
            assertTrue(t.handle() != 0);
            assertEquals(64, t.width());
            assertEquals(48, t.height());
        }
    }

    @Test
    void autoFallsThroughToVulkanWhenGlIsUnavailable() {
        Assumptions.assumeFalse(glUsable(), "GL が使える環境では AUTO は GL（:core の GpuModulesTest が見る）");
        WebViewSurface s = buildOrSkip(EnderEngine.html(PAGE).size(64, 48).target(EnderEngine.Target.GPU));
        try (s) {
            s.frame(0, true);
            assertEquals(TextureKind.VULKAN_IMAGE, s.texture().orElseThrow().kind(), "GL が無ければ AUTO は Vulkan");
        }
    }

    private static boolean glUsable() {
        try (WebViewSurface s = EnderEngine.html(PAGE).size(16, 16).target(EnderEngine.Target.GPU).gpu(GpuApi.GL).build()) {
            return true;
        } catch (IllegalStateException | LinkageError e) {
            return false;
        }
    }

    private static WebViewSurface buildOrSkip(EnderEngine.Builder b) {
        try {
            return b.build();
        } catch (IllegalStateException | LinkageError e) {
            Assumptions.abort("GPU unavailable in this environment: " + e);
            return null;
        }
    }
}
