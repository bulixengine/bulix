package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourcePool;
import io.github.bulixengine.core.l4_paint.gpu_renderer.host_lent_device.LentDevice;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import org.jetbrains.annotations.Nullable;

/**
 * GPU の作業用の層（グループ・マスク・フィルターの途中・背景の写し・まとめた兄弟）の置き場（BX-313H・BX-403。計画書 §1.3 決定 DI）。作成・再利用・予算・
 * 回収をここだけが決める。形式と用途は 1 つ（双一次で読める RGBA8 の描画先）なので、候補は場所と物理寸法で絞る。
 *
 * <p><b>分け合う範囲</b>: ホストの場所を借りる描画器（{@code LentSurface}）は、エンジンの 1 つの置き場を使う（{@link GpuShared}）。命令が 1 本の列に並ぶ
 * 同じ場所（{@code LentSurface#layerPlace}）の描画器どうしが同じ層を使い回すので、同じ大きさの頁を何枚並べても、層の量は 1 枚の分。自前の装置は、
 * 文脈もスレッドもビューごとに別なので、描画器 1 つの置き場を持つ。</p>
 *
 * <p><b>状態</b>: 使用中（借りた）・空き（借りた描画器が返した。その描画器はこのフレームでもすぐ使い回せる）・完了待ち（閉じたが、GPU がまだ使っているかも
 * しれない。装置は使い終えるまで実体を残すので、その数のフレームを進めるまで予算に数える）の 3 つ。借りた層は、借りた描画器がフレームの命令を流し終える
 * （{@link #endFrame}）までほかへ渡さない。命令を溜めている途中で別のビューを描いても（描き手の中など）、混ざらない。</p>
 *
 * <p><b>予算</b>: 1 フレームに要る分は必ず渡し、{@link #budget} を超えたら {@link #overBudget} に数えて、空きの古い層を閉じる。フレームを流し終えたら、生きて
 * いる層を予算まで閉じる。使わない層は {@link #IDLE_ROUNDS} 周で閉じる（1 周は、どの描画器も多くて 1 度描く間。描画器が 1 つならフレーム）。装置が作れ
 * なかった層は null（{@link #failed} に数える）で、借りる側は取得済みの層を返す。</p>
 *
 * <p>スレッドセーフ。層の中身は持ち越さない（借りた側が消すか全部を書く）。</p>
 */
public final class GpuLayerPool implements AutoCloseable {
    /** 既定の予算（物理寸法の RGBA8 のバイト）。面の予算が狭ければ毎フレームそれに合わせて縮める（{@code GpuResources}。BX-313J）。 */
    public static final long DEFAULT_BUDGET = 512L << 20;
    /** 空きの層を閉じるまでの周の数（使わない周がこれだけ続いたら閉じる）。 */
    public static final int IDLE_ROUNDS = 8;

    /** 分け合う層の勘定（描画器 1 つの置き場なら null で、その描画器の勘定に数える）。 */
    @Nullable private final ResourceAccount account;
    private long budget = DEFAULT_BUDGET;
    /** 始めたフレームの数（全ての描画器の合計）と、周の番号（描画器が、今の周で 2 度目に描き始めたら進む）。 */
    private long frame, round;

    /** 生きている層（使用中と空き）。数は少ない（効果の入れ子の深さと寸法の種類の積）ので線形に探す。 */
    private final ArrayList<Slot> slots = new ArrayList<>();
    /** 完了待ちの層の、会計から外すフレームとバイト。 */
    private final ArrayList<long[]> retiring = new ArrayList<>();
    private long liveBytes, retiringBytes;
    private long created, evicted, overBudget, reclaimed, failed;
    /** 最後に予算を超えて渡した周（無ければ、十分に前）。 */
    private long overRound = -2;

    private static final class Slot {
        final Object place;
        final int w, h;
        final long bytes;
        /** この層を使う描画器と、その装置の持ち手（1 つ以上。どれも同じ GPU のテクスチャを指す）。 */
        final Map<GpuWorkLayers, GpuTexture> handles = new LinkedHashMap<>(2);
        /** このフレームで借りた描画器（命令を流し終えるまで）。 */
        @Nullable GpuWorkLayers holder;
        boolean inUse;
        long lastUse, lastRound;

        Slot(Object place, int w, int h) {
            this.place = place;
            this.w = w;
            this.h = h;
            this.bytes = 4L * w * h;
        }

        boolean fits(Object place, int w, int h) { return this.w == w && this.h == h && this.place.equals(place); }

