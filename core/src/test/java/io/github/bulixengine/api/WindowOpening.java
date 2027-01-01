package io.github.bulixengine.api;

import io.github.bulixengine.api_bridge.EngineInstance;
import io.github.bulixengine.api_bridge.EnginePlatform;
import io.github.bulixengine.api_bridge.EngineSpec;
import io.github.bulixengine.api_bridge.ViewSpec;
import java.util.function.Consumer;

/**
 * 試験の口: {@link View.Builder#openWindow(Consumer)} を、窓の系と時計を差し込んだ開き方 {@code opener} で開く（BX-365I）。ビューの仕様の組み立て・
 * 併用できない指定の拒否・専用のエンジンの片付けは公開の口と同じ道を通る。
 */
public final class WindowOpening {
    /** エンジンとビューの仕様と初期化を受けて窓を開き、閉じるまで戻らない。 */
    @FunctionalInterface
    public interface Opener {
        void open(EngineInstance engine, ViewSpec spec, Consumer<? super View> setup);
    }

    private WindowOpening() {
    }

    public static void open(View.Builder builder, Consumer<? super View> setup, Opener opener) {
        EnginePlatform real = BulixEngine.platform();
        builder.openWindow(setup, new EnginePlatform() {
            @Override
            public EngineInstance createEngine(EngineSpec spec, BulixEngine owner) {
                return real.createEngine(spec, owner);
            }

            @Override
            public void openWindow(EngineInstance engine, ViewSpec spec, Consumer<? super View> s) {
                opener.open(engine, spec, s);
            }

            @Override
            public String markdownToHtml(String markdown) {
                return real.markdownToHtml(markdown);
            }

            @Override
            public io.github.bulixengine.api.dom.DOMParser newDOMParser(java.util.List<io.github.bulixengine.spi.Extension> extensions) {
                return real.newDOMParser(extensions);
            }

            @Override
            public io.github.bulixengine.spi.Extension scene3dExtension() {
                return real.scene3dExtension();
            }

            @Override
            public HttpFetcher httpFetcher(NetworkPolicy policy) {
                return real.httpFetcher(policy);
            }

            @Override
            public io.github.bulixengine.spi.media.VideoDecoder osVideoDecoder(io.github.bulixengine.spi.media.NativeCall nativeCall,
                                                                                    HttpFetcher http, java.util.function.LongSupplier maxBytes,
                                                                                    java.util.function.Function<String, MediaResource> resources) {
                return real.osVideoDecoder(nativeCall, http, maxBytes, resources);
            }

            @Override
            public void preloadSystemFonts() {
                real.preloadSystemFonts();
            }

            @Override
            public java.util.concurrent.CompletableFuture<Void> prewarm() {
                return real.prewarm();
            }
        });
    }
}
