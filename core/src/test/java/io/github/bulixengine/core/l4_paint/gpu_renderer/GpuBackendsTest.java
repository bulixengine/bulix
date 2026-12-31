package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.platform.gpu.GpuContext;
import io.github.bulixengine.platform.gpu.GpuSurface;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-128: GPU 実装の選択ロジック（ServiceLoader の内側）。偽の実装で、優先順位・絞り込み・フォールバック・失敗の伝え方を確かめる。BX-365A で
 * 実装の口を文脈と面だけにした（描画器はエンジンが面の上に組む）ので、面を開く求めの寸法の換算と、描画器を作れないときに面を閉じることも見る。
 */
class GpuBackendsTest {

    /** 実際の装置は作らず、開いた順を記録する偽物。 */
    private static final class Fake implements GpuBackendProvider {
        final String id;
        final GpuApi api;
        final int priority;
        final boolean available;
        final RuntimeException failure;
        final List<String> log;

        Fake(String id, GpuApi api, int priority, boolean available, RuntimeException failure, List<String> log) {
            this.id = id;
            this.api = api;
            this.priority = priority;
            this.available = available;
            this.failure = failure;
            this.log = log;
        }

        @Override public String id() { return id; }
        @Override public GpuApi api() { return api; }
        @Override public int priority() { return priority; }
        @Override public boolean available() { return available; }

        @Override
        public GpuContext openContext() {
            log.add(id);
            if (failure != null) throw failure;
            return new GpuContext() {
                @Override public GpuApi api() { return api; }
                @Override public void close() { }
            };
        }

        final List<SurfaceRequest> requests = new ArrayList<>();

        @Override
        public GpuSurface openSurface(SurfaceRequest r) {
            requests.add(r);
            throw new IllegalStateException("面を開けない");
        }
    }

    @Test
    void providersAreSortedByHigherPriorityFirstThenId() {
        List<String> log = new ArrayList<>();
        var sorted = GpuBackends.providers(List.of(
                new Fake("vulkan", GpuApi.VULKAN, 10, true, null, log),
                new Fake("b", GpuApi.GL, 20, true, null, log),
                new Fake("low", GpuApi.GL, -5, true, null, log),
                new Fake("a", GpuApi.GL, 20, true, null, log)));
        assertEquals(List.of("a", "b", "vulkan", "low"), sorted.stream().map(GpuBackendProvider::id).toList(),
                "大きいほど先（WindowSystem#priority と同じ向き。BX-367C）、同じなら名前順");
    }

    @Test
    void autoPicksTheFirstUsableByPriority() {
        List<String> log = new ArrayList<>();
        var c = GpuBackends.openContext(null, List.of(
                new Fake("gl", GpuApi.GL, 20, true, null, log), new Fake("vk", GpuApi.VULKAN, 10, true, null, log)));
        assertEquals("gl", c.provider().id());
        assertEquals(List.of("gl"), log, "使える実装が見つかったら、あとの実装の装置は開かない");
    }

    @Test
    void autoSkipsUnavailableAndFallsBackWhenCreationFails() {
        List<String> log = new ArrayList<>();
        var c = GpuBackends.openContext(null, List.of(
                new Fake("gl", GpuApi.GL, 30, false, null, log),
                new Fake("vk1", GpuApi.VULKAN, 20, true, new IllegalStateException("no device"), log),
                new Fake("vk2", GpuApi.VULKAN, 10, true, null, log)));
        assertEquals("vk2", c.provider().id());
        assertEquals(List.of("vk1", "vk2"), log, "使えない実装は装置を開かない・失敗した実装の次へ進む");
    }

    @Test
    void explicitApiOnlyTriesThatApi() {
        List<String> log = new ArrayList<>();
        var c = GpuBackends.openContext(GpuApi.VULKAN, List.of(
                new Fake("gl", GpuApi.GL, 20, true, null, log), new Fake("vk", GpuApi.VULKAN, 10, true, null, log)));
        assertEquals("vk", c.provider().id());
        assertEquals(List.of("vk"), log);
    }