        /** {@code by} が借りてよいか・閉じてよいか（ほかの描画器の、流していない命令が使っていない）。 */
        boolean freeFor(@Nullable GpuWorkLayers by) { return !inUse && (holder == null || holder == by); }
    }

    private GpuLayerPool(@Nullable ResourceAccount account) {
        this.account = account;
    }

    /** エンジンの置き場（使用量は予算 {@code pool} に数える）。 */
    static GpuLayerPool of(ResourcePool pool) {
        return new GpuLayerPool(pool.openNeeded("layers"));
    }

    /** 描画器 1 つの置き場。 */
    public static GpuLayerPool alone() {
        return new GpuLayerPool(null);
    }

    /** 層を数える勘定（描画器 1 つの置き場なら、その描画器の勘定 {@code own}）。 */
    ResourceAccount account(ResourceAccount own) { return account != null ? account : own; }

    synchronized void budget(long bytes) { budget = Math.max(0, bytes); }

    /** 予算の空きのバイト（予算 − 生きている層 − 完了待ち。負なら 0。保つ層の置き場が資源の復旧を見る。BX-313E）。 */
    synchronized long headroom() { return Math.max(0L, budget - liveBytes - retiringBytes); }

    /**
     * 物理寸法 {@code w}×{@code h} の層を {@code by} に貸す（空きの中で最後に使ったもの。無ければ作る）。装置が作れなければ null。予算を超えても貸し、
     * 数えて、空きの古い層を閉じる。
     */
    @Nullable
    synchronized GpuTexture acquire(GpuWorkLayers by, int w, int h) {
        Slot best = null;
        for (Slot s : slots) if (s.freeFor(by) && s.fits(by.place, w, h) && (best == null || s.lastUse > best.lastUse)) best = s;
        boolean fresh = best == null;
        if (fresh) {
            best = new Slot(by.place, w, h);
            makeRoom(by, best.bytes);
        }
        GpuTexture t = best.handles.get(by);
        if (t == null) {
            try {
                t = fresh ? by.device.createTexture(TextureDesc.rgba8Linear(w, h, true)) : by.device.shareTexture(best.handles.values().iterator().next());
            } catch (RuntimeException e) {
                failed++;
                return null;
            }
            best.handles.put(by, t);
        }
        if (fresh) {
            slots.add(best);
            live(best.bytes);
            created++;
            by.created++;
            by.clearNew.accept(t);
        }
        best.holder = by;
        best.inUse = true;
        best.lastUse = frame;
        best.lastRound = round;
        return t;
    }

    private void live(long more) {
        liveBytes += more;
        if (account != null) account.hold(ResourceAccount.GPU_WORK, liveBytes);
    }

    /** これから {@code bytes} の層を作ると予算を超えるなら数え、その分だけ空きの古い層を閉じる（同じ寸法の空きはもう無い）。 */
    private void makeRoom(GpuWorkLayers by, long bytes) {
        if (liveBytes + retiringBytes + bytes <= budget) return;
        overBudget++;
        overRound = round;
        for (long freed = 0; freed < bytes; ) {
            Slot old = oldestFree(by);
            if (old == null) return;
            freed += old.bytes;
            evict(old, by);
        }
    }

    /** {@code by} が借りた層 {@code t} を返す（{@code by} の後の命令がすぐ使い回せる）。借りていない層・二重に返した層は誤り。 */
    synchronized void release(GpuWorkLayers by, GpuTexture t) {
        for (Slot s : slots) {
            if (s.handles.get(by) != t) continue;
            if (!s.inUse) throw new IllegalStateException("作業用の層を二重に返した");
            s.inUse = false;
            return;
        }
        throw new IllegalStateException("作業用の層の置き場の外のテクスチャを返した");
    }

    /** {@code by} のフレームの初め（描く前）: 完了待ちの済んだ分を会計から外し、使わない空きの層と、予算を超えた分の空きの古い層を閉じる。 */
    synchronized void beginFrame(GpuWorkLayers by) {
        frame++;
        if (by.round == round) round++;
        by.round = round;
        retiring.removeIf(r -> {
            if (frame < r[0]) return false;
            retiringBytes -= r[1];
            return true;
        });
        for (int i = slots.size() - 1; i >= 0; i--) {
            Slot s = slots.get(i);
            if (round - s.lastRound >= IDLE_ROUNDS && s.freeFor(by)) evict(s, by);
        }
        fit(by);
    }

    /** {@code by} がフレームの命令を流し終えた: 借りた層をほかの描画器へも渡せるようにし、予算を超えた分を閉じる。閉じたバイトを返す。 */
    synchronized long endFrame(GpuWorkLayers by) {
        for (Slot s : slots) {
            if (s.holder != by) continue;
            if (s.inUse) reclaimed++; // 返し忘れ
            s.holder = null;
            s.inUse = false;
        }
        return fit(by);
    }

