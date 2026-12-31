package io.github.bulixengine.core.l5_host.view_surface.view_ports;

import io.github.bulixengine.core.l5_host.host_media.VideoDecoderBridge;
import io.github.bulixengine.core.l5_host.document_loading.SheetLoader;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.EngineResources;
import io.github.bulixengine.core.l5_host.view_surface.extension_install.ExtensionInstaller;
import io.github.bulixengine.internal.ViewSpec;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.HostGpu;
import io.github.bulixengine.extension.ImageSource;
import io.github.bulixengine.extension.EncodedImage;
import io.github.bulixengine.extension.HostImage;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.platform.media.VideoDecoder;
import io.github.bulixengine.core.l5_host.engine_context.HostServices;
import io.github.bulixengine.core.l3_layout.LayoutWorkers;
import io.github.bulixengine.core.l4_paint.RenderBackend;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.image_resources.ImageStore;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.OverrideImages;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.font.WebFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.host.ErrorReport;
import io.github.bulixengine.host.ViewFont;
import org.jetbrains.annotations.Nullable;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/**
 * ビュー（{@code EngineSurface}）の組み立ての部品（計画書 §2.5 の BX-360）: ビューの値から、書体の目録・画像の読み方・文脈の
 * 差し込み口・描画器の作り方を作る。どれもビューごとの値で、プロセスの既定（global の文脈・共有の {@code @font-face} の登録簿）を書き換えない。
 */
public final class ViewSetup {
    private ViewSetup() {}

    /** 描画器の作り方（ビューと追加の出力に 1 つずつ。大きさの変更は {@link RenderBackend#resize}）。 */
    interface BackendFactory {
        RenderBackend create(int widthCss, int heightCss, float devicePixelRatio);
    }

    /**
     * ビューの書体の目録。持ち込みが無く OS の書体を使うなら共有の目録の面のまま（{@code @font-face} の登録簿だけビューのものにする）。
     * 読めない書体は例外。
     */
    static SystemFonts fonts(ViewSpec s, WebFonts registry) {
        SystemFonts base = s.systemFonts() ? SystemFonts.system() : new SystemFonts(List.of(), java.util.Locale.getDefault());
        if (s.fonts().isEmpty()) return base.withWebFonts(registry);
        List<SystemFonts.Face> extra = new ArrayList<>();
        for (ViewFont f : s.fonts()) {
            String name = f.family().trim().toLowerCase(java.util.Locale.ROOT);
            if (f.data() != null) {
                if (!WebFonts.isUsable(f.data())) throw new IllegalArgumentException("書体として開けません: " + f.family());
                extra.add(new SystemFonts.Face(null, 0, java.util.Set.of(name), f.family().trim() + " (view)", f.weight(), f.italic(), 5,
                        new SystemFonts.MemoryFont(f.data())));
            } else {
                if (!WebFonts.isUsableFile(f.file())) throw new IllegalArgumentException("書体として開けません: " + f.file());
                // 開いた書体はプロセスで共有する表（面の値が鍵）に入るので、表示名にファイルの版（大きさと更新時刻）を入れる: 同じパスを書き換えた
                // ファイルを、前の版を開いたビューの書体で使い回さない（同一性を保証できない入力は共有しない）
                extra.add(new SystemFonts.Face(f.file().toAbsolutePath(), 0, java.util.Set.of(name),
                        f.family().trim() + " (view " + fileVersion(f.file()) + ")", f.weight(), f.italic(), 5));
            }
        }
        return base.withFaces(extra).withWebFonts(registry);
    }

    /** ファイルの版（大きさと更新時刻）。読めなければ例外。 */
    private static String fileVersion(java.nio.file.Path file) {
        try {
            return Files.size(file) + ":" + Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            throw new IllegalArgumentException("書体として開けません: " + file, e);
        }
    }

