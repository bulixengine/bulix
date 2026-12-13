package com.nishiyu.enderframelib.api;

import java.util.Objects;
import java.util.ServiceLoader;
import org.jetbrains.annotations.ApiStatus;

/**
 * エンジンを数行で組み込むための統合エントリーポイント。
 *
 * <pre>{@code
 * // ヘッドレス（CPU・Pixmap）
 * try (WebViewSurface s = EnderEngine.html("<h1>Hello</h1>").size(640, 360).build()) {
 *     s.frame(0, true);
 *     s.writePng(Path.of("out.png"));
 * }
 * // カスタムホスト（描くたびに画素を受け取る）
 * EnderEngine.html(page).size(320, 200).sink((px, w, h) -> upload(px, w, h)).build();
 * // 窓（GLFW + OpenGL。core-lwjgl が要る。閉じるまで戻らない）
 * EnderEngine.html(page).size(1024, 768).openWindow();
 * }</pre>
 *
 * 描画先は {@link Target}（CPU のヘッドレス / GPU のオフスクリーン）で選び、{@link Builder#sink} でホストへ画素を渡せる。
 * Minecraft は要らない。
 */
@ApiStatus.AvailableSince("1.0")
public final class EnderEngine {
    private EnderEngine() {}

    /** 組み込みの描画先。 */
    public enum Target {
        /** CPU のソフトウェア描画（ヘッドレス。GL 不要。既定）。 */
        SOFTWARE,
        /**
         * GPU 描画。使う API は {@link Builder#gpu(GpuApi)}（既定 {@link GpuApi#AUTO}）。実装モジュール
         * （{@code core-gl} / {@code core-vulkan}）がクラスパスに無ければ {@link Builder#build} が例外にする。
         */
        GPU,
        /** {@link #GPU} と {@link GpuApi#GL} の別名（従来の名前。{@link Builder#gpu} は無視される）。 */
        GPU_OFFSCREEN
    }

    /** HTML 文字列から面の組み立てを始める。 */
    public static Builder html(String html) {
        return new Builder(Objects.requireNonNull(html, "html"));
    }

    /**
     * HTML 文字列を使わずに空の文書（{@code <html><head/><body/>}）から面の組み立てを始める。
     * {@link com.nishiyu.enderframelib.api.ui.UI} 等で 1 から画面を構築する用途向け。
     */
    public static Builder empty() {
        return new Builder("");
    }

    /**
     * エンジンが使うワーカースレッドの数を決める（プロセス全体。レイアウトの並列実行とソフトウェア描画のタイル実行に効く）。
     * 既定は論理コア数 − 1（エンジンはシステムプロパティを読まない。起動引数で決めたいホストは自分で読んでここへ渡す）。ゲームなど、ほかの処理とコアを
     * 分け合うホストは小さい値にする。1 以下なら呼び出したスレッドだけで動く。描画結果はこの値に依らない。
     * フレームの外（{@link WebViewSurface#frame} を呼んでいないとき）に呼ぶこと。
     */
    public static void workerThreads(int threads) {
        platform().workerThreads(threads);
    }

    /**
     * 合成イベントを作る（{@code new Event(type, {bubbles, cancelable})} に当たる）。{@link com.nishiyu.enderframelib.api.dom.EventTarget#dispatchEvent}
     * へ渡すイベントはこれで作る。{@code stopPropagation} / {@code stopImmediatePropagation} / {@code getEventPhase} /
     * {@code getCurrentTarget} / {@code composedPath} が効くのはエンジンが作ったイベントだけで、
     * {@code Event} を自分で実装して渡すと配送はされるが、これらは効かない。
     * なお、リスナーの種類の照合は大文字小文字を区別しない（WHATWG DOM は区別する。この版の仕様）。
     */
    public static com.nishiyu.enderframelib.api.event.Event createEvent(String type, boolean bubbles, boolean cancelable) {
        return platform().createEvent(Objects.requireNonNull(type, "type"), bubbles, cancelable);
    }

    /**
     * 画素の資源の予算を作る（計画書 M9-2J）: CPU のヒープの画素と GPU の論理容量のバイトの上限（{@link ResourceBudget#UNLIMITED} は上限なし）。
     * {@link Builder#resourceBudget} で複数の面に渡すと、それらの面の合計を抑え、使用量を {@link ResourceBudget#usage} で見られる。
     * 低メモリの知らせは {@link ResourceBudget#trim}、上限の縮小・復旧は {@link ResourceBudget#limits}。
     */
    public static ResourceBudget resourceBudget(long cpuBytes, long gpuBytes) {
        return platform().createResourceBudget(cpuBytes, gpuBytes);
    }

    /** {@code new AbortController()} に当たるものを作る（{@link com.nishiyu.enderframelib.api.event.AddEventListenerOptions} の {@code signal} などへ渡す）。 */
    public static com.nishiyu.enderframelib.api.event.AbortSignal.Controller createAbortController() {
        return platform().createAbortController();
    }

    private static EnginePlatform platform() {
        for (EnginePlatform p : ServiceLoader.load(EnginePlatform.class, EnginePlatform.class.getClassLoader())) {
            return p;
        }
        throw new IllegalStateException("エンジン本体（EnginePlatform の実装）がクラスパスにありません");
    }

