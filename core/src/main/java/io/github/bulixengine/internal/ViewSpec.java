package io.github.bulixengine.internal;

import io.github.bulixengine.extension.Extension;
import io.github.bulixengine.extension.ImageSource;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ErrorReport;
import io.github.bulixengine.host.PixelSink;
import io.github.bulixengine.host.ScriptHost;
import io.github.bulixengine.host.ViewFont;
import io.github.bulixengine.host.ViewLifecycleListener;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.HostGpu;
import io.github.bulixengine.platform.media.AudioOutput;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * ビューの作り方（{@link io.github.bulixengine.host.View.Builder} の値。{@code extensions} は入れる順の拡張〈エンジンの既定 → ビューで
 * 足したもの〉、{@code lifecycle} は最初の文書より前に登録する寿命の知らせ、{@code classpathResources} はクラスパスの資源をエンジン自身の
 * 資源の後に探す口〈{@code View.Builder#classpathResources}・既定は作ったスレッドの文脈のクラスローダー。BX-367F〉）。起動用の橋 {@link EngineInstance#createView}・
 * {@link EnginePlatform#openWindow} へ渡す。モジュールの外へ出さない（BX-367D）。
 */
@ApiStatus.Internal
public record ViewSpec(String html, int width, int height, float devicePixelRatio, int clearColor,
                       BulixEngine.Target target, @Nullable PixelSink sink,
                       List<ViewFont> fonts, boolean systemFonts,
                       @Nullable ImageSource images, boolean webImages, boolean videos,
                       @Nullable java.util.function.Function<? super io.github.bulixengine.host.ElementHandle, ? extends AudioOutput> audio,
                       @Nullable Function<String, String> mediaNames, @Nullable Path localImages,
                       GpuApi gpuApi, @Nullable HostGpu hostGpu,
                       @Nullable Function<String, String> i18n,
                       @Nullable Function<String, String> resources, Function<String, java.io.InputStream> classpathResources,
                       boolean manualTime, boolean workerThread, boolean closesEngine, @Nullable ScriptHost scripts,
                       List<Extension> extensions, List<ViewLifecycleListener> lifecycle,
                       @Nullable Consumer<? super ErrorReport> onError) {}
