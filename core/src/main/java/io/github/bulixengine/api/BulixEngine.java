package io.github.bulixengine.api;

import io.github.bulixengine.api.frame.ResourceBudget;
import io.github.bulixengine.api_bridge.EngineInstance;
import io.github.bulixengine.api_bridge.EnginePlatform;
import io.github.bulixengine.api_bridge.EngineSpec;
import io.github.bulixengine.spi.media.VideoDecoder;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import org.jetbrains.annotations.ApiStatus;

/**
 * エンジン: 作業スレッド・画素の資源の総予算・動画の復号の口を持ち、その上にビュー（{@link View}）を作る（計画書 §2.5 の BX-360）。
 * 同じエンジンのビューは作業スレッドと予算を分け合い、寸法・DPR・入力・描画先・時計・資源の解決・翻訳・書体はビューごとに持つ。
 *
 * <pre>{@code
 * try (var engine = BulixEngine.builder().workerThreads(2).build();
 *      var app = engine.createView().size(800, 600).html("<button id='save'>保存</button>").build()) {
 *     app.post(window -> window.getDocument().getElementById("save").setTextContent("保存済み"));
 *     app.frame(nowMs, false);
 * }
 * // 1 枚だけなら専用のエンジンごと作る（ビューを閉じるとエンジンも閉じる）
 * try (View view = BulixEngine.html("<h1>Hello</h1>").size(640, 360).build()) {
 *     view.frame(0, true);
 *     view.writePng(Path.of("out.png"));
 * }
 * // 窓（閉じるまで戻らない。Windows は core-desktop、他の OS は core-lwjgl の窓）
 * BulixEngine.html(page).size(1024, 768).openWindow();
 * }</pre>
 *
 * <p>{@link #close} は開いているビューを先に閉じてから作業スレッドを止める。どのスレッドから呼んでもよく（ビューの論理の側の仕事の中を除く）、
 * 閉じ終えた後の 2 度目からは何もしない。
 * エンジンを閉じた後は {@link #createView} できない。ホストが渡した GPU の装置（{@link io.github.bulixengine.spi.gpu.HostGpu}）は閉じない。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class BulixEngine implements AutoCloseable {

    /** 組み込みの描画先。 */
    public enum Target {
        /** CPU のソフトウェア描画（ヘッドレス。GPU 不要。既定）。 */
        SOFTWARE,
        /**
         * GPU 描画。使う API は {@link View.Builder#gpu}（既定 {@link io.github.bulixengine.api.frame.GpuApi#AUTO}）。実装モジュール
         * （{@code core-gl} / {@code core-vulkan}）がクラスパスに無ければ {@link View.Builder#build} が例外にする。
         */
        GPU
    }

    private final EngineInstance impl;
    /** 既定の拡張のファクトリ（ビューごとに作る。BX-363）。 */
    private final List<java.util.function.Supplier<? extends io.github.bulixengine.spi.Extension>> defaultExtensions;

    private BulixEngine(EngineSpec spec,
                        List<java.util.function.Supplier<? extends io.github.bulixengine.spi.Extension>> defaultExtensions) {
        this.defaultExtensions = defaultExtensions;
        this.impl = platform().createEngine(spec, this);
    }

    /** エンジンの組み立てを始める。 */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * 専用のエンジンの上に HTML 文字列のビューを組み立てる（{@code BulixEngine.builder().build().createView().html(html)} と同じだが、
     * ビューを閉じると専用のエンジンも閉じる）。
     */
    public static View.Builder html(String html) {
        return new View.Builder(null, Objects.requireNonNull(html, "html"));
    }

    /** {@link #html} の空の文書（{@code <html><head/><body/>}）版。{@code io.github.bulixengine.api.ui.UI} 等で 1 から画面を組む用途向け。 */
    public static View.Builder empty() {
        return new View.Builder(null, "");
    }

    /** このエンジンの上に新しいビューの組み立てを始める（既定は空の文書。{@link View.Builder#html} で中身を渡す）。 */
    public View.Builder createView() {
        if (impl.isClosed()) throw new IllegalStateException("エンジンは閉じている");
        return new View.Builder(this, "");
    }

    /**
     * ビューに属さない文書を作る {@code DOMParser}（{@link io.github.bulixengine.api.dom.DOMParser}）。エンジンの既定の拡張
     * （{@link Builder#extension}）の独自要素を展開する。閉じたエンジンでも作れる（文書はエンジンの資源を使わない）。BX-365E
     */
    public io.github.bulixengine.api.dom.DOMParser newDOMParser() {
        List<io.github.bulixengine.spi.Extension> extensions = new java.util.ArrayList<>();
        for (var factory : defaultExtensions) extensions.add(java.util.Objects.requireNonNull(factory.get(), "既定の拡張のファクトリが null を返した"));
        return platform().newDOMParser(List.copyOf(extensions));
    }

    /**
     * OS の書体の一覧の走査（数十〜百数十ミリ秒）を裏のスレッドで始める（BX-366D）。最初の文書の文字を測るフレームが走査で止まらないよう、
     * ホストの起動の途中で呼ぶ。一覧はプロセスで 1 つで、何度呼んでも走査は 1 回だけ。呼ばなくても、初めて文字を測るときに同じ走査が走る。
     */
    public static void preloadSystemFonts() {
        platform().preloadSystemFonts();
    }

    /**
     * エンジンの一度きりの準備を、優先度の低い裏のスレッドで始める: 小さな見本の頁を画面の外で数フレーム描いて閉じ、クラスの読み込み・既定のスタイルの解析・
     * OS の書体の一覧の走査を済ませる。ホストの起動の途中で呼んでおくと、最初の画面が速く開く（新しい JVM の最初の画面の時間の大半は、この準備）。
     *
     * <p>何度呼んでも準備は 1 回だけ。呼ばなくても、終わる前に画面を開いても、結果は変わらない。GPU の装置は作らない。</p>
     *
     * @return 準備が終わると完了する（読み込み画面で待つホストのため。待たなくてよい）。準備に失敗しても、例外ではなく普通に完了する
     */
    @ApiStatus.AvailableSince("2.0")
    public static java.util.concurrent.CompletableFuture<Void> prewarm() {
        return platform().prewarm();
    }

    /** このエンジンの全てのビューが分け合う画素の資源の予算（{@link Builder#resourceBudget}。既定は上限なし）。 */
    public ResourceBudget budget() {
        return impl.budget();
    }

    /** 作業スレッドの数（1 なら呼んだスレッドだけで動く）。 */
    public int workerThreads() {
        return impl.workerThreads();
    }

    /** 開いているビュー（作った順の写し）。 */
    public List<View> views() {
        return impl.views();
    }

    /** {@link #close} を呼んだか（子のビューを閉じ終える前から true。以後 {@link #createView} できない）。 */
    public boolean isClosed() {
        return impl.isClosed();
    }

    /**
     * 開いているビューを閉じてから、作業スレッドを止める。閉じ終えた後の 2 度目からは何もしない。
     *
     * <p>どのビューの論理の側の仕事（{@link View#post} の中・寿命の通知）の中から呼んでも {@link IllegalStateException} で断り、エンジンと
     * ビューは開いたまま（論理の側の外から呼び直せば全てを閉じる）。ビューは作った順に {@link View#close} の規則で閉じ、1 つが投げても残りを
     * 閉じる。全てのビューが閉じ終えてから装置と作業スレッドを止める。ビューを閉じる待ちが割り込まれて閉じ終えていないビューが残れば、装置を
     * 止めずに {@link IllegalStateException} を投げ、呼び直すと続きを閉じる。失敗は全て試した後に、最初の例外へ後続を添えて投げる。</p>
     */
    @Override
    public void close() {
        impl.close();
    }

    static EnginePlatform platform() {
        for (EnginePlatform p : ServiceLoader.load(EnginePlatform.class, EnginePlatform.class.getClassLoader())) {
            return p;
        }
        throw new IllegalStateException("エンジン本体（EnginePlatform の実装）がクラスパスにありません");
    }

    /** 実体（{@link View.Builder#build} が使う）。 */
    EngineInstance impl() {
        return impl;
    }

    List<java.util.function.Supplier<? extends io.github.bulixengine.spi.Extension>> defaultExtensions() {
        return defaultExtensions;
    }

    /** エンジンの組み立て。 */
    public static final class Builder {
        private int workerThreads;
        private long cpuBytes = ResourceBudget.UNLIMITED;
        private long gpuBytes = ResourceBudget.UNLIMITED;
        private VideoDecoder videoDecoder; // null は「クラスパスにある口か、無ければ再生できない」
        private final java.util.List<java.util.function.Supplier<? extends io.github.bulixengine.spi.Extension>> extensions = new java.util.ArrayList<>();

        private Builder() {}

        /**
         * 作業スレッドの数（レイアウトの並列実行とソフトウェア描画のタイル実行に効く）。既定は論理コア数 − 1。ゲームなど、ほかの処理と
         * コアを分け合うホストは小さい値にする。1 なら呼んだスレッドだけで動く。描画結果はこの値に依らない。エンジンはシステムプロパティを
         * 読まない（起動引数で決めたいホストは自分で読んでここへ渡す）。
         */
        public Builder workerThreads(int threads) {
            if (threads < 1) throw new IllegalArgumentException("workerThreads must be >= 1");
            this.workerThreads = threads;
            return this;
        }

        /**
         * 全てのビューの画素の資源の上限（計画書 BX-313J。CPU のヒープの画素と GPU の論理容量のバイト。{@link ResourceBudget#UNLIMITED} は上限なし。
         * 既定は上限なし）。使用量は {@link BulixEngine#budget}、低メモリの知らせは {@link ResourceBudget#trim}、上限の縮小・復旧は
         * {@link ResourceBudget#limits}。
         *
         * @throws IllegalArgumentException 負の値
         */
        public Builder resourceBudget(long cpuBytes, long gpuBytes) {
            if (cpuBytes < 0 || gpuBytes < 0) throw new IllegalArgumentException("budget must be >= 0: " + cpuBytes + ", " + gpuBytes);
            this.cpuBytes = cpuBytes;
            this.gpuBytes = gpuBytes;
            return this;
        }

        /**
         * {@code <video>} の復号の口（全てのビューで共有する。{@link View.Builder#webImages} のときに {@code http(s)://} の動画と、
         * {@link View.Builder#localImages} の下のローカルの動画を開く）。既定はクラスパスにある口（{@link ServiceLoader}）、それも無ければ
         * OS の関数を呼ぶ口 {@link io.github.bulixengine.spi.media.NativeCall}（デスクトップのモジュールが FFM で出す）の上にエンジンが組む
         * Java の分離器と OS のデコーダで、どちらも無ければ {@link VideoDecoder#UNSUPPORTED}（要素に「この環境では再生
         * できない」と描く）。GIF はこの口を通らず、エンジンが全ての環境で動かす。
         */
        public Builder videoDecoder(VideoDecoder decoder) {
            this.videoDecoder = Objects.requireNonNull(decoder, "decoder");
            return this;
        }

        /**
         * 全てのビューに入れる既定の拡張（BX-363）。ビューを作るたびに {@code factory} で新しい拡張を作り、ビューで足した拡張より先に
         * {@code install} する。ビューは {@code View.Builder#withoutDefaultExtension}・{@code withoutDefaultExtensions} で外せる。既定は無し。
         */
        public Builder extension(java.util.function.Supplier<? extends io.github.bulixengine.spi.Extension> factory) {
            extensions.add(Objects.requireNonNull(factory, "factory"));
            return this;
        }

        public BulixEngine build() {
            return new BulixEngine(new EngineSpec(workerThreads, cpuBytes, gpuBytes, videoDecoder), List.copyOf(extensions));
        }
    }
}
