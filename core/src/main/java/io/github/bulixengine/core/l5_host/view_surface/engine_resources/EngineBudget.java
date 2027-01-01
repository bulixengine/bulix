package io.github.bulixengine.core.l5_host.view_surface.engine_resources;

import io.github.bulixengine.api.frame.ResourceBudget;
import io.github.bulixengine.api.frame.ResourceUsage;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import org.jetbrains.annotations.ApiStatus;

/**
 * 公開 API の {@link ResourceBudget} の実装（BX-313J）: core の予算 {@link ResourcePool} を包むだけ（core は公開 API を参照しない）。
 * エンジン（{@code BulixEngine.builder().resourceBudget}。実体は {@code EngineRuntime}）が 1 つ作り、ビュー（{@code EngineSurface}）が中の予算に描画器の勘定を開く。
 */
@ApiStatus.Internal
public final class EngineBudget implements ResourceBudget {
    private final ResourcePool pool;

    public EngineBudget(ResourcePool pool) {
        this.pool = pool;
    }

    /** 中の予算（面と試験が使う）。 */
    public ResourcePool pool() { return pool; }

    @Override public long cpuLimit() { return pool.cpuLimit(); }

    @Override public long gpuLimit() { return pool.gpuLimit(); }

    @Override
    public void limits(long cpuBytes, long gpuBytes) {
        if (cpuBytes < 0 || gpuBytes < 0) throw new IllegalArgumentException("budget must be >= 0: " + cpuBytes + ", " + gpuBytes);
        pool.limits(cpuBytes, gpuBytes);
    }

    @Override
    public void trim() {
        pool.trim();
        io.github.bulixengine.core.l1_base.text.font.LoadedFace.releaseIdle(0); // 使っていない書体のファイル（使うと開き直す。BX-366D）
    }

    @Override public ResourceUsage usage() { return api(pool.usage()); }

    /** core の使用量の写しを公開 API の形へ。 */
    public static ResourceUsage api(ResourcePool.Usage u) {
        return new ResourceUsage(u.cpuBytes(), u.gpuBytes(), u.cpuPeak(), u.gpuPeak(), u.allocations(), u.reclaimedBytes(), u.views(), u.categories());
    }
}
