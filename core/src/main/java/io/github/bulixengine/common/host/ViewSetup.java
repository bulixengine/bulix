package io.github.bulixengine.common.host;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.document.SheetLoader;
import io.github.bulixengine.internal.ViewSpec;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.HostGpu;
import io.github.bulixengine.extension.ImageSource;
import io.github.bulixengine.extension.EncodedImage;
import io.github.bulixengine.extension.HostImage;
import io.github.bulixengine.extension.SurfaceImage;
import io.github.bulixengine.platform.media.VideoDecoder;
import io.github.bulixengine.core.HostServices;
import io.github.bulixengine.core.layout.LayoutWorkers;
import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.gpu.GpuBackendProvider;
import io.github.bulixengine.core.paint.gpu.GpuBackends;
import io.github.bulixengine.core.paint.resource.ImageProvider;
import io.github.bulixengine.core.paint.software.OverrideImages;
import io.github.bulixengine.core.paint.software.SoftwareRenderBackend;
import io.github.bulixengine.core.text.font.SystemFonts;
import io.github.bulixengine.core.text.font.WebFonts;
import io.github.bulixengine.core.text.model.FontResolver;
import io.github.bulixengine.host.ViewFont;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * ビュー（{@link EngineSurface}）の組み立ての部品（計画書 PUBLIC_API_DESIGN の M6f-2）: ビューの値から、書体の目録・画像の読み方・文脈の
 * 差し込み口・描画器の作り方を作る。どれもビューごとの値で、プロセスの既定（global の文脈・共有の {@code @font-face} の登録簿）を書き換えない。
 */
final class ViewSetup {
    private ViewSetup() {}

