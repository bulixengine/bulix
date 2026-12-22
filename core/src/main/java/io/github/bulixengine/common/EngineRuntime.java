package io.github.bulixengine.common;

import io.github.bulixengine.internal.EngineInstance;
import io.github.bulixengine.internal.EnginePlatform;
import io.github.bulixengine.internal.EngineSpec;
import io.github.bulixengine.internal.ViewSpec;
import io.github.bulixengine.platform.media.VideoDecoder;
import io.github.bulixengine.core.layout.LayoutTaskPool;
import io.github.bulixengine.core.layout.LayoutWorkers;
import io.github.bulixengine.core.paint.budget.ResourcePool;
import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ResourceBudget;
import io.github.bulixengine.host.View;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/**
 * {@link BulixEngine} の実体（計画書 PUBLIC_API_DESIGN の M6f-2）: 作業スレッドの池・画素の資源の総予算・動画の復号の口と、開いているビューを持つ。
 * ビューは自分の文脈（翻訳・資源・書体・{@code @font-face} の登録簿）にこのエンジンの池を差し込むので、並列の区間はエンジンの池で動き、
 * プロセスの既定の池（global の文脈。MOD と単体の試験）を変えない。
 *
 * <p>閉じる順: 開いているビューを作った順に閉じ（各ビューは自分の論理の実行列を止め、描画器と画像の取得と {@code @font-face} を捨てる）、
 * 全てが一覧から抜けた後に装置と作業スレッドを止める。子のビューの論理の側の仕事の中からは呼ばない（断って何も変えない）。閉じ終えた後の
 * 2 度目からは何もしない（{@link #close}）。ホストが渡した GPU の装置はビューの描画器が閉じない。</p>
 */
@ApiStatus.Internal
public final class EngineRuntime implements EngineInstance {

    /** {@link EnginePlatform} の実装（META-INF/services に登録）。 */
    @ApiStatus.Internal
    public static final class Platform implements EnginePlatform {
        @Override
        public EngineInstance createEngine(EngineSpec spec, BulixEngine owner) {
            return new EngineRuntime(spec, owner);
        }

        @Override
        public void openWindow(EngineInstance engine, ViewSpec spec, java.util.function.Consumer<? super View> setup) {
            ViewWindow.open(io.github.bulixengine.platform.window.WindowSystem.load(null), io.github.bulixengine.core.kernel.Clock.SYSTEM,
                    (EngineRuntime) engine, spec, setup);
        }

        @Override
        public String markdownToHtml(String markdown) {
            return io.github.bulixengine.core.dom.parser.MarkdownParser.toHtml(markdown);
        }

        @Override
        public io.github.bulixengine.web.DOMParser newDOMParser(List<io.github.bulixengine.extension.Extension> extensions) {
            var vocabulary = ExtensionInstaller.install(extensions, io.github.bulixengine.core.dom.node.HostVocabulary.EMPTY,
                    io.github.bulixengine.core.dom.node.UserErrors.LOG).vocabulary();
            return new io.github.bulixengine.core.dom.node.InertDocumentParser(vocabulary.tagMacros());
        }

        @Override
        public io.github.bulixengine.extension.Extension scene3dExtension() {
            return new Scene3DExtension();
        }

        @Override
        public io.github.bulixengine.host.HttpFetcher httpFetcher(io.github.bulixengine.host.NetworkPolicy policy) {
            return new io.github.bulixengine.core.net.SafeHttpClient(policy);
        }

        @Override
        public VideoDecoder osVideoDecoder(io.github.bulixengine.platform.media.NativeCall nativeCall, io.github.bulixengine.host.HttpFetcher http,
                                           java.util.function.LongSupplier maxBytes) {
            return VideoDecoderBridge.os(nativeCall, http, io.github.bulixengine.core.kernel.Clock.SYSTEM, maxBytes);
        }

        @Override
        public void preloadSystemFonts() {
            io.github.bulixengine.core.text.font.SystemFonts.warmUpAsync();
        }
    }