    /**
     * 画像の読み方。拡張が登録したスキームの URL はその口だけが答え（BX-363B）、ほかはビューの差し込みを先に引き、無ければ既定（HTTP を
     * 許すなら取得つき。動画だけを許すなら取得なし〈BX-366C〉。動画の復号はエンジンの口、音はビューの出口）。既定はクラスパス・{@code data:}・基準のディレクトリの下のファイル・HTTP だけを読むので、
     * 登録の無いスキームの URL はどこにも届かない（{@code LocalFiles#hasForeignScheme}）。画素はエンジンの置き場 {@code store} が持つ（BX-396）。
     * 使い終えた画像の知らせ（{@link ImageSource#unused}）が投げたら、{@code errors} へ報告して続ける（BX-404）。
     */
    static ImageProvider images(ViewSpec s, ImageStore store, VideoDecoder videoDecoder, ExtensionInstaller.Installed extensions, UserErrors errors) {
        boolean videos = s.webImages() || s.videos();
        ImageProvider.Web base = ImageProvider.view(store, s.webImages(), videos, s.localImages(),
                io.github.bulixengine.core.l1_base.resource_access.ClasspathResources.of(s.classpathResources()));
        if (videos) base.videoSource(VideoDecoderBridge.adapt(videoDecoder)).mediaNames(mediaNames(s.mediaNames(), errors));
        ImageSource view = s.images();
        if (view == null && extensions.images().isEmpty()) return base;
        return new OverrideImages(base, path -> {
            ImageSource source = sourceOf(path, view, extensions);
            HostImage img = source != null ? source.load(path) : null;
            return switch (img) {
                case null -> null;
                case SurfaceImage raw -> new OverrideImages.Raw(raw.width(), raw.height(), raw.argb(), raw.cssWidth(), raw.cssHeight());
                case EncodedImage e -> new OverrideImages.Encoded(e.data()); // エンジンが復号する（BX-366）
            };
        }, path -> {
            ImageSource source = sourceOf(path, view, extensions);
            return source != null && source.isPending(path);
        }, !hearsUnused(view) && extensions.images().values().stream().noneMatch(ViewSetup::hearsUnused) ? null : path -> {
            ImageSource source = sourceOf(path, view, extensions);
            if (source == null) return;
            try {
                source.unused(path);
            } catch (RuntimeException e) {
                errors.report(ErrorReport.Source.TASK, path, e);
            }
        });
    }

    /** 画像 {@code path} に答える口: 拡張が登録したスキームならその口、ほかはビューの差し込み（無ければ null）。 */
    @Nullable
    private static ImageSource sourceOf(String path, @Nullable ImageSource view, ExtensionInstaller.Installed extensions) {
        ImageSource scheme = extensions.imageFor(path);
        return scheme != null ? scheme : view;
    }

    /** 口が使い終えた画像の知らせを受けるか（既定のままの、何もしない口しか無いビューでは、使う画像を数えない。BX-404）。 */
    private static boolean hearsUnused(@Nullable ImageSource s) {
        if (s == null) return false;
        try {
            return s.getClass().getMethod("unused", String.class).getDeclaringClass() != ImageSource.class;
        } catch (NoSuchMethodException e) {
            return true;
        }
    }

    /**
     * 解析の前の変換（{@code view.load(source, transform)}。論理の側で 1 回）。例外か {@code null} なら受け手の {@code onLoadFailed} へ知らせて
     * null（文書を替えない）。
     */
    public static String transform(String source, io.github.bulixengine.host.DocumentTransform transform,
                            List<io.github.bulixengine.host.ViewLifecycleListener> listeners) {
        try {
            String html = transform.toHtml(source);
            if (html == null) throw new IllegalStateException("文書の変換が null を返した");
            return html;
        } catch (RuntimeException e) {
            for (var l : listeners) l.onLoadFailed(e);
            return null;
        }
    }

    /**
     * 頁の {@code <video>}・{@code <audio>} の名前の読み替え（{@code View.Builder#mediaNames}。BX-404）。null を返した名前と、口が投げた名前（1 度報告する）は、
     * 書かれたまま開く。
     */
    static UnaryOperator<String> mediaNames(@Nullable Function<String, String> host, UserErrors errors) {
        if (host == null) return UnaryOperator.identity();
        return src -> {
            String name = null;
            try {
                name = host.apply(src);
            } catch (RuntimeException e) {
                errors.report(ErrorReport.Source.TASK, src, e);
            }
            return name != null ? name : src;
        };
    }

    /** 動画の音の出口を {@code p} の取得つきの読み方へ渡す。 */
    static void audio(ImageProvider p, ImageProvider.AudioSinks sinks) {
        if (p instanceof ImageProvider.Web w) w.audio(sinks);
        else if (p instanceof OverrideImages o) o.audio(sinks);
    }

    static void closeImages(ImageProvider p) {
        if (p instanceof ImageProvider.Web w) w.close();
        else if (p instanceof OverrideImages o) o.close();
    }

    /** 訳文 {@code text} の書式へ {@code args} を入れる（書式が合わなければ訳文のまま）。 */
    static String formatI18n(String text, Object[] args) {
        if (text == null || args == null || args.length == 0 || text.indexOf('%') < 0) return text;
        try {
            return String.format(java.util.Locale.ROOT, text, args);
        } catch (java.util.IllegalFormatException e) {
            return text;
        }
    }

