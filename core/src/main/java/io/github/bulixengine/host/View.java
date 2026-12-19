package io.github.bulixengine.host;


import io.github.bulixengine.api.GpuApi;
import io.github.bulixengine.api.HostGpu;
import io.github.bulixengine.api.ImageSource;
import io.github.bulixengine.api.MouseButton;
import io.github.bulixengine.api.PixelSink;
import io.github.bulixengine.api.SurfaceClipboard;
import io.github.bulixengine.api.TextureHandle;
import io.github.bulixengine.api.WebDocument;
import io.github.bulixengine.web.Window;
import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * HTML/CSS を「生きた画面」として動かすビュー 1 つ（ウィンドウ・オフスクリーン・ヘッドレス・カスタムホストのどこにマウントされていても同じ API）。
 * {@link BulixEngine#createView} か {@link BulixEngine#html} で作る。寸法・DPR・入力・描画先・時計・資源の解決・翻訳・書体はビューごとに持ち、
 * 作業スレッドと画素の資源の予算はエンジンのものを分け合う。座標はすべて CSS px（文書の左上が原点）、キーは GLFW のキーコード。内部の DOM・
 * レイアウト型はこの API に現れない。
 *
 * <p><b>実行順（計画書 PUBLIC_API_DESIGN の M6f-2）</b>: ビューは論理の実行列を 1 本持ち、DOM・タイマー・イベントのハンドラはその上で 1 つずつ
 * 順に動く。既定（{@link Builder#workerThread} を呼ばない）は呼び手が直列に駆動し、呼んだスレッドがそのまま論理の側になる。ワーカー方式では
 * 論理の側はビューが持つスレッドで動き、DOM は {@link #post} の中から触る。</p>
 * <ul>
 *   <li><b>どのスレッドからでもよい</b>: {@link #post}・入力（{@link #mouseMove} ほか）・{@link #resize}・{@link #invalidate}・{@link #load}・
 *       {@link #needsFrame}・{@link #state}・寿命の購読・{@link #close}。入れた順に論理の側で動く。</li>
 *   <li><b>論理の側だけ</b>: {@link #window}・{@link #document}・{@link #dom}・タイマー（{@link #setTimeout} ほか）・{@link #scene3d}。
 *       呼び手方式では、ほかのスレッドが論理の側を動かしていない間の呼び手も論理の側。違反は {@link IllegalStateException}。</li>
 *   <li><b>描画の側だけ</b>（論理の側から呼ぶと {@link IllegalStateException}）: {@link #frame}・{@link #pixels}・{@link #writePng}・
 *       {@link #texture}・{@link #resize}。</li>
 * </ul>
 *
 * <p><b>寿命</b>: {@link #load} は前の文書のタイマー・{@code requestAnimationFrame}・購読・要素の状態・文書の書体（{@code @font-face}）を
 * 終え、新しい {@link Window} と文書に替える。前の文書へ向けた遅れた知らせは届かない。ビューの設定と {@link #state} は残す。{@link #close} は
 * 何度呼んでもよく、閉じた後は寿命の通知・タイマー・{@link #post} の仕事が動かない。</p>
 */
@ApiStatus.AvailableSince("1.0")
public interface View extends AutoCloseable {

    /** このビューを作ったエンジン（{@link BulixEngine#html} で作ったビューなら、閉じると一緒に閉じる専用のエンジン）。 */
    BulixEngine engine();

    /**
     * 今の文書の {@link Window}（論理の側だけ）。{@link #load} のたびに新しい Window に替わる。
     *
     * @throws IllegalStateException 論理の側でないスレッドから呼んだ・閉じた
     */
    Window window();

    /**
     * 論理の側で {@code task} を動かす（どのスレッドからでもよい。入れた順に、その時の {@link #window} を渡して動く）。戻り値は仕事が
     * 終わると完了し、仕事の例外で失敗する。閉じたビューへ入れた仕事は動かさず、取り消して返す。呼び手方式では呼び手がそのまま動かして
     * から戻る。
     */
    CompletableFuture<Void> post(Consumer<? super Window> task);

    /**
     * 文書の {@code <scene-3d id="…">} を Java から操作する取っ手。その id の 3D ビューポートが無ければ空。
     * 文書に書いた子要素と、ここから足したノードは同じ世界に同居する。
     */
    default java.util.Optional<io.github.bulixengine.api.scene3d.Scene3DController> scene3d(String elementId) {
        return java.util.Optional.empty();
    }

    /**
     * 直近のフレームの結果を GPU のテクスチャのまま返す（コピーなし）。GPU 描画（{@link BulixEngine.Target#GPU}）の面だけ。
     * ソフトウェア描画の面は空。
     */
    default java.util.Optional<TextureHandle> texture() {
        return java.util.Optional.empty();
    }

    /** 面の幅（CSS px）。 */
    int width();

    /** 面の高さ（CSS px）。 */
    int height();

    /** 大きさを変える（次の {@link #frame} で再レイアウトされる）。 */
    void resize(int width, int height);

    /**
     * 時刻 {@code nowMs}（ミリ秒、単調増加）まで進めて、必要なら面へ描く。タイマー・アニメーション・再レイアウトもここで進む。
     * {@link Builder#manualTime} のビューでは、この {@code nowMs} が面の時計そのものになる。
     *
     * @param force 変化が無くても描き直す
     * @return 描いたか
     */
    boolean frame(long nowMs, boolean force);

    // ---- 入力 ----

    void mouseMove(double x, double y);

    void mouseLeave();

    /** 主ボタン（左）の押下／解放。{@code mouseButton(MouseButton.LEFT, down)} と同じ。 */
    default void mouseButton(boolean down) {
        mouseButton(MouseButton.LEFT, down);
    }

    /**
     * ボタンの押下／解放。左は {@code click}（と {@code dblclick}・フォーカス・テキスト選択）、右は {@code contextmenu}、
     * 右と中は {@code auxclick} を押した要素の上で離したときに DOM へ届く（{@code dom().getElementById(..).addEventListener}）。
     */
    void mouseButton(MouseButton button, boolean down);

    /** テキスト欄が使うクリップボードを差し替える（{@code null} で面ごとのメモリ内へ戻す）。 */
    void setClipboard(@Nullable SurfaceClipboard clipboard);

    /** ホイール。文書が受け取ったら true。 */
    boolean scroll(double notchesX, double notchesY);

    void keyDown(int glfwKey, int mods);

    void keyUp(int glfwKey, int mods);

    /** 文字入力。受け取ったら true。 */
    boolean charTyped(int codePoint);

    // ---- IME (Input Method Editor) ----

    /**
     * IME の入力開始（{@code compositionstart}）。
     */
    default void compositionStart() {}

    /**
     * IME の未確定文字列の更新（{@code compositionupdate}）。
     *
     * @param data 未確定文字列
     * @param cursor 未確定文字列内のカーソル位置（0〜data.length()）
     */
    default void compositionUpdate(String data, int cursor) {}

    /**
     * IME の確定（{@code compositionend}）。
     *
     * @param data 確定された文字列（null または空なら変換取り消し）
     */
    default void compositionEnd(String data) {}

    /**
     * フォーカス中のテキスト欄のキャレット（または IME 未確定開始位置）の表示矩形 {x, y, w, h}（CSS px）。
     * ホスト（GLFW や OS の IME 候補窓）が候補リストの位置を合わせるのに使う。フォーカスがなければ null。
     */
    @Nullable
    default float[] imeCursorRect() { return null; }

    /** 点が対話要素の上にあるか。ホストが、クリックを UI に渡すか自分で処理するかを決めるのに使う。 */
    boolean isPointerOverUi(double x, double y);

    /** フォーカス中の要素の id。無ければ null。 */
    @Nullable
    String focusedId();

    /** リンクの遷移要求（{@code href}）を受け取る。 */
    void onNavigate(Consumer<String> handler);

    // ---- ライフサイクル ----

    /**
     * 文書を別の HTML に差し替える。前の文書のタイマー・{@code requestAnimationFrame}・購読・要素の状態・文書の書体を終え、新しい
     * {@link Window} と文書に替える。ビューの設定（大きさ・翻訳・資源・持ち込んだ書体・遷移の受け手）と {@link #state()} は保たれ、新しい
     * 文書へ当て直される。
     */
    void load(String html);

    /** 変化が無くても次の {@link #frame} で描き直す（外の事情、画像の取得完了など）。 */
    void invalidate();

    /** 次のフレームで進めるべきこと（入力の反映待ち・アニメーション・タイマー）があるか。false なら描き直さなくてよい。 */
    boolean needsFrame();

    /**
     * この面の画素の資源の使用量（計画書 M9-2J。描画先・保つ層・作業用の層・アトラスなど。予算を共有していてもこの面の分だけ）。
     * 予算はエンジンの {@link BulixEngine#budget}。
     */
    ResourceUsage resourceUsage();

    /** {@code #id} の要素が見えるよう、囲むスクロール箱を動かす。要素が無ければ false。 */
    boolean scrollToAnchor(String id);

    /** リアクティブな状態。 */
    ViewState state();

    /** 生存期間の通知を購読する。 */
    void addLifecycleListener(ViewLifecycleListener listener);

    void removeLifecycleListener(ViewLifecycleListener listener);

    /** {@link #close} 済みか。 */
    boolean isClosed();

    // ---- タイマー（面の時計。既定は実時計、{@link Builder#manualTime} なら {@link #frame} の時刻。{@link #frame} のたびに期限が来たものが実行される） ----

    /** {@code delayMs} ミリ秒後に 1 回実行する。戻り値は取り消し用の id。 */
    int setTimeout(Runnable task, long delayMs);

    boolean clearTimeout(int id);

    /** {@code intervalMs} ミリ秒ごとに実行する。 */
    int setInterval(Runnable task, long intervalMs);

    boolean clearInterval(int id);

    /** 次のフレームの直前に 1 回だけ、フレームの時刻（ミリ秒）つきで呼ぶ。 */
    int requestAnimationFrame(java.util.function.DoubleConsumer callback);

    boolean cancelAnimationFrame(int id);

    // ---- 文書・出力 ----

    /** 読み込まれている文書（簡易な読み取りと、標準 DOM への入口 {@link WebDocument#dom()}。論理の側だけ）。 */
    WebDocument document();

    /** 標準 DOM の {@code Document}（{@code document().dom()} の近道。論理の側だけ）。無ければ null。 */
    @Nullable
    default io.github.bulixengine.api.dom.Document dom() {
        return document().dom();
    }

    /** 直近のフレームの画素（事前乗算の ARGB、左上原点、{@link #pixelWidth()} × {@link #pixelHeight()}）。次の {@link #frame} まで有効。 */
    int[] pixels();

    int pixelWidth();

    int pixelHeight();

    /** 直近のフレームを PNG として書き出す（親のフォルダは作る）。 */
    void writePng(Path file) throws IOException;

    /** 保持している資源を解放する（何度呼んでもよい。{@link BulixEngine#html} で作ったビューなら専用のエンジンも閉じる）。 */
    @Override
    void close();

    /** ビューの組み立て（{@link BulixEngine#createView}・{@link BulixEngine#html}）。 */
    final class Builder {
        /** null なら {@link #build} で専用のエンジンを作り、ビューを閉じると一緒に閉じる。 */
        private final @Nullable BulixEngine engine;
        private String html;
        private int width = 800;
        private int height = 600;
        private float dpr = 1f;
        private int clearColor = 0x00000000;
        private BulixEngine.Target target = BulixEngine.Target.SOFTWARE;
        private PixelSink sink;
        private final java.util.List<ViewFont> fonts = new java.util.ArrayList<>();
        private boolean systemFonts = true;
        private ImageSource images;
        private boolean webImages;
        private Path localImages;
        private GpuApi gpuApi = GpuApi.AUTO;
        private HostGpu hostGpu;
        private java.util.function.Function<String, String> i18n;
        private java.util.function.Function<String, String> resources;
        private boolean manualTime;
        private boolean workerThread;

        Builder(@Nullable BulixEngine engine, String html) {
            this.engine = engine;
            this.html = html;
        }

        /** 最初の文書（HTML 文字列）。 */
        public Builder html(String html) {
            this.html = java.util.Objects.requireNonNull(html, "html");
            return this;
        }

        /** ビューの大きさ（CSS px）。既定 800×600。 */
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
        public Builder target(BulixEngine.Target target) {
            this.target = java.util.Objects.requireNonNull(target, "target");
            return this;
        }

        /** {@link BulixEngine.Target#GPU} で使うグラフィックス API。既定 {@link GpuApi#AUTO}。 */
        public Builder gpu(GpuApi api) {
            this.gpuApi = java.util.Objects.requireNonNull(api, "api");
            return this;
        }

        /**
         * ホストが持つ GPU デバイス（GL のウィンドウ／Vulkan のデバイスとキュー）の上に描く。結果は {@link View#texture()}
         * でコピーなしに受け取れる。{@link BulixEngine.Target#GPU} で使い、{@link #gpu} が {@link GpuApi#AUTO} なら {@code host.api()} の実装が
         * 選ばれる。{@link #gpu} がホストの API と食い違えば {@link #build} が {@link IllegalStateException} にする。ホストの装置はエンジンが閉じない。
         */
        public Builder hostDevice(HostGpu host) {
            this.hostGpu = java.util.Objects.requireNonNull(host, "host");
            return this;
        }

        /** 描くたびに画素を受け取るカスタムホストの窓口を付ける（{@link PixelSink}）。 */
        public Builder sink(PixelSink sink) {
            this.sink = java.util.Objects.requireNonNull(sink, "sink");
            return this;
        }

        /** 書体（TTF / OTF）を持ち込む。同じ名前の OS の書体より先に使われる。読めない書体は {@link #build} が例外にする。 */
        public Builder font(ViewFont font) {
            fonts.add(java.util.Objects.requireNonNull(font, "font"));
            return this;
        }

        /** {@code font(ViewFont.of(family, data))} の近道。 */
        public Builder font(String family, byte[] data) {
            return font(ViewFont.of(family, data));
        }

        /** {@code font(ViewFont.of(family, file))} の近道。 */
        public Builder font(String family, Path file) {
            return font(ViewFont.of(family, file));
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

        /** 画像の出所を差し込む（このビューだけ）。{@code null} を返した {@code src} は既定の解決へ回る。 */
        public Builder images(ImageSource source) {
            this.images = java.util.Objects.requireNonNull(source, "source");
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
        public Builder localImages(Path directory) {
            java.util.Objects.requireNonNull(directory, "directory");
            if (!java.nio.file.Files.isDirectory(directory)) throw new IllegalArgumentException("not a directory: " + directory);
            this.localImages = directory;
            return this;
        }

        /** 翻訳（{@code {{i18n:key}}}・{@code data-i18n} など）の解決を差し込む（このビューだけ）。既定はキーをそのまま返す。 */
        public Builder i18n(java.util.function.Function<String, String> resolver) {
            this.i18n = java.util.Objects.requireNonNull(resolver, "resolver");
            return this;
        }

        /**
         * リソース（{@code <link href>} / {@code @import} / テンプレート）の本文の解決を差し込む（このビューだけ）。名前を受けて本文を返し、
         * {@code null} を返した名前は既定の解決（組み込みテーマ・クラスパスなど）へ回る。
         */
        public Builder resources(java.util.function.Function<String, String> resolver) {
            this.resources = java.util.Objects.requireNonNull(resolver, "resolver");
            return this;
        }

        /**
         * ビューの時刻を {@link View#frame} に渡した {@code nowMs} だけで進める（実時計を読まない）。タイマー・
         * {@code requestAnimationFrame}・CSS の遷移とアニメーション・ホイールのスクロールの減速・入力の間引き・ダブルクリックの判定・
         * イベントの {@code timeStamp} が、すべてこの時刻で決まる。時刻は 0 から始まり、フレームの間の入力は直前のフレームの時刻に起きたことになる。
         * 同じ文書・同じ入力の列・同じ {@code nowMs} の列なら、何度・どのスレッドで・どちらの実行方式で動かしても同じ画素と同じイベントの順になる。
         * 既定は実時計（{@code nowMs} はアニメーションの時刻にだけ使う）。
         */
        public Builder manualTime() {
            this.manualTime = true;
            return this;
        }

        /**
         * 論理の側（DOM・タイマー・イベントのハンドラ・スタイルとレイアウトの組み立て）を、ビューが持つスレッド 1 本で動かす（ワーカー方式）。
         * DOM は {@link View#post} の中から触り、{@link View#frame} は論理の側を待たずに確定したフレームを描く。既定は呼び手方式。
         */
        public Builder workerThread() {
            this.workerThread = true;
            return this;
        }

        /** ビューを作って最初の文書を読み込む。 */
        public View build() {
            BulixEngine owner = engine != null ? engine : BulixEngine.builder().build();
            try {
                return owner.impl().createView(new EnginePlatform.ViewSpec(html, width, height, dpr, clearColor, target, sink,
                        java.util.List.copyOf(fonts), systemFonts, images, webImages, localImages, gpuApi, hostGpu, i18n, resources,
                        manualTime, workerThread, engine == null));
            } catch (RuntimeException | Error e) {
                if (engine == null) owner.close();
                throw e;
            }
        }

        /**
         * 窓に表示する。窓を閉じるまで戻らない（入力・描画ループは内蔵）。窓はクラスパスにある窓の実装で開く（Windows は
         * {@code core-desktop} の Win32 の窓、他の OS は {@code core-lwjgl} の GLFW の窓）。
         */
        public void openWindow() {
            BulixEngine.platform().openWindow(html, width, height);
        }
    }
}
