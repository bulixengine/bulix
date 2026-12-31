package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuTexture;
import java.util.function.Consumer;
import org.jetbrains.annotations.Nullable;

/**
 * GPU の描画器 1 つが使う作業用の層（BX-313H・BX-403）。置き場 {@link GpuLayerPool} から借りて返す。ここが決めるのは、要る大きさから物理寸法を選ぶこと
 * だけ。
 *
 * <p><b>物理寸法と使う範囲</b>: 層は今の描く先と同じ大きさ（使う範囲）で使うが、確保は使う範囲を {@link #grain} の倍数へ切り上げた物理寸法
 * で行う（主の描画先と同じ大きさなら切り上げない: 主の描画先の大きさは窓を変えるまで変わらない）。大きさが少しずつ変わる層（幅を動かす
 * 保つ層の中のフィルターなど）は同じ物理寸法の層を使い回す。使う範囲は {@link GpuTexture#use} で層に持たせ、読む側（{@code GpuEffects}）は
 * 物理寸法で割った座標で引き、範囲の外の余白を引かない。同じ使う範囲の層は物理寸法も同じなので、1 つの効果が読む層は同じ寸法になる。</p>
 */
public final class GpuWorkLayers {
    /**
     * 物理寸法の刻み（画素）。幅 120〜151px・高さ 110px のぼかしを保つ層に置いて 1px ずつ広げる系列（§4.5。{@code GpuWorkLayersTest}）で
     * 作った層の数とピークのバイトを比べた（2026-12-13）: 刻み 1（使う範囲どおり）96 枚・2,385,600 B、16 は 9 枚・635,904 B、32 は 6 枚・
     * 675,840 B、64 は 3 枚・442,368 B、128 は 3 枚・786,432 B。64 が両方で最小。大きな描く先では 64 の余白は 1 割未満。
     */
    static final int DEFAULT_GRAIN = 64;

    private final GpuLayerPool pool;
    final GpuDevice device;
    /** 層を使い回してよい場所（置き場の中で、これが等しい描画器どうし）。 */
    final Object place;
    /** 作った層を描く前に消す（中身の決まらない確保の後の 1 回だけ）。 */
    final Consumer<GpuTexture> clearNew;
    private int grain = DEFAULT_GRAIN;
    /** 最後に描き始めた周（{@link GpuLayerPool}。まだ描いていなければ -1）と、この描画器が作った層の数。 */
    long round = -1, created;

    public long created() { return created; }

    public GpuWorkLayers(GpuLayerPool pool, GpuDevice device, Object place, Consumer<GpuTexture> clearNew) {
        this.pool = pool;
        this.device = device;
        this.place = place;
        this.clearNew = clearNew;
    }

    public void grain(int px) { grain = Math.max(1, px); }

    /**
     * 使う範囲の 1 辺 {@code used} の物理寸法（{@code exact}: 主の描画先と同じ寸法の層なので切り上げない）。刻みで切り上げ、テクスチャの
     * 上限で抑える（使う範囲より小さくはしない）。
     */
    private int side(int used, boolean exact) {
        if (exact) return used;
        long up = ((long) used + grain - 1) / grain * grain;
        return (int) Math.max(used, Math.min(Math.max(1, device.caps().maxTextureSize()), up));
    }

    /** 使う範囲 {@code uw}×{@code uh} の層を借りる（主の描画先は {@code mainW}×{@code mainH}）。装置が作れなければ null。 */
    @Nullable
    public GpuTexture acquire(int uw, int uh, int mainW, int mainH) {
        boolean exact = uw == mainW && uh == mainH;
        GpuTexture t = pool.acquire(this, side(uw, exact), side(uh, exact));
        if (t != null) t.use(uw, uh);
        return t;
    }

    /** 借りた層を返す（このフレームの後の命令がすぐ使い回せる）。 */
    public void release(GpuTexture t) { pool.release(this, t); }

    /** フレームの初め（描く前）。 */
    public void beginFrame() { pool.beginFrame(this); }

    /** フレームの命令を流し終えた（層をほかの描画器へも渡し、予算まで返す）。閉じたバイトを返す。 */
    public long endFrame() { return pool.endFrame(this); }

    /** 予算を超えた分の空きの層・空きの層の全てを閉じる。 */
    public void fit() { pool.fit(this); }

    public void evictFree() { pool.evictFree(this); }

    /** 自分の持ち手を全て手放す（ほかの描画器も使っている層は残る）。続けて使える。 */
    public void releaseAll() { pool.leave(this, true); }

    /** 閉じずに一覧から外す（装置の文脈へもう入れない）。 */
    public void forget() { pool.leave(this, false); }

    public void budget(long bytes) { pool.budget(bytes); }

    public long headroom() { return pool.headroom(); }

    public long liveBytes() { return pool.liveBytes(); }

    /** 層を数える勘定（分け合う置き場の勘定か、描画器の勘定 {@code own}）。 */
    public ResourceAccount account(ResourceAccount own) { return pool.account(own); }

    public void hold(ResourceAccount own) { pool.hold(own); }

    public void publish(ResourceAccount own, boolean cut) { pool.publish(own, cut); }

    /** 置き場の会計と数（{@link GpuLayerPool#stats}）。 */
    public long[] stats() { return pool.stats(); }
}