    /** 描画器の作り方（大きさを変えるたびに作り直す）。 */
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
     * 画像の読み方。拡張が登録したスキームの URL はその口だけが答え（M6f-5B）、ほかはビューの差し込みを先に引き、無ければ既定（HTTP を
     * 許すなら取得つき。動画だけを許すなら取得なし〈M6f-7G-3〉。動画の復号はエンジンの口、音はビューの出口）。既定はクラスパス・{@code data:}・基準のディレクトリの下のファイル・HTTP だけを読むので、
     * 登録の無いスキームの URL はどこにも届かない（{@code LocalFiles#hasForeignScheme}）。
     */
    static ImageProvider images(ViewSpec s, VideoDecoder videoDecoder, ExtensionInstaller.Installed extensions) {
        java.nio.file.Path local = s.localImages();
        var classpath = io.github.bulixengine.core.net.ClasspathResources.of(s.classpathResources());
        ImageProvider.Web web = s.webImages() || s.videos() ? ImageProvider.web(s.webImages(), local, classpath) : null;
        if (web != null) {
            web.videoSource(VideoDecoderBridge.adapt(videoDecoder));
        }
        ImageProvider base = web != null ? web : ImageProvider.standard(local, classpath);
        ImageSource view = s.images();
        if (view == null && extensions.images().isEmpty()) return base;
        return new OverrideImages(base, path -> {
            ImageSource scheme = extensions.imageFor(path);
            HostImage img = scheme != null ? scheme.load(path) : view != null ? view.load(path) : null;
            return switch (img) {
                case null -> null;
                case SurfaceImage raw -> new OverrideImages.Raw(raw.width(), raw.height(), raw.argb(), raw.cssWidth(), raw.cssHeight());
                case EncodedImage e -> new OverrideImages.Encoded(e.data()); // エンジンが復号する（M6f-7G）
            };
        });
    }

    /**
     * 解析の前の変換（{@code view.load(source, transform)}。論理の側で 1 回）。例外か {@code null} なら受け手の {@code onLoadFailed} へ知らせて
     * null（文書を替えない）。
     */
    static String transform(String source, io.github.bulixengine.host.DocumentTransform transform,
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
     * ビューの差し込み口（M6a-0・M6f-2）: ホストの既定 {@code base}（global）に、ビューの翻訳・資源と {@code @font-face} の登録簿・規則の受け手・
     * 読み手、エンジンの作業スレッドの池を足す。global は書き換えない。読み手はホストのものが無ければ {@code data:} の URL だけ（ファイルと
     * HTTP は読まない）。
     */
    static HostServices services(ViewSpec s, HostServices base, WebFonts registry, LayoutWorkers workers) {
        var h = base.withWebFonts(registry).withWorkers(workers)
                .withClasspath(io.github.bulixengine.core.net.ClasspathResources.of(s.classpathResources()));
        if (h.fontFaceRules() == null) h = h.withFontFaceRules(css -> io.github.bulixengine.core.text.font.FontFaceRules.extractAndRegister(css, null));
        if (h.fontReader() == null) h = h.withFontReader(io.github.bulixengine.core.text.font.FontSources.dataUrls());
        if (s.i18n() != null) {
            // 引数つきの翻訳（{@code {{i18n:key, arg…}}}）も同じ解決で訳し、訳文の書式（{@code %s}・{@code %1$s}）へ引数を入れる（M6f-7F。
            // 以前は MOD がプロセスに 1 つの文脈の欄へ書式を差し込んでいた）
            var resolver = s.i18n();
            h = h.withI18nResolver(resolver).withI18nFormatter((key, args) -> formatI18n(resolver.apply(key), args));
        }
        // 資源の本文: ビューの差し込み → ホストの既定 → ビューの資源の範囲の /assets/<ns>/<path>（M6f-7H-6）。ビューごとに 1 つの関数を
        // 作って文脈に置く（シートの雛形の鍵が関数の参照を含むので、引くたびに作らない）
        var fallback = base.resourceTextResolver() != null ? base.resourceTextResolver()
                : SheetLoader.defaultResourceTextResolver(h.classpath());
        if (s.resources() != null) {
            var fromHost = s.resources();
            h = h.withResourceTextResolver(name -> {
                String text = fromHost.apply(name);
                return text != null ? text : fallback.apply(name);
            });
        } else {
            h = h.withResourceTextResolver(fallback);
        }
        return h;
    }

    /**
     * 描画先の作り方。GPU なら、ホストの装置があればその上に、無ければエンジンの装置（{@code devices}。ビューの間で分け合う。M6f-4C）
     * の上に作る。作った実装を {@code gpuProvider[0]} に覚え、作り直すときも同じ実装を使う。
     */
    static BackendFactory backends(ViewSpec s, FontResolver fonts, ImageProvider images, GpuBackendProvider[] gpuProvider,
                                   EngineDevices devices) {
        int clear = s.clearColor();
        return switch (s.target()) {
            case SOFTWARE -> (cw, ch, r) -> new SoftwareRenderBackend(cw, ch, r).clearColor(clear).fonts(fonts).images(images);
            case GPU -> {
                HostGpu host = s.hostGpu();
                GpuApi api = s.gpuApi() == GpuApi.AUTO ? null : s.gpuApi();
                if (host != null) {
                    // ホストのデバイスは API が決まっている。AUTO ならそれに合わせ、食い違う指定は黙って別 API へ逃がさず断る
                    if (api == null) api = host.api();
                    else if (api != host.api()) {
                        throw new IllegalStateException("hostDevice(" + host.api() + ") と gpu(" + api + ") が食い違っている");
                    }
                }
                final GpuApi chosen = api;
                if (host != null) {
                    yield (cw, ch, r) -> {
                        if (gpuProvider[0] == null) gpuProvider[0] = GpuBackends.providerFor(host.api());
                        return gpu(GpuBackends.open(gpuProvider[0], cw, ch, r, host, null), fonts, images);
                    };
                }
                yield (cw, ch, r) -> {
                    GpuBackends.Opened d = devices.device(chosen); // 最初の GPU のビューが開き、後のビューは同じ装置を使う
                    gpuProvider[0] = d.provider();
                    return gpu(GpuBackends.open(d.provider(), cw, ch, r, null, d.context()), fonts, images);
                };
            }
        };
    }

    /** 装置の実装の面に載せたエンジンの描画器へ、ビューの書体と画像の読み方を渡す。 */
    private static RenderBackend gpu(io.github.bulixengine.core.paint.gpu.GpuRenderBackend b, FontResolver fonts, ImageProvider images) {
        b.fonts(fonts);
        b.resources().images(images);
        return b;
    }

    /**
     * {@code data-i18n} / {@code data-i18n-placeholder} / {@code data-i18n-title} を、差し込まれた翻訳で DOM へ反映する（論理の側）。
     * 翻訳を差し込んだビューだけが呼ぶ（既定の翻訳はキーを返すだけで、文書の本文をキーで潰してしまうため）。
     */
    static void applyI18n(StandaloneHost view) {
        if (applyI18nTo(view.root())) view.invalidate();
    }

    private static boolean applyI18nTo(io.github.bulixengine.core.dom.node.HtmlNode node) {
        if (node == null) return false;
        boolean changed = io.github.bulixengine.core.dom.Bindings.applyI18nAttributes(node);
        for (var child : new ArrayList<>(node.children())) changed |= applyI18nTo(child);
        return changed;
    }

    /** 利用者のコードの例外の受け口（{@code View.Builder#onError}。無ければログ）。 */
    static io.github.bulixengine.core.dom.node.UserErrors errors(ViewSpec s) {
        return io.github.bulixengine.core.dom.node.UserErrors.to(s.onError());
    }

    /** 利用者のコードを動かす口（例外の受け口・スクリプト）を、最初の文書より前に結ぶ。 */
    static void userCode(EngineView view, ViewSpec s) {
        view.errors(errors(s));
        view.scripts(s.scripts());
    }
}
