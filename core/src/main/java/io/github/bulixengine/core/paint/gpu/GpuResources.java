package io.github.bulixengine.core.paint.gpu;

import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.core.paint.budget.ResourceAccount;
import io.github.bulixengine.core.paint.budget.ResourcePool;

/**
 * GPU の描画器の資源の勘定（M9-2J）: 作業用の層（{@link GpuWorkLayers}）と保つ層（{@link GpuRetainedLayers}）の会計を面の予算
 * （{@link ResourceAccount}）へつなぐ。作業用の層の予算は毎フレーム {@code min(既定, 予算の空き)}、保つ層は {@code min(上限, 予算の空き)} で、
 * 予算が返すよう求めれば、描くスレッドで空きの作業用の層、保つ層の順に返す（使用中の層は返さない）。足りないフレームは作業用の層の判定
 * （{@link GpuWorkLayers#affords}）が効果を CPU の層で描かせ、保つ層は理由つきで拒む（M9-2E）ので、絵は予算に依らない。
 * 描画スレッドだけが触る。
 */
final class GpuResources {
    private final GpuRenderBackend gpu;
    ResourceAccount account = ResourceAccount.detached();
    private long seenCreated, seenRefused;
    /** 作業用の層の予算の上限（描画器の設定。既定 {@link GpuWorkLayers#DEFAULT_BUDGET}）。 */
    private long workCeiling = GpuWorkLayers.DEFAULT_BUDGET;

    GpuResources(GpuRenderBackend gpu) {
        this.gpu = gpu;
    }

    /** 勘定を替える（前の勘定は閉じる）。 */
    void account(ResourceAccount next) {
        if (next == account) return;
        account.close();
        account = next;
        report();
    }

    /** フレームの初め（作業用の層の {@code beginFrame} の前）: 作業用の層の予算を面の予算の空きに合わせる。 */
    void beginFrame() {
        gpu.work.budget(workBudget());
    }

    private long workBudget() {
        return Math.min(workCeiling, account.headroom(ResourceAccount.GPU_WORK));
    }

    /** 作業用の層の予算の上限を替える（すぐ作業用の層の予算にも写す）。 */
    void workCeiling(long bytes) {
        workCeiling = Math.max(0L, bytes);
        gpu.work.budget(workBudget());
    }

    /**
     * 予算の求めがあれば返す（描くスレッドで、フレームの外。ホストの文脈の中で呼ぶ）: 低メモリの知らせなら空きの作業用の層と保つ層を全て、
     * 使ってよい量を超えたなら、空きの作業用の層を予算まで → まだ超えていれば空きの作業用の層を全て → まだ超えていれば保つ層を返す。
     */
    void reclaim() {
        int why = account.takeReclaim();
        if (why == ResourceAccount.NONE) return;
        long before = reclaimable();
        if (why == ResourceAccount.TRIM) {
            gpu.work.evictFree();
            gpu.dropRetained();
            gpu.canvas().images.trim();
        } else {
            gpu.work.budget(workBudget());
            gpu.work.fit();
            measure();
            if (account.over(ResourcePool.GPU)) gpu.work.evictFree();
            measure();
            if (account.over(ResourcePool.GPU) || account.over(ResourcePool.CPU)) gpu.dropRetained();
        }
        measure();
        account.count(0, Math.max(0L, before - reclaimable()));
    }

    private long reclaimable() {
        return gpu.work.liveBytes() + gpu.retained.heldBytes() + gpu.retainedScratchBytes();
    }

    /** 描いた後: 今のバイトを勘定へ書き、このフレームに作業用の層を予算で断っていれば削られたと知らせて、印を予算へ出す。 */
    void report() {
        measure();
        long refused = gpu.work.stats()[7];
        if (refused != seenRefused && workBudget() < workCeiling) account.starve(ResourceAccount.GPU_WORK);
        seenRefused = refused;
        account.publish();
    }

    /** 今のバイトと新しく確保した回数を勘定へ書く（返した後にも。削られた印はフレームの終わりにだけ出す）。 */
    private void measure() {
        GpuTexture target = gpu.colorTarget();
        account.hold(ResourceAccount.GPU_TARGET, target == null ? 0L : 4L * target.width() * target.height());
        account.hold(ResourceAccount.GPU_WORK, gpu.work.liveBytes());
        account.hold(ResourceAccount.GPU_RETAINED, gpu.retained.heldBytes());
        account.hold(ResourceAccount.GPU_ATLAS, gpu.canvas().atlasBytes());
        Scene3DRenderer worlds = gpu.scene3dRenderer();
        account.hold(ResourceAccount.GPU_IMAGES, gpu.canvas().images.ownBytes() + (worlds == null ? 0L : worlds.heldBytes()));
        long overlay = 0;
        for (GpuTexture t : gpu.overlayTex.values()) overlay += 4L * t.width() * t.height();
        account.hold(ResourceAccount.GPU_OVERLAY, overlay);
        account.hold(ResourceAccount.CPU_SCREEN, gpu.cpuPixelsAllocated() ? 4L * gpu.width * gpu.height : 0L);
        account.hold(ResourceAccount.CPU_RETAINED, gpu.retainedScratchBytes());
        long created = gpu.work.created() + gpu.retained.created;
        account.count(created - seenCreated, 0);
        seenCreated = created;
    }

    /** 描画器を閉じた: 勘定を閉じる。 */
    void close() {
        account.close();
    }
}