    private static com.nishiyu.enderframelib.api.spi.VideoDecoder installedVideoDecoder() {
        var loader = ServiceLoader.load(com.nishiyu.enderframelib.api.spi.VideoDecoder.class,
                com.nishiyu.enderframelib.api.spi.VideoDecoder.class.getClassLoader());
        for (com.nishiyu.enderframelib.api.spi.VideoDecoder d : loader) return d;
        return com.nishiyu.enderframelib.api.spi.VideoDecoder.UNSUPPORTED;
    }

    public static final class Builder {
        private final String html;
        private int width = 800;
        private int height = 600;
        private float dpr = 1f;
        private int clearColor = 0x00000000;
        private Target target = Target.SOFTWARE;
        private PixelSink sink;
        private final java.util.List<SurfaceFont> fonts = new java.util.ArrayList<>();
        private boolean systemFonts = true;
        private ImageSource images;
        private boolean webImages;
        private java.nio.file.Path localImages;
        private com.nishiyu.enderframelib.api.spi.VideoDecoder videoDecoder; // null は「クラスパスにある口か、無ければ再生できない」
        private GpuApi gpuApi = GpuApi.AUTO;
        private HostGpu hostGpu;
        private java.util.function.Function<String, String> i18n;
        private java.util.function.Function<String, String> resources;
        private boolean manualTime;
        private ResourceBudget resourceBudget;

        private Builder(String html) {
            this.html = html;
        }

        /** 面の大きさ（CSS px）。既定 800×600。 */
        public Builder size(int widthCss, int heightCss) {
            if (widthCss <= 0 || heightCss <= 0) throw new IllegalArgumentException("size must be positive");
            this.width = widthCss;
            this.height = heightCss;
            return this;
        }

