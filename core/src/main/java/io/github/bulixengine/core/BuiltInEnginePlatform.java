package io.github.bulixengine.core;

import io.github.bulixengine.core.l5_host.host_media.VideoDecoderBridge;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.EnginePrewarm;
import io.github.bulixengine.core.l5_host.EngineRuntime;
import io.github.bulixengine.core.l5_host.view_surface.extension_install.ExtensionInstaller;
import io.github.bulixengine.core.l5_host.view_surface.extension_install.Scene3DExtension;
import io.github.bulixengine.core.l5_host.native_window.ViewWindow;
import io.github.bulixengine.api_bridge.EngineInstance;
import io.github.bulixengine.api_bridge.EnginePlatform;
import io.github.bulixengine.api_bridge.EngineSpec;
import io.github.bulixengine.api_bridge.ViewSpec;
import io.github.bulixengine.spi.media.VideoDecoder;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/** {@link EnginePlatform} の実装（META-INF/services に登録）。 */
@ApiStatus.Internal
public final class BuiltInEnginePlatform implements EnginePlatform {
    @Override
    public EngineInstance createEngine(EngineSpec spec, BulixEngine owner) {
        return new EngineRuntime(spec, owner);
    }

    @Override
    public void openWindow(EngineInstance engine, ViewSpec spec, java.util.function.Consumer<? super View> setup) {
        ViewWindow.open(io.github.bulixengine.spi.window.WindowSystem.load(null), io.github.bulixengine.core.l1_base.primitives.Clock.SYSTEM,
                (EngineRuntime) engine, spec, setup);
    }

    @Override
    public String markdownToHtml(String markdown) {
        return io.github.bulixengine.core.l2_document.dom.html_parser.MarkdownParser.toHtml(markdown);
    }

    @Override
    public io.github.bulixengine.api.dom.DOMParser newDOMParser(List<io.github.bulixengine.spi.Extension> extensions) {
        var installed = ExtensionInstaller.install(extensions, io.github.bulixengine.core.l2_document.dom.document_object.HostVocabulary.EMPTY,
                io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG);
        installed.cleanup().close(); // 解析器が使うのはタグの展開だけで、終わりが無い（BX-374）
        return new io.github.bulixengine.core.l2_document.dom.document_object.InertDocumentParser(installed.vocabulary().tagMacros());
    }

    @Override
    public io.github.bulixengine.spi.Extension scene3dExtension() {
        return new Scene3DExtension();
    }

    @Override
    public io.github.bulixengine.api.HttpFetcher httpFetcher(io.github.bulixengine.api.NetworkPolicy policy) {
        return new io.github.bulixengine.core.l1_base.resource_access.SafeHttpClient(policy);
    }

    @Override
    public VideoDecoder osVideoDecoder(io.github.bulixengine.spi.media.NativeCall nativeCall, io.github.bulixengine.api.HttpFetcher http,
                                       java.util.function.LongSupplier maxBytes,
                                       java.util.function.Function<String, io.github.bulixengine.api.MediaResource> resources) {
        return VideoDecoderBridge.os(nativeCall, http, io.github.bulixengine.core.l1_base.primitives.Clock.SYSTEM, maxBytes, resources);
    }

    @Override
    public void preloadSystemFonts() {
        io.github.bulixengine.core.l1_base.text.font.SystemFonts.warmUpAsync();
    }

    @Override
    public java.util.concurrent.CompletableFuture<Void> prewarm() {
        return EnginePrewarm.start();
    }
}
