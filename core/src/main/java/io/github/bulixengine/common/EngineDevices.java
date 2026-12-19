package io.github.bulixengine.common;

import io.github.bulixengine.core.paint.gpu.GpuApiKind;
import io.github.bulixengine.core.paint.gpu.GpuBackends;

import java.util.ArrayList;
import java.util.List;

/**
 * エンジンが持つ GPU の装置（API ごとに 1 つ。M6f-4C）。最初に GPU のビューを作るときに開き、そのエンジンの GPU のビューは全て同じ
 * 装置の上に描画器を作る（描画器は装置を壊さない）。エンジンを閉じるときは、子のビューを閉じた後に {@link #close} で壊す。
 * ホストが渡した装置（{@code View.Builder#hostDevice}）はここに入れない（ホストのもの）。
 */
final class EngineDevices {

    private final List<GpuBackends.Opened> open = new ArrayList<>(1);
    private boolean closed;

    /** {@code api}（null は自動）の装置。開いていれば同じものを、無ければ開く。 */
    synchronized GpuBackends.Opened device(GpuApiKind api) {
        if (closed) throw new IllegalStateException("エンジンは閉じている");
        for (GpuBackends.Opened o : open) if (api == null || o.device().api() == api) return o;
        GpuBackends.Opened o = GpuBackends.openDevice(api);
        open.add(o);
        return o;
    }

    /** 開いた装置の数（試験）。 */
    synchronized int count() {
        return open.size();
    }

    /** 開いた装置を後ろから壊す（子のビューを閉じた後。1 つが失敗しても残りを壊す）。2 度目からは何もしない。 */
    void close() {
        List<GpuBackends.Opened> devices;
        synchronized (this) {
            if (closed) return;
            closed = true;
            devices = new ArrayList<>(open);
            open.clear();
        }
        RuntimeException failure = null;
        for (int i = devices.size() - 1; i >= 0; i--) {
            try {
                devices.get(i).device().close();
            } catch (RuntimeException e) {
                if (failure == null) failure = e;
                else failure.addSuppressed(e);
            }
        }
        if (failure != null) throw failure;
    }
}
