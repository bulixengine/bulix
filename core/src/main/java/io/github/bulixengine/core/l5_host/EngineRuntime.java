package io.github.bulixengine.core.l5_host;

import io.github.bulixengine.core.l5_host.host_media.VideoDecoderBridge;
import io.github.bulixengine.core.l5_host.view_surface.EngineSurface;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.CloseFailures;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.EngineBudget;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.EngineDevices;
import io.github.bulixengine.core.l5_host.view_surface.engine_resources.EngineResources;
import io.github.bulixengine.api_bridge.EngineInstance;
import io.github.bulixengine.api_bridge.EngineSpec;
import io.github.bulixengine.api_bridge.ViewSpec;
import io.github.bulixengine.core.l3_layout.LayoutTaskPool;
import io.github.bulixengine.core.l3_layout.LayoutWorkers;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuShared;
import io.github.bulixengine.core.l4_paint.image_resources.ImageStore;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.frame.ResourceBudget;
import io.github.bulixengine.api.View;
import io.github.bulixengine.spi.media.VideoDecoder;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.ApiStatus;

/**
 * {@link BulixEngine} の実体（計画書 §2.5 の BX-360）: 作業スレッドの池・画素の資源の総予算・動画の復号の口と、開いているビューを持つ。
 * ビューは自分の文脈（翻訳・資源・書体・{@code @font-face} の登録簿）にこのエンジンの池を差し込むので、並列の区間はエンジンの池で動き、
 * プロセスの既定の池（global の文脈。MOD と単体の試験）を変えない。
 *
 * <p>閉じる順: 開いているビューを作った順に閉じ（各ビューは自分の論理の実行列を止め、描画器と画像の取得と {@code @font-face} を捨てる）、
 * 全てが一覧から抜けた後に装置と作業スレッドを止める。子のビューの論理の側の仕事の中からは呼ばない（断って何も変えない）。閉じ終えた後の
 * 2 度目からは何もしない（{@link #close}）。ホストが渡した GPU の装置はビューの描画器が閉じない。</p>
 */
@ApiStatus.Internal
public final class EngineRuntime implements EngineInstance {

    /** ビューの間で分け合うもの（作業スレッド・総予算・復号した画像・GPU の物・動画の復号の口・GPU の装置）。 */
    private final EngineResources shared;
    /** 開いているビュー（作った順。閉じたビューは自分で抜ける）。 */
    private final List<EngineSurface> views = new ArrayList<>();
    /** 閉じ始めた（{@link #createView} を断る）。 */
    private boolean closed;
    /** 子のビューを全て閉じ、装置と作業スレッドを止めた（2 度目からの {@link #close} は何もしない）。 */
    private boolean finished;

    public EngineRuntime(EngineSpec spec, BulixEngine owner) {
        EngineBudget budget = new EngineBudget(new ResourcePool(spec.cpuBytes(), spec.gpuBytes()));
        VideoDecoder decoder = spec.videoDecoder() != null ? spec.videoDecoder() : VideoDecoderBridge.installed();
        // 作業スレッドの池は最後に作る（ほかの部品を作れなかったときに池を残さない）
        LayoutWorkers workers = new LayoutWorkers(spec.workerThreads() > 0 ? spec.workerThreads() : LayoutTaskPool.defaultThreads());
        this.shared = new EngineResources(owner, workers, budget, ImageStore.pooled(budget.pool()), GpuShared.of(budget.pool()), decoder, new EngineDevices());
    }

    @Override
    public View createView(ViewSpec spec) {
        return createView(spec, false);
    }

    /** 窓に出すビュー（{@code View.Builder#openWindow}。BX-365I）か、自分の描画器へ描くビューを作って一覧に入れる。 */
    public EngineSurface createView(ViewSpec spec, boolean windowed) {
        synchronized (this) {
            if (closed) throw new IllegalStateException("エンジンは閉じている");
        }
        boolean closesEngine = spec.closesEngine(); // 作り方の値（最初の文書の HTML を含む）は、閉じるときのために持ち続けない
        EngineSurface view = EngineSurface.create(spec, shared, v -> viewClosed(v, closesEngine), windowed);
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
        return shared.budget();
    }

    @Override
    public int workerThreads() {
        return shared.workers().count();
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
     * 閉じる（BX-367A）: 子のビューの論理の側の仕事の中から呼んだら、親と子の状態を何も変えずに {@code IllegalStateException} で断る。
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
        failures.attempt(shared.devices()::close); // 子のビューの描画器を全て閉じた後に、エンジンの装置を壊す
        failures.attempt(shared.gpu()::close);
        failures.attempt(shared.images()::close);
        failures.attempt(shared.workers()::close);
        failures.throwIfAny();
    }
}
