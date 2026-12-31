package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.core.l4_paint.gpu_renderer.host_lent_device.LentSurface;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuShared;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.HostGpu;
import io.github.bulixengine.platform.gpu.HostTurn;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.platform.gpu.GpuContext;
import io.github.bulixengine.platform.gpu.GpuSurface;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * クラスパスにある装置の実装（{@link GpuBackendProvider}）から面を開き、その上にエンジンの描画器 {@link GpuRenderBackend} を載せる
 * （BX-365A: 実装は装置と面だけを作り、描画器はここで組む）。
 */
public final class GpuBackends {
    private GpuBackends() {}

    /** 開いた文脈と、それを開いた実装（エンジンが持つ。BX-362C）。 */
    public record Opened(GpuContext context, GpuBackendProvider provider) {}

    /** 見つかった実装（優先度順）。 */
    public static List<GpuBackendProvider> providers() {
        return providers(ServiceLoader.load(GpuBackendProvider.class, GpuBackendProvider.class.getClassLoader()));
    }

    static List<GpuBackendProvider> providers(Iterable<GpuBackendProvider> source) {
        List<GpuBackendProvider> out = new ArrayList<>();
        for (GpuBackendProvider p : source) out.add(p);
        // 大きいほど先、同じなら名前順（WindowSystem#choose と同じ向き。BX-367C）
        out.sort(Comparator.comparingInt(GpuBackendProvider::priority).reversed().thenComparing(GpuBackendProvider::id));
        return out;
    }

    /**
     * @param api {@code null} か {@link GpuApi#AUTO} は自動（優先度順に、使える最初のもの）。指定したときはその API だけを試す
     * @throws java.lang.IllegalStateException 実装が無い・全て作れなかった（原因は suppressed に積む）
     */
    public static Opened openContext(GpuApi api) {
        return openContext(api, providers());
    }

    /** {@code api}（{@code null} か {@link GpuApi#AUTO} は優先度順）の使える最初の実装。無ければ {@code IllegalStateException}。 */
    public static GpuBackendProvider providerFor(GpuApi api) {
        return first(api, GpuBackendProvider::available);
    }

    /** ホストの場所（{@code api} の文脈・装置）を借りて描ける最初の実装。無ければ {@code IllegalStateException}。 */
    public static GpuBackendProvider providerOnHost(GpuApi api) {
        return first(api, GpuBackendProvider::availableOnHost);
    }

    private static GpuBackendProvider first(GpuApi api, Predicate<GpuBackendProvider> usable) {
        GpuApi want = api == GpuApi.AUTO ? null : api;
        boolean any = false;
        for (GpuBackendProvider p : providers()) {
            if (want != null && p.api() != want) continue;
            any = true;
            if (usable.test(p)) return p;
        }
        throw missing(want, any);
    }

    static Opened openContext(GpuApi api, List<GpuBackendProvider> candidates) {
        GpuApi want = api == GpuApi.AUTO ? null : api;
        IllegalStateException failure = null;
        boolean anyForApi = false;
        for (GpuBackendProvider p : candidates) {
            if (want != null && p.api() != want) continue;
            anyForApi = true;
            if (!p.available()) continue;
            try {
                return new Opened(p.openContext(), p);
            } catch (RuntimeException | LinkageError e) {
                if (failure == null) failure = new IllegalStateException("GPU の装置を開けませんでした: " + p.id(), e);
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
        throw missing(want, anyForApi);
    }

    private static IllegalStateException missing(GpuApi api, boolean anyForApi) {
        return new IllegalStateException(anyForApi
                ? "GPU 実装は見つかりましたが、この環境では使えません（" + (api == null ? "AUTO" : api) + "）"
                : "GPU 実装がクラスパスにありません（" + (api == null ? "core-lwjgl か core-vulkan" : api == GpuApi.GL ? "core-lwjgl" : "core-vulkan") + " を足してください）");
    }

    /** 面 {@code surface} に描画器を載せる（描画器が面の持ち主になる。作れなければ面を閉じて投げる）。 */
    public static GpuRenderBackend renderer(GpuSurface surface, int cssW, int cssH, float devicePixelRatio) {
        return new GpuRenderBackend(surface, cssW, cssH, devicePixelRatio);
    }

    /** 実装 {@code provider} の面に、ほかと何も分け合わない描画器を載せる（引数は {@link #open(GpuBackendProvider, int, int, float, HostGpu, GpuContext, GpuShared)}）。 */
    public static GpuRenderBackend open(GpuBackendProvider provider, int cssW, int cssH, float devicePixelRatio, HostGpu host, GpuContext context) {
        return open(provider, cssW, cssH, devicePixelRatio, host, context, GpuShared.alone());
    }

    /**
     * 実装 {@code provider} の面（{@code host}・{@code context} は {@link GpuBackendProvider.SurfaceRequest} と同じ。{@code host} は GL か Vulkan）に、
     * {@code shared} を分け合う描画器を載せる。
     */
    public static GpuRenderBackend open(GpuBackendProvider provider, int cssW, int cssH, float devicePixelRatio, HostGpu host, GpuContext context, GpuShared shared) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        var request = new GpuBackendProvider.SurfaceRequest(px(cssW, devicePixelRatio), px(cssH, devicePixelRatio), host, context);
        // ホストの場所を借りる面は、作るところからホストの番の中（BX-398）
        return new GpuRenderBackend(host == null ? provider.openSurface(request) : lent(host.turn(), () -> provider.openSurface(request)), cssW, cssH, devicePixelRatio, shared);
    }

    /** ホストが渡した装置 {@code host} の上の描画器（GL・Vulkan の実装を使わない。装置はホストが閉じる）。 */
    public static GpuRenderBackend open(HostGpu.Device host, int cssW, int cssH, float devicePixelRatio, GpuShared shared) {
        return new GpuRenderBackend(lent(host.turn(), () -> host::device), cssW, cssH, devicePixelRatio, shared);
    }

    /** {@code opener} が作る面を、ホストの番 {@code turn} の中だけで使う面にする（{@code opener} も番の中で呼ぶ。BX-398）。 */
    public static GpuSurface lent(HostTurn turn, Supplier<? extends GpuSurface> opener) {
        return LentSurface.open(turn, opener);
    }

    /** {@code api} の実装で、自前の文脈の窓の無い描画器を作る（試験・計測・PNG の書き出し）。 */
    public static GpuRenderBackend offscreen(GpuApi api, int cssW, int cssH, float devicePixelRatio) {
        return open(providerFor(api), cssW, cssH, devicePixelRatio, null, null);
    }

    /** OpenGL の自前の文脈の窓の無い描画器（倍率 1）。 */
    public static GpuRenderBackend gl(int cssW, int cssH) {
        return gl(cssW, cssH, 1f);
    }

    /** OpenGL の自前の文脈の窓の無い描画器。 */
    public static GpuRenderBackend gl(int cssW, int cssH, float devicePixelRatio) {
        return offscreen(GpuApi.GL, cssW, cssH, devicePixelRatio);
    }

    private static int px(int css, float dpr) {
        return Math.max(1, Math.round(css * dpr));
    }
}
