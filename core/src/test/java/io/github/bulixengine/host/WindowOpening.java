package io.github.bulixengine.host;

import io.github.bulixengine.internal.EngineInstance;
import io.github.bulixengine.internal.EnginePlatform;
import io.github.bulixengine.internal.EngineSpec;
import io.github.bulixengine.internal.ViewSpec;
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
            public io.github.bulixengine.web.DOMParser newDOMParser(java.util.List<io.github.bulixengine.extension.Extension> extensions) {
                return real.newDOMParser(extensions);
            }

            @Override
            public io.github.bulixengine.extension.Extension scene3dExtension() {
                return real.scene3dExtension();
            }

            @Override
            public HttpFetcher httpFetcher(NetworkPolicy policy) {
                return real.httpFetcher(policy);
            }

            @Override
            public io.github.bulixengine.platform.media.VideoDecoder osVideoDecoder(io.github.bulixengine.platform.media.NativeCall nativeCall,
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