    private final BulixEngine owner;
    private final LayoutWorkers workers;
    private final EngineBudget budget;
    private final VideoDecoder videoDecoder;
    /** GPU の装置（ビューの間で分け合う。M6f-4C）。 */
    private final EngineDevices devices = new EngineDevices();
    /** 開いているビュー（作った順。閉じたビューは自分で抜ける）。 */
    private final List<EngineSurface> views = new ArrayList<>();
    /** 閉じ始めた（{@link #createView} を断る）。 */
    private boolean closed;
    /** 子のビューを全て閉じ、装置と作業スレッドを止めた（2 度目からの {@link #close} は何もしない）。 */
    private boolean finished;

    private EngineRuntime(EngineSpec spec, BulixEngine owner) {
        this.owner = owner;
        this.workers = new LayoutWorkers(spec.workerThreads() > 0 ? spec.workerThreads() : LayoutTaskPool.defaultThreads());
        this.budget = new EngineBudget(new ResourcePool(spec.cpuBytes(), spec.gpuBytes()));
        this.videoDecoder = spec.videoDecoder() != null ? spec.videoDecoder() : VideoDecoderBridge.installed();
    }

    BulixEngine owner() { return owner; }

    LayoutWorkers workers() { return workers; }

    ResourcePool pool() { return budget.pool(); }

    VideoDecoder videoDecoder() { return videoDecoder; }

    EngineDevices devices() { return devices; }

    @Override
    public View createView(ViewSpec spec) {
        return createView(spec, false);
    }

    /** 窓に出すビュー（{@code View.Builder#openWindow}。M6f-7W）か、自分の描画器へ描くビューを作って一覧に入れる。 */
    EngineSurface createView(ViewSpec spec, boolean windowed) {
        synchronized (this) {
            if (closed) throw new IllegalStateException("エンジンは閉じている");
        }
        EngineSurface view = EngineSurface.create(spec, this, windowed);
        boolean late;
        synchronized (this) {
            late = closed;
            if (!late) views.add(view);
        }
        if (late) { // 作っている間に別のスレッドがエンジンを閉じた
            view.close();
            throw new IllegalStateException("エンジンは閉じている");
        }
        return view;
    }

    /** ビューが閉じた（{@link EngineSurface#close} が 1 度だけ呼ぶ）。専用のエンジンなら一緒に閉じる。 */
    void viewClosed(EngineSurface view, boolean closesEngine) {
        synchronized (this) {
            views.remove(view);
        }
        if (closesEngine) close();
    }

    @Override
    public ResourceBudget budget() {
        return budget;
    }

    @Override
    public int workerThreads() {
        return workers.count();
    }

    @Override
    public synchronized List<View> views() {
        return List.copyOf(views);
    }

    @Override
    public synchronized boolean isClosed() {
        return closed;
    }

    /**
     * 閉じる（M6f-7H-1）: 子のビューの論理の側の仕事の中から呼んだら、親と子の状態を何も変えずに {@link IllegalStateException} で断る。
     * それ以外は閉じた印を立て（以後 {@link #createView} を断る）、開いているビューを作った順に閉じ（1 つが投げても残りを閉じる）、全てが一覧から
     * 抜けたら装置と作業スレッドを止める。閉じ終えていないビュー（待つ間に割り込まれた）が残れば装置を止めずに投げ、呼び直すと続きを閉じる。
     */
    @Override
    public void close() {
        List<EngineSurface> open;
        synchronized (this) {
            if (finished) return;
            for (EngineSurface v : views) {
                if (v.onLogicThread()) {
                    throw new IllegalStateException("BulixEngine#close はビューの論理の側の仕事の中からは呼ばない（エンジンとビューは開いたまま）");
                }
            }
            closed = true;
            open = new ArrayList<>(views);
        }
        CloseFailures failures = new CloseFailures();
        for (EngineSurface v : open) failures.attempt(v::close); // 子のビューを先に閉じる（ビューは自分で views から抜ける）
        boolean last;
        synchronized (this) {
            if (finished) { // 専用のエンジンのビューが抜けるときに、入れ子の close が閉じ終えた
                failures.throwIfAny();
                return;
            }
            last = views.isEmpty();
            if (last) finished = true;
        }
        if (!last) failures.throwAfter(new IllegalStateException("閉じ終えていないビューが残る（装置と作業スレッドは止めていない）。close() を呼び直す"));
        failures.attempt(devices::close); // 子のビューの描画器を全て閉じた後に、エンジンの装置を壊す
        failures.attempt(workers::close);
        failures.throwIfAny();
    }
}
