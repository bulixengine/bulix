package io.github.bulixengine.core.paint.gpu;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.ServiceLoader;

/** クラスパスにある {@link GpuBackendProvider} から、要求に合う描画先を作る。 */
public final class GpuBackends {
    private GpuBackends() {}

    /** 開いた装置と、それを開いた実装（エンジンが持つ。M6f-4C）。 */
    public record Opened(GpuDevice device, GpuBackendProvider provider) {}

    /** 見つかった実装（優先度順）。 */
    public static List<GpuBackendProvider> providers() {
        return providers(ServiceLoader.load(GpuBackendProvider.class, GpuBackendProvider.class.getClassLoader()));
    }

    static List<GpuBackendProvider> providers(Iterable<GpuBackendProvider> source) {
        List<GpuBackendProvider> out = new ArrayList<>();
        for (GpuBackendProvider p : source) out.add(p);
        out.sort(Comparator.comparingInt(GpuBackendProvider::priority).thenComparing(GpuBackendProvider::id));
        return out;
    }

    /**
     * @param api {@code null} は自動（優先度順に、使える最初のもの）。指定したときはその API だけを試す
     * @throws IllegalStateException 実装が無い・全て作れなかった（原因は suppressed に積む）
     */
    public static Opened openDevice(GpuApiKind api) {
        return openDevice(api, providers());
    }

    /** ホストの装置（{@code api} が決まっている）に描く実装: その API の使える最初の実装。無ければ {@link IllegalStateException}。 */
    public static GpuBackendProvider providerFor(GpuApiKind api) {
        boolean any = false;
        for (GpuBackendProvider p : providers()) {
            if (p.api() != api) continue;
            any = true;
            if (p.available()) return p;
        }
        throw missing(api, any);
    }

    static Opened openDevice(GpuApiKind api, List<GpuBackendProvider> candidates) {
        IllegalStateException failure = null;
        boolean anyForApi = false;
        for (GpuBackendProvider p : candidates) {
            if (api != null && p.api() != api) continue;
            anyForApi = true;
            if (!p.available()) continue;
            try {
                return new Opened(p.openDevice(), p);
            } catch (RuntimeException | LinkageError e) {
                if (failure == null) failure = new IllegalStateException("GPU の装置を開けませんでした: " + p.id(), e);
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
        throw missing(api, anyForApi);
    }

    private static IllegalStateException missing(GpuApiKind api, boolean anyForApi) {
        return new IllegalStateException(anyForApi
                ? "GPU 実装は見つかりましたが、この環境では使えません（" + (api == null ? "AUTO" : api) + "）"
                : "GPU 実装がクラスパスにありません（" + (api == null ? "core-gl か core-vulkan" : api == GpuApiKind.GL ? "core-gl" : "core-vulkan") + " を足してください）");
    }
}
