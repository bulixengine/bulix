package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster;

import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Op;
import java.util.Objects;

/**
 * 診断の口（{@code docs/COVERAGE.html} §2 の描画の素因数）: 描画器が受け付けた画素の命令と、層を閉じるときの処理を受け手へ渡す。
 *
 * <p>状態は {@link State#OFF} と {@link State#ON} の 2 つだけで、遷移は {@link #attach}（OFF → ON）と {@link #detach}（ON → OFF）だけ
 * （それ以外の遷移は例外）。OFF では何もしない。描画器ごとに 1 つ（{@link CpuRaster} が持つ。プロセスで共有しない）。受け手は
 * テストの側の集計 {@code PaintTally}。描く結果は変えない。</p>
 */
public final class RasterProbe {
    enum State { OFF, ON }

    /** 層を閉じるときの処理（{@link CpuRaster#closeCpuLayer} の順）。 */
    public enum Layer { FILTER, CLIP, BACKDROP, MASK, COMPOSITE }

    /** 受け手: 受け付けた画素の命令（{@link StripQueue#submit}）と、層の処理 1 回とその範囲（device px の {@code {x0, y0, x1, y1}}）。 */
    public interface Sink {
        void op(Op op);
        void layer(Layer kind, int[] region);
    }

    /** ON のときの受け手（OFF なら null）。 */
    private Sink sink;

    State state() { return sink == null ? State.OFF : State.ON; }

    /** OFF → ON。 */
    public void attach(Sink s) {
        if (sink != null) throw new IllegalStateException("受け手は既に付いている（ON → ON は無い）");
        sink = Objects.requireNonNull(s, "sink");
    }

    /** ON → OFF。 */
    void detach() {
        if (sink == null) throw new IllegalStateException("受け手が付いていない（OFF → OFF は無い）");
        sink = null;
    }

    void op(Op op) { if (sink != null) sink.op(op); }
    void layer(Layer kind, int[] region) { if (sink != null) sink.layer(kind, region); }
}
