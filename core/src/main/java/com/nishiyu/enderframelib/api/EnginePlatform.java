package com.nishiyu.enderframelib.api;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * {@link EnderEngine} の裏で実際に面を作る実装の SPI。api は実装パッケージに依存しないので、実装側
 * （エンジン本体）が {@link java.util.ServiceLoader} 経由でこれを提供する。利用者が直接触ることは無い。
 */
@ApiStatus.Internal
public interface EnginePlatform {

    /** 面の作り方の指定。 */
    record Spec(String html, int width, int height, float devicePixelRatio, int clearColor,
                EnderEngine.Target target, @Nullable PixelSink sink,
                java.util.List<SurfaceFont> fonts, boolean systemFonts,
                @Nullable ImageSource images, boolean webImages, @Nullable java.nio.file.Path localImages,
                com.nishiyu.enderframelib.api.spi.VideoDecoder videoDecoder,
                GpuApi gpuApi, @Nullable HostGpu hostGpu,
                @Nullable java.util.function.Function<String, String> i18n,
                @Nullable java.util.function.Function<String, String> resources,
                boolean manualTime, @Nullable ResourceBudget resourceBudget) {}

    WebViewSurface create(Spec spec);

    /** {@link EnderEngine#createEvent} の実体。 */
    default com.nishiyu.enderframelib.api.event.Event createEvent(String type, boolean bubbles, boolean cancelable) {
        throw new UnsupportedOperationException("createEvent");
    }

    /** {@link EnderEngine#createAbortController} の実体。 */
    default com.nishiyu.enderframelib.api.event.AbortSignal.Controller createAbortController() {
        throw new UnsupportedOperationException("createAbortController");
    }

    /** {@link EnderEngine.Builder#openWindow} の実体（窓を閉じるまで戻らない）。 */
    default void openWindow(String html, int width, int height) {
        throw new UnsupportedOperationException("openWindow");
    }

    /** {@link EnderEngine#resourceBudget} の実体。 */
    default ResourceBudget createResourceBudget(long cpuBytes, long gpuBytes) {
        throw new UnsupportedOperationException("resourceBudget");
    }

    /** {@link EnderEngine#workerThreads} の実体。 */
    default void workerThreads(int threads) {}
}
