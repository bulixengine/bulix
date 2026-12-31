package io.github.bulixengine.core.l4_paint;

import io.github.bulixengine.core.l1_base.stage_timing.PipelineStage;
import io.github.bulixengine.core.l1_base.stage_timing.StageProfiler;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.PreparedFrame;
import io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame;
import java.util.List;

/**
 * 任意の {@link RenderBackend} を包み、{@link #render} の所要を {@link PipelineStage#PAINT} に記録する。
 * 描画結果には何も足さない（全部を委譲する）。渡した {@link StageProfiler} が無効なら時計も読まない。
 *
 * <p>GPU 版では {@code render} は命令の発行までで、GPU の実行時間は含まない。
 * GPU 側は {@code GpuRenderBackend#enableGpuTiming} が {@link PipelineStage#GPU} に別に記録する。
 */
public final class ProfilingRenderBackend implements RenderBackend {

    private final RenderBackend delegate;
    private final StageProfiler profiler;

    /** {@code delegate} の描画の所要を {@code profiler} に記録する。 */
    public ProfilingRenderBackend(RenderBackend delegate, StageProfiler profiler) {
        this.delegate = java.util.Objects.requireNonNull(delegate);
        this.profiler = java.util.Objects.requireNonNull(profiler);
    }

    /** 包んでいる実体。 */
    public RenderBackend delegate() {
        return delegate;
    }

    @Override
    public PreparedFrame prepare(RenderFrame frame) {
        return delegate.prepare(frame);
    }

    @Override
    public void render(PreparedFrame frame) {
        long t0 = profiler.begin(PipelineStage.PAINT);
        try {
            delegate.render(frame);
        } finally {
            profiler.end(PipelineStage.PAINT, t0);
        }
    }

    @Override
    public Pixmap pixmap() {
        return delegate.pixmap();
    }

    @Override
    public float devicePixelRatio() {
        return delegate.devicePixelRatio();
    }

    @Override public io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount account() { return delegate.account(); }

    @Override public void account(io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount account) { delegate.account(account); }

    @Override public void reclaim(boolean shown) { delegate.reclaim(shown); }

    @Override public boolean holdsPicture() { return delegate.holdsPicture(); }

    @Override public void resize(int cssW, int cssH, float devicePixelRatio) { delegate.resize(cssW, cssH, devicePixelRatio); }

    @Override
    public void close() {
        delegate.close();
    }
}
