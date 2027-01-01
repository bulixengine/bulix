package io.github.bulixengine.core.l5_host.view_surface.engine_resources;

import io.github.bulixengine.api.frame.GpuApi;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.core.l4_paint.gpu_renderer.GpuBackends;

import java.util.ArrayList;
import java.util.List;

/**
 * エンジンが持つ GPU の装置（API ごとに 1 つ。BX-362C）。最初に GPU のビューを作るときに開き、そのエンジンの GPU のビューは全て同じ
 * 装置の上に描画器を作る（描画器は装置を壊さない）。エンジンを閉じるときは、子のビューを閉じた後に {@link #close} で壊す。
 * ホストが渡した装置（{@code View.Builder#hostDevice}）はここに入れない（ホストのもの）。
 */
public final class EngineDevices {

    /** 今使える装置（閉じ始めたら空）。 */
    private final List<GpuBackends.Opened> open = new ArrayList<>(1);
    private final OwnedResources mine = new OwnedResources();

    /** {@code api}（null は自動）の装置。開いていれば同じものを、無ければ開く。 */
    public synchronized GpuBackends.Opened device(GpuApi api) {
        if (mine.isClosed()) throw new IllegalStateException("エンジンは閉じている");
        for (GpuBackends.Opened o : open) if (api == null || o.context().api() == api) return o;
        GpuBackends.Opened o = GpuBackends.openContext(api);
        mine.own(o.context());
        open.add(o);
        return o;
    }

    /** 開いた装置の数（試験）。 */
    synchronized int count() {
        return open.size();
    }

    /** 開いた装置を後ろから壊す（子のビューを閉じた後。1 つが失敗しても残りを壊す）。2 度目からは何もしない。 */
    public synchronized void close() {
        open.clear();
        mine.close();
    }
}