    @Test
    void explicitApiDoesNotFallBackToAnotherApi() {
        List<String> log = new ArrayList<>();
        var e = assertThrows(IllegalStateException.class, () -> GpuBackends.openContext(GpuApi.VULKAN, List.of(
                new Fake("gl", GpuApi.GL, 20, true, null, log),
                new Fake("vk", GpuApi.VULKAN, 10, true, new IllegalStateException("no device"), log))));
        assertEquals(List.of("vk"), log, "Vulkan を頼まれたら GL へ逃げない");
        assertTrue(e.getMessage().contains("vk"));
        assertEquals("no device", e.getCause().getMessage(), "原因を握りつぶさない");
    }

    @Test
    void failuresAreChainedAsSuppressed() {
        List<String> log = new ArrayList<>();
        var e = assertThrows(IllegalStateException.class, () -> GpuBackends.openContext(null, List.of(
                new Fake("a", GpuApi.GL, 20, true, new IllegalStateException("first"), log),
                new Fake("b", GpuApi.VULKAN, 10, true, new IllegalStateException("second"), log))));
        assertEquals("first", e.getCause().getMessage());
        assertEquals(1, e.getSuppressed().length);
        assertEquals("second", e.getSuppressed()[0].getMessage());
    }

    @Test
    void missingModuleNamesTheModuleToAdd() {
        var none = assertThrows(IllegalStateException.class, () -> GpuBackends.openContext(GpuApi.GL, List.of()));
        assertTrue(none.getMessage().contains("core-lwjgl"), none.getMessage());
        var vk = assertThrows(IllegalStateException.class, () -> GpuBackends.openContext(GpuApi.VULKAN, List.of()));
        assertTrue(vk.getMessage().contains("core-vulkan"), vk.getMessage());
        var unavailable = assertThrows(IllegalStateException.class, () -> GpuBackends.openContext(GpuApi.GL,
                List.of(new Fake("gl", GpuApi.GL, 10, false, null, new ArrayList<>()))));
        assertTrue(unavailable.getMessage().contains("使えません"), unavailable.getMessage());
    }

    @Test
    void openRequestsTheSurfaceInDevicePixels() {
        Fake gl = new Fake("gl", GpuApi.GL, 10, true, null, new ArrayList<>());
        assertThrows(IllegalStateException.class, () -> GpuBackends.open(gl, 101, 33, 1.5f, null, null));
        assertEquals(List.of(new GpuBackendProvider.SurfaceRequest(152, 50, null, null)), gl.requests,
                "面は CSS px × 倍率を丸めた画素で求める");
        assertThrows(IllegalArgumentException.class, () -> GpuBackends.open(gl, 10, 10, 0f, null, null));
        assertEquals(1, gl.requests.size(), "倍率が正でなければ面を開かない");
    }

    @Test
    void surfaceRequestRejectsNonPositiveSizes() {
        assertThrows(IllegalArgumentException.class, () -> new GpuBackendProvider.SurfaceRequest(0, 1, null, null));
        assertThrows(IllegalArgumentException.class, () -> new GpuBackendProvider.SurfaceRequest(1, -1, null, null));
    }

    @Test
    void rendererClosesTheSurfaceWhenItCannotBeBuilt() {
        List<String> closed = new ArrayList<>();
        GpuSurface broken = new GpuSurface() {
            @Override public io.github.bulixengine.platform.gpu.GpuDevice device() { throw new IllegalStateException("装置が無い"); }
            @Override public void close() { closed.add("closed"); }
        };
        assertThrows(RuntimeException.class, () -> GpuBackends.renderer(broken, 8, 8, 1f));
        assertEquals(List.of("closed"), closed, "描画器を作れなければ、受け取った面を閉じて投げる（面を漏らさない）");
    }
}