    /** 予算を超えた分の空きの古い層を閉じる（使用中の層は閉じない）。閉じたバイトを返す。 */
    synchronized long fit(GpuWorkLayers by) {
        return shrink(by, budget);
    }

    /** 空きの層を全て閉じる（低メモリの知らせ。BX-313J。使用中の層は閉じない）。閉じたバイトを返す。 */
    synchronized long evictFree(GpuWorkLayers by) {
        return shrink(by, 0L);
    }

    private long shrink(GpuWorkLayers by, long to) {
        long before = liveBytes;
        while (liveBytes > to) {
            Slot old = oldestFree(by);
            if (old == null) break;
            evict(old, by);
        }
        return before - liveBytes;
    }

    /** {@code by} が閉じてよい空きの層のうち、最後に使ったのが一番古いもの。無ければ null。 */
    @Nullable
    private Slot oldestFree(GpuWorkLayers by) {
        Slot best = null;
        for (Slot s : slots) if (s.freeFor(by) && (best == null || s.lastUse < best.lastUse)) best = s;
        return best;
    }

    /** 空きの層を、全ての描画器の持ち手ごと閉じる。{@code by} の持ち手は溜めた命令の後に、ほかの描画器の持ち手（使う命令は残っていない）は今。 */
    private void evict(Slot s, GpuWorkLayers by) {
        slots.remove(s);
        retire(s, by);
        OwnedResources gone = new OwnedResources();
        s.handles.forEach((user, t) -> gone.own(user == by ? t : () -> LentDevice.closeNow(t)));
        gone.close();
    }

    private void retire(Slot s, GpuWorkLayers by) {
        live(-s.bytes);
        retiringBytes += s.bytes;
        retiring.add(new long[]{s.lastUse + by.device.framesInFlight() + 1L, s.bytes});
        evicted++;
    }

    /**
     * {@code by} の持ち手を全て手放す（大きさを変えた・見せていない・描き終えられなかった・閉じる）。ほかの描画器も使っている層は残る。{@code close} が
     * 偽なら、装置の文脈へもう入れないので、閉じずに一覧から外すだけ（物は文脈と一緒に消える）。
     */
    synchronized void leave(GpuWorkLayers by, boolean close) {
        OwnedResources gone = new OwnedResources();
        for (int i = slots.size() - 1; i >= 0; i--) {
            Slot s = slots.get(i);
            GpuTexture t = s.handles.remove(by);
            if (t == null) continue;
            if (close) gone.own(t);
            if (s.holder == by) {
                s.holder = null;
                s.inUse = false;
            }
            if (!s.handles.isEmpty()) continue;
            slots.remove(i);
            retire(s, by);
        }
        gone.close();
    }

    /** 描画器 1 つの置き場なら、今のバイトをその勘定 {@code own} へ書く（分け合う置き場の勘定には、変わるたびに書いてある）。 */
    synchronized void hold(ResourceAccount own) {
        if (account == null) own.hold(ResourceAccount.GPU_WORK, liveBytes);
    }

    /** この 1 周に予算を超えて渡していれば、ほかの勘定に取り分まで返させる（{@code cut}: 自分の上限でなく、面の予算に削られた）。 */
    synchronized void publish(ResourceAccount own, boolean cut) {
        if (cut && round - overRound <= 1) account(own).starve(ResourceAccount.GPU_WORK);
        if (account != null) account.publish();
    }

    /** 生きている層（使用中と空き）のバイト（資源の勘定。BX-313J）。 */
    synchronized long liveBytes() { return liveBytes; }

    /**
     * 会計と数（試験と監査）: {@code {生きている層の数, そのバイト, 使用中の数, 完了待ちの数, そのバイト, 作った数, 閉じた数, 予算を超えて渡した数,
     * 返し忘れを戻した数, 作れなかった数}}。バイトは物理寸法の RGBA8 換算（ドライバの実使用量は含まない）。
     */
    synchronized long[] stats() {
        int inUse = 0;
        for (Slot s : slots) if (s.inUse) inUse++;
        return new long[]{slots.size(), liveBytes, inUse, retiring.size(), retiringBytes, created, evicted, overBudget, reclaimed, failed};
    }

    /** 勘定を閉じる（描画器は先に全て閉じてある）。 */
    @Override
    public synchronized void close() {
        slots.clear();
        retiring.clear();
        liveBytes = retiringBytes = 0;
        if (account != null) account.close();
    }
}