    /**
     * ビューの差し込み口（BX-337・BX-360）: ホストの既定 {@code base}（global）に、ビューの翻訳・資源と {@code @font-face} の登録簿・規則の受け手・
     * 読み手、エンジンの作業スレッドの池を足す。global は書き換えない。読み手はホストのものが無ければ {@code data:} の URL だけ（ファイルと
     * HTTP は読まない）。
     */
    static HostServices services(ViewSpec s, HostServices base, WebFonts registry, LayoutWorkers workers) {
        var h = base.base(b -> b.withWebFonts(registry)).withWorkers(workers)
                .base(b -> b.withClasspath(io.github.bulixengine.core.l1_base.resource_access.ClasspathResources.of(s.classpathResources())));
        if (h.base().fontFaceRules() == null) h = h.base(b -> b.withFontFaceRules(css -> io.github.bulixengine.core.l1_base.text.font.FontFaceRules.extractAndRegister(css, null)));
        if (h.base().fontReader() == null) h = h.base(b -> b.withFontReader(io.github.bulixengine.core.l1_base.text.font.FontSources.dataUrls()));
        if (s.i18n() != null) {
            // 引数つきの翻訳（{@code {{i18n:key, arg…}}}）も同じ解決で訳し、訳文の書式（{@code %s}・{@code %1$s}）へ引数を入れる（BX-365F。
            // 以前は MOD がプロセスに 1 つの文脈の欄へ書式を差し込んでいた）
            var resolver = s.i18n();
            h = h.document(d -> d.withI18nResolver(resolver).withI18nFormatter((key, args) -> formatI18n(resolver.apply(key), args)));
        }
        // 資源の本文: ビューの差し込み → ホストの既定 → ビューの資源の範囲の /assets/<ns>/<path>（BX-367F）。ビューごとに 1 つの関数を
        // 作って文脈に置く（シートの雛形の鍵が関数の参照を含むので、引くたびに作らない）
        var fallback = base.document().resourceTextResolver() != null ? base.document().resourceTextResolver()
                : SheetLoader.defaultResourceTextResolver(h.base().classpath());
        if (s.resources() != null) {
            var fromHost = s.resources();
            h = h.document(d -> d.withResourceTextResolver(name -> {
                String text = fromHost.apply(name);
                return text != null ? text : fallback.apply(name);
            }));
        } else {
            h = h.document(d -> d.withResourceTextResolver(fallback));
        }
        return h;
    }

    /**
     * 描画先の作り方。GPU なら、GPU へ命令する者（{@link HostGpu} の表）を 1 つ選ぶ: ホストが渡した装置、ホストの場所を借りる GL・Vulkan の実装、
     * 何も渡されなければエンジンの装置（{@code engine.devices()}。ビューの間で分け合う。BX-362C）。ホストの場所で描けないときに自前の装置へは逃げない。
     * 使った実装を {@code gpuProvider[0]} に覚え、追加の出力も同じ実装を使う。
     */
    static BackendFactory backends(ViewSpec s, FontResolver fonts, ImageProvider images, GpuBackendProvider[] gpuProvider,
                                   EngineResources engine) {
        int clear = s.clearColor();
        return switch (s.target()) {
            case SOFTWARE -> (cw, ch, r) -> new SoftwareRenderBackend(cw, ch, r).clearColor(clear).fonts(fonts).images(images);
            case GPU -> {
                HostGpu host = s.hostGpu();
                GpuApi api = s.gpuApi() == GpuApi.AUTO ? null : s.gpuApi();
                if (host != null) {
                    // ホストのデバイスは API が決まっている。AUTO ならそれに合わせ、食い違う指定は黙って別 API へ逃がさず断る
                    if (api != null && api != host.api()) {
                        throw new IllegalStateException("hostDevice(" + host.api() + ") と gpu(" + api + ") が食い違っている");
                    }
                    if (host instanceof HostGpu.Device d) yield (cw, ch, r) -> gpu(GpuBackends.open(d, cw, ch, r, engine.gpu()), fonts, images);
                    yield (cw, ch, r) -> {
                        if (gpuProvider[0] == null) gpuProvider[0] = GpuBackends.providerOnHost(host.api());
                        return gpu(GpuBackends.open(gpuProvider[0], cw, ch, r, host, null, engine.gpu()), fonts, images);
                    };
                }
                if (api == GpuApi.HOST) throw new IllegalStateException("gpu(HOST) は hostDevice(HostGpu.device(...)) と一緒に使う");
                yield (cw, ch, r) -> {
                    GpuBackends.Opened d = engine.devices().device(api); // 最初の GPU のビューが開き、後のビューは同じ装置を使う
                    gpuProvider[0] = d.provider();
                    return gpu(GpuBackends.open(d.provider(), cw, ch, r, null, d.context(), engine.gpu()), fonts, images);
                };
            }
        };
    }

    /** 装置の実装の面に載せたエンジンの描画器へ、ビューの書体と画像の読み方を渡す。 */
    private static RenderBackend gpu(io.github.bulixengine.core.l4_paint.gpu_renderer.GpuRenderBackend b, FontResolver fonts, ImageProvider images) {
        b.fonts(fonts);
        b.resources().images(images);
        return b;
    }
}
