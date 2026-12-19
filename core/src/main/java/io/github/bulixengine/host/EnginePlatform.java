package io.github.bulixengine.host;

import io.github.bulixengine.api.GpuApi;
import io.github.bulixengine.api.HostGpu;
import io.github.bulixengine.api.ImageSource;
import io.github.bulixengine.api.PixelSink;
import io.github.bulixengine.api.spi.VideoDecoder;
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
     * @param videoDecoder  全てのビューが共有する動画の復号の口
     */
    record EngineSpec(int workerThreads, long cpuBytes, long gpuBytes, VideoDecoder videoDecoder) {}

    /** ビューの作り方（{@link View.Builder} の値）。 */
    record ViewSpec(String html, int width, int height, float devicePixelRatio, int clearColor,
                    BulixEngine.Target target, @Nullable PixelSink sink,
                    List<ViewFont> fonts, boolean systemFonts,
                    @Nullable ImageSource images, boolean webImages, @Nullable Path localImages,
                    GpuApi gpuApi, @Nullable HostGpu hostGpu,
                    @Nullable Function<String, String> i18n,
                    @Nullable Function<String, String> resources,
                    boolean manualTime, boolean workerThread, boolean closesEngine) {}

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

    /** {@link BulixEngine#createEvent} の実体。 */
    io.github.bulixengine.api.event.Event createEvent(String type, boolean bubbles, boolean cancelable);

    /** {@link BulixEngine#createAbortController} の実体。 */
    io.github.bulixengine.api.event.AbortSignal.Controller createAbortController();

    /** {@link View.Builder#openWindow} の実体（窓を閉じるまで戻らない）。 */
    void openWindow(String html, int width, int height);
}