        /** 1 CSS px あたりの画素数。既定 1。 */
        public Builder devicePixelRatio(float ratio) {
            if (!(ratio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
            this.dpr = ratio;
            return this;
        }

        /** 背景を塗る色（ARGB）。既定は透明。 */
        public Builder clearColor(int argb) {
            this.clearColor = argb;
            return this;
        }

        /** 描画先を選ぶ。 */
        public Builder target(Target target) {
            this.target = Objects.requireNonNull(target, "target");
            return this;
        }

        /** {@link Target#GPU} で使うグラフィックス API。既定 {@link GpuApi#AUTO}。 */
        public Builder gpu(GpuApi api) {
            this.gpuApi = Objects.requireNonNull(api, "api");
            return this;
        }

        /**
         * ホストが持つ OpenGL ウィンドウ（GLFW の {@code long}）のコンテキストと共有して描く。{@code hostDevice(HostGpu.openGl(window))} と同じ。
         *
         * @deprecated API 中立の {@link #hostDevice(HostGpu)} を使う
         */
        @Deprecated
        public Builder hostDevice(long glfwWindow) {
            if (glfwWindow == 0) throw new IllegalArgumentException("window handle must be non-zero");
            return hostDevice(HostGpu.openGl(glfwWindow));
        }

        /**
         * ホストが持つ GPU デバイス（GL のウィンドウ／Vulkan のデバイスとキュー）の上に描く。結果は {@link WebViewSurface#texture()}
         * でコピーなしに受け取れる。{@link Target#GPU} で使い、{@link #gpu} が {@link GpuApi#AUTO} なら {@code host.api()} の実装が選ばれる。
         * {@link #gpu} がホストの API と食い違えば {@link #build} が {@link IllegalStateException} にする。
         */
        public Builder hostDevice(HostGpu host) {
            this.hostGpu = Objects.requireNonNull(host, "host");
            return this;
        }

        /** 描くたびに画素を受け取るカスタムホストの窓口を付ける（{@link PixelSink}）。 */
        public Builder sink(PixelSink sink) {
            this.sink = Objects.requireNonNull(sink, "sink");
            return this;
        }

        /** 書体（TTF / OTF）を持ち込む。同じ名前の OS の書体より先に使われる。読めない書体は {@link #build} が例外にする。 */
        public Builder font(SurfaceFont font) {
            fonts.add(Objects.requireNonNull(font, "font"));
            return this;
        }

        /** {@code font(SurfaceFont.of(family, data))} の近道。 */
        public Builder font(String family, byte[] data) {
            return font(SurfaceFont.of(family, data));
        }

        /** {@code font(SurfaceFont.of(family, file))} の近道。 */
        public Builder font(String family, java.nio.file.Path file) {
            return font(SurfaceFont.of(family, file));
        }

        /**
         * OS の書体を使うか。既定 true。false なら文字の配置（送り幅）は持ち込んだ書体と内蔵の標準フォント（幅の表だけ）で決まるが、
         * 描画は、持ち込んだ書体に輪郭のある書体が無いと OS の書体で字を描く。OS をまたいで同じ画素にするには {@link #font} で書体を渡す
         * （同じ書体ファイルなら Windows と Linux で画素が一致する。計画書 P8f-8b）。
         */
        public Builder systemFonts(boolean use) {
            this.systemFonts = use;
            return this;
        }

        /** 画像の出所を差し込む。{@code null} を返した {@code src} は既定の解決へ回る。 */
        public Builder images(ImageSource source) {
            this.images = Objects.requireNonNull(source, "source");
            return this;
        }

        /** {@code http(s)://} の画像も取得するか（背景スレッドで取得し、取れたら自動で描き直す。ローカル／LAN は断る）。既定 false。 */
        public Builder webImages(boolean allow) {
            this.webImages = allow;
            return this;
        }

        /**
         * ローカルのファイルの画像（{@code file:}・絶対パス・相対パス）を、{@code directory} の下に限って読む。相対パスは
         * {@code directory} からの相対。{@code ..} やシンボリックリンクで外へ出るものは読まない。既定ではローカルのファイルを読まない
         * （{@code data:}・クラスパス・{@link #images} で差し込んだ出所は常に引く）。
         *
         * @throws IllegalArgumentException {@code directory} が無い・ディレクトリでない
         */
        public Builder localImages(java.nio.file.Path directory) {
            Objects.requireNonNull(directory, "directory");
            if (!java.nio.file.Files.isDirectory(directory)) throw new IllegalArgumentException("not a directory: " + directory);
            this.localImages = directory;
            return this;
        }

        /**
         * {@code <video>} の復号の口を渡す（{@link #webImages} のときに {@code http(s)://} の動画と、{@link #localImages} の下の
         * ローカルの動画を開く）。既定はクラスパスにある口（{@link java.util.ServiceLoader}。デスクトップのモジュールが Java の分離器と
         * OS のデコーダの口を出す）で、無ければ {@link com.nishiyu.enderframelib.api.spi.VideoDecoder#UNSUPPORTED}（要素に
         * 「この環境では再生できない」と描く）。GIF はこの口を通らず、エンジンが全ての環境で動かす。
         */
        public Builder videoDecoder(com.nishiyu.enderframelib.api.spi.VideoDecoder decoder) {
            this.videoDecoder = Objects.requireNonNull(decoder, "decoder");
            return this;
        }

        /**
         * 翻訳（{@code {{i18n:key}}} など）の解決を差し込む。既定はキーをそのまま返す。
         * 現状は同じ JVM の全ての面に効く（面ごとの文脈は A13 で分ける）。
         */
        public Builder i18n(java.util.function.Function<String, String> resolver) {
            this.i18n = Objects.requireNonNull(resolver, "resolver");
            return this;
        }

        /**
         * リソース（{@code <link href>} / {@code @import} / テンプレート）の本文の解決を差し込む。
         * 名前を受けて本文を返し、{@code null} を返した名前は既定の解決（組み込みテーマ・クラスパスなど）へ回る。
         * 現状は同じ JVM の全ての面に効く（面ごとの文脈は A13 で分ける）。
         */
        public Builder resources(java.util.function.Function<String, String> resolver) {
            this.resources = Objects.requireNonNull(resolver, "resolver");
            return this;
        }

        /**
         * 面の時刻を {@link WebViewSurface#frame} に渡した {@code nowMs} だけで進める（実時計を読まない）。タイマー・
         * {@code requestAnimationFrame}・CSS の遷移とアニメーション・ホイールのスクロールの減速・入力の間引き・ダブルクリックの判定・
         * イベントの {@code timeStamp} が、すべてこの時刻で決まる。時刻は 0 から始まり、フレームの間の入力は直前のフレームの時刻に起きたことになる。
         * 同じ文書・同じ入力の列・同じ {@code nowMs} の列なら、何度・どのスレッドで動かしても同じ画素になる（見た目のテストと前後の比較向け）。
         * 既定は実時計（{@code nowMs} はアニメーションの時刻にだけ使う）。
         */
        public Builder manualTime() {
            this.manualTime = true;
            return this;
        }

        /**
         * 画素の資源の予算（{@link EnderEngine#resourceBudget} で作ったもの）。同じ予算を渡した面の合計を抑える。渡さなければ上限の無い
         * この面だけの予算（使用量は {@link WebViewSurface#resourceUsage}）。大きさを変えて描画器を作り直しても同じ予算で数える。
         */
        public Builder resourceBudget(ResourceBudget budget) {
            this.resourceBudget = Objects.requireNonNull(budget, "budget");
            return this;
        }

        /** 面を作ってマウントする。 */
        public WebViewSurface build() {
            return platform().create(new EnginePlatform.Spec(html, width, height, dpr, clearColor, target, sink,
                    java.util.List.copyOf(fonts), systemFonts, images, webImages, localImages,
                    videoDecoder != null ? videoDecoder : installedVideoDecoder(), gpuApi, hostGpu, i18n, resources, manualTime, resourceBudget));
        }

        /**
         * 窓に表示する。窓を閉じるまで戻らない（入力・描画ループは内蔵）。窓はクラスパスにある窓の実装で開く（Windows は
         * {@code core-desktop} の Win32 の窓、他の OS は {@code core-lwjgl} の GLFW の窓）。
         */
        public void openWindow() {
            platform().openWindow(html, width, height);
        }
    }
}
