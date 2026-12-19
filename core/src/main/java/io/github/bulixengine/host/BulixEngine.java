package io.github.bulixengine.host;

import io.github.bulixengine.api.spi.VideoDecoder;
import java.util.List;
import java.util.Objects;
import java.util.ServiceLoader;
import org.jetbrains.annotations.ApiStatus;

/**
 * エンジン: 作業スレッド・画素の資源の総予算・動画の復号の口を持ち、その上にビュー（{@link View}）を作る（計画書 PUBLIC_API_DESIGN の M6f-2）。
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
 * <p>{@link #close} は開いているビューを先に閉じてから作業スレッドを止める。どのスレッドから呼んでもよく、2 度目からは何もしない。
 * エンジンを閉じた後は {@link #createView} できない。ホストが渡した GPU の装置（{@link io.github.bulixengine.api.HostGpu}）は閉じない。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class BulixEngine implements AutoCloseable {

    /** 組み込みの描画先。 */
    public enum Target {
        /** CPU のソフトウェア描画（ヘッドレス。GPU 不要。既定）。 */
        SOFTWARE,
        /**
         * GPU 描画。使う API は {@link View.Builder#gpu}（既定 {@link io.github.bulixengine.api.GpuApi#AUTO}）。実装モジュール
         * （{@code core-gl} / {@code core-vulkan}）がクラスパスに無ければ {@link View.Builder#build} が例外にする。
         */
        GPU
    }

    private final EnginePlatform.Engine impl;

    private BulixEngine(EnginePlatform.EngineSpec spec) {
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

    /** {@link #html} の空の文書（{@code <html><head/><body/>}）版。{@link io.github.bulixengine.api.ui.UI} 等で 1 から画面を組む用途向け。 */
    public static View.Builder empty() {
        return new View.Builder(null, "");
    }

    /** このエンジンの上に新しいビューの組み立てを始める（既定は空の文書。{@link View.Builder#html} で中身を渡す）。 */
    public View.Builder createView() {
        if (impl.isClosed()) throw new IllegalStateException("エンジンは閉じている");
        return new View.Builder(this, "");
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

    /** {@link #close} 済みか。 */
    public boolean isClosed() {
        return impl.isClosed();
    }

    /** 開いているビューを閉じてから、作業スレッドを止める。2 度目からは何もしない。 */
    @Override
    public void close() {
        impl.close();
    }

    /**
     * 合成イベントを作る（{@code new Event(type, {bubbles, cancelable})} に当たる）。{@link io.github.bulixengine.api.dom.EventTarget#dispatchEvent}
     * へ渡すイベントはこれで作る。{@code stopPropagation} / {@code stopImmediatePropagation} / {@code getEventPhase} /
     * {@code getCurrentTarget} / {@code composedPath} が効くのはエンジンが作ったイベントだけで、
     * {@code Event} を自分で実装して渡すと配送はされるが、これらは効かない。
     * なお、リスナーの種類の照合は大文字小文字を区別しない（WHATWG DOM は区別する。この版の仕様）。
     */
    public static io.github.bulixengine.api.event.Event createEvent(String type, boolean bubbles, boolean cancelable) {
        return platform().createEvent(Objects.requireNonNull(type, "type"), bubbles, cancelable);
    }

    /** {@code new AbortController()} に当たるものを作る（{@link io.github.bulixengine.api.event.AddEventListenerOptions} の {@code signal} などへ渡す）。 */
    public static io.github.bulixengine.api.event.AbortSignal.Controller createAbortController() {
        return platform().createAbortController();
    }

    static EnginePlatform platform() {
        for (EnginePlatform p : ServiceLoader.load(EnginePlatform.class, EnginePlatform.class.getClassLoader())) {
            return p;
        }
        throw new IllegalStateException("エンジン本体（EnginePlatform の実装）がクラスパスにありません");
    }

    /** 実体（{@link View.Builder#build} が使う）。 */
    EnginePlatform.Engine impl() {
        return impl;
    }

    /** エンジンの組み立て。 */
    public static final class Builder {
        private int workerThreads;
        private long cpuBytes = ResourceBudget.UNLIMITED;
        private long gpuBytes = ResourceBudget.UNLIMITED;
        private VideoDecoder videoDecoder; // null は「クラスパスにある口か、無ければ再生できない」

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
         * 全てのビューの画素の資源の上限（計画書 M9-2J。CPU のヒープの画素と GPU の論理容量のバイト。{@link ResourceBudget#UNLIMITED} は上限なし。
         * 既定は上限なし）。使用量は {@link BulixEngine#budget}、低メモリの知らせは {@link ResourceBudget#trim}、上限の縮小・復旧は
         * {@link ResourceBudget#limits}。
         */
        public Builder resourceBudget(long cpuBytes, long gpuBytes) {
            this.cpuBytes = Math.max(0, cpuBytes);
            this.gpuBytes = Math.max(0, gpuBytes);
            return this;
        }

        /**
         * {@code <video>} の復号の口（全てのビューで共有する。{@link View.Builder#webImages} のときに {@code http(s)://} の動画と、
         * {@link View.Builder#localImages} の下のローカルの動画を開く）。既定はクラスパスにある口（{@link ServiceLoader}。デスクトップの
         * モジュールが Java の分離器と OS のデコーダの口を出す）で、無ければ {@link VideoDecoder#UNSUPPORTED}（要素に「この環境では再生
         * できない」と描く）。GIF はこの口を通らず、エンジンが全ての環境で動かす。
         */
        public Builder videoDecoder(VideoDecoder decoder) {
            this.videoDecoder = Objects.requireNonNull(decoder, "decoder");
            return this;
        }

        public BulixEngine build() {
            return new BulixEngine(new EnginePlatform.EngineSpec(workerThreads, cpuBytes, gpuBytes,
                    videoDecoder != null ? videoDecoder : installedVideoDecoder()));
        }

        private static VideoDecoder installedVideoDecoder() {
            for (VideoDecoder d : ServiceLoader.load(VideoDecoder.class, VideoDecoder.class.getClassLoader())) return d;
            return VideoDecoder.UNSUPPORTED;
        }
    }
}
