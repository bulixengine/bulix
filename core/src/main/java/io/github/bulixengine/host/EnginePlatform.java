package io.github.bulixengine.host;

import io.github.bulixengine.platform.GpuApi;
import io.github.bulixengine.platform.HostGpu;
import io.github.bulixengine.extension.ImageSource;
import io.github.bulixengine.platform.media.VideoDecoder;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Function;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * {@link BulixEngine} の裏でエンジンとビューを作る実装の口（起動用の橋。{@link java.util.ServiceLoader} で実装へつなぐ）。公開の型は実装の
 * パッケージを参照しないので、実装（エンジン本体）がこれを提供する。利用者が直接触ることは無い。明示の JPMS（計画書 M6f-7）で出さない
 * パッケージへ移す。
 */
@ApiStatus.Internal
public interface EnginePlatform {

    /**
     * エンジンの作り方。
     *
     * @param workerThreads 作業スレッドの数（0 は既定 = 論理コア数 − 1。1 は呼んだスレッドだけ）
     * @param cpuBytes      全てのビューの CPU の画素の資源の上限
     * @param gpuBytes      全てのビューの GPU の論理容量の上限
     * @param videoDecoder  全てのビューが共有する動画の復号の口（{@code null} はクラスパスにある口か、OS の呼び出しの口から組む既定）
     */
    record EngineSpec(int workerThreads, long cpuBytes, long gpuBytes, VideoDecoder videoDecoder) {}

    /**
     * ビューの作り方（{@link View.Builder} の値。{@code extensions} は入れる順の拡張〈エンジンの既定 → ビューで足したもの〉、{@code lifecycle} は
     * 最初の文書より前に登録する寿命の知らせ）。
     */
    record ViewSpec(String html, int width, int height, float devicePixelRatio, int clearColor,
                    BulixEngine.Target target, @Nullable PixelSink sink,
                    List<ViewFont> fonts, boolean systemFonts,
                    @Nullable ImageSource images, boolean webImages, boolean videos,
                    java.util.function.@Nullable Supplier<? extends io.github.bulixengine.platform.media.AudioOutput> audio, @Nullable Path localImages,
                    GpuApi gpuApi, @Nullable HostGpu hostGpu,
                    @Nullable Function<String, String> i18n,
                    @Nullable Function<String, String> resources,
                    boolean manualTime, boolean workerThread, boolean closesEngine, @Nullable ScriptHost scripts,
                    List<io.github.bulixengine.extension.Extension> extensions, List<ViewLifecycleListener> lifecycle) {}

    /** 1 つのエンジンの実体（{@link BulixEngine} が持つ）。 */
    interface Engine {
        View createView(ViewSpec spec);

        ResourceBudget budget();

        int workerThreads();

        /** 開いているビュー（作った順）。 */
        List<View> views();

        boolean isClosed();

        /** 開いているビューを先に閉じてから、作業スレッドを止める。2 度目からは何もしない。 */
        void close();
    }

    /** エンジンを作る（{@code owner} は {@link View#engine} が返す公開の型）。 */
    Engine createEngine(EngineSpec spec, BulixEngine owner);

    /**
     * {@link View.Builder#openWindow(java.util.function.Consumer)} の実体: エンジン {@code engine} に {@code spec} のビューを作って窓に出し、
     * 最初の文書の後・初めて描く前・入力の前に論理の側で {@code setup} を 1 度呼び、窓を閉じるまで戻らない（M6f-7W）。
     */
    void openWindow(Engine engine, ViewSpec spec, java.util.function.Consumer<? super View> setup);

    /** 公式の Markdown の変換（{@link DocumentTransform#markdown()}）。 */
    String markdownToHtml(String markdown);

    /** 拡張 {@code extensions} の独自要素を展開する {@code DOMParser}（{@link BulixEngine#newDOMParser}）。 */
    io.github.bulixengine.web.DOMParser newDOMParser(List<io.github.bulixengine.extension.Extension> extensions);

    /** 公式の 3D 拡張（{@link OfficialExtensions#scene3d}。呼ぶたびに新しいもの）。 */
    io.github.bulixengine.extension.Extension scene3dExtension();

    /** {@link HttpFetcher#create} の実体（エンジンの取得と同じ実装）。 */
    HttpFetcher httpFetcher(NetworkPolicy policy);

    /** {@link OfficialDecoders#osVideo} の実体。 */
    VideoDecoder osVideoDecoder(io.github.bulixengine.platform.media.NativeCall nativeCall, HttpFetcher http,
                                java.util.function.LongSupplier maxBytes);

    /** {@link BulixEngine#preloadSystemFonts} の実体（プロセスに 1 つの書体の目録を裏で読み始める。2 度目からは何もしない）。 */
    void preloadSystemFonts();
}
