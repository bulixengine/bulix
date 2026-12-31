package io.github.bulixengine.core.l4_paint.resource_budget;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 描画器の画素の資源の予算（BX-313J。計画書 §3.5 BX-313J）: ホスト・デバイスごとに 1 つ作り、描画器ごとの勘定（{@link ResourceAccount}）を開く。
 * CPU のヒープの画素と GPU の論理容量を別の上限で持ち、面の合計・最大・確保と回収の回数を数える。
 *
 * <p><b>配り方</b>: 勘定が今使ってよい量は {@code 上限 − ほかの勘定の使用量}（{@link #allowance}）。取り分（上限 ÷ 勘定の数）に届かずに
 * 削った勘定がある間は、ほかの勘定の使ってよい量を取り分までに抑える（先に取った面が予算を占め続けない）。予算は値の比較だけで、資源には
 * 触らない: 返すのは各勘定の持ち主が自分の描くスレッドで行う（{@link ResourceAccount#takeReclaim}）。{@link #limits}・{@link #trim} は持ち主へ
 * 知らせるだけ。</p>
 *
 * <p>スレッドセーフ（勘定の更新と問い合わせはこの予算で同期する。1 フレームに数回で、資源の確保の前後だけ）。プロセスに 1 つの状態は持たない
 * （作った持ち主のもの）。公開 API の {@code ResourceBudget} はこれを包む（{@code core.l5_host.view_surface.engine_resources.EngineBudget}。core は公開 API を参照しない）。</p>
 */
public final class ResourcePool {
    public static final int CPU = 0, GPU = 1;
    /** 上限の無い値（公開 API の {@code ResourceBudget.UNLIMITED} と同じ）。 */
    public static final long UNLIMITED = Long.MAX_VALUE;

    /**
     * 使用量の写し（公開 API の {@code ResourceUsage} と同じ並び）。バイトは物理寸法の RGBA8 換算。分類は {@link ResourceAccount} の名前の順。
     */
    public record Usage(long cpuBytes, long gpuBytes, long cpuPeak, long gpuPeak, long allocations, long reclaimedBytes, int views,
                        Map<String, Long> categories) {
        public Usage {
            categories = java.util.Collections.unmodifiableMap(new java.util.LinkedHashMap<>(categories)); // 分類の順を保つ
        }
    }

    private final long[] limit = new long[2];
    private final long[] total = new long[2], peak = new long[2];
    private final List<ResourceAccount> accounts = new ArrayList<>();
    /** {@link #trim} の回数（勘定は見た回数と比べて返す）。 */
    private long trims;
    /** 閉じた勘定の分を含む累計。 */
    private long allocations, reclaimedBytes;

    public ResourcePool(long cpuBytes, long gpuBytes) {
        limits(cpuBytes, gpuBytes);
    }

    /** 上限の無い予算（予算を渡されない面の自分だけの予算）。 */
    public static ResourcePool unlimited() {
        return new ResourcePool(UNLIMITED, UNLIMITED);
    }

    /** 描画器 1 つの勘定を開く（{@code name} は診断用）。閉じるまで数える。 */
    public synchronized ResourceAccount open(String name) {
        return open(new ResourceAccount(this, name, true, true));
    }

    /** ビューの間で分け合う資源（復号した画像と、その GPU のテクスチャ。BX-396）の勘定を開く。合計には数え、ビューの数には数えない。 */
    public synchronized ResourceAccount openShared(String name) {
        return open(new ResourceAccount(this, name, false, true));
    }

    /**
     * 同上で、1 フレームに要る分しか持たない資源（分け合う作業用の層。BX-403）の勘定: ほかの勘定が削られても、取り分まで返させない（次のフレームに
     * また要る）。使ってよい量は {@code 上限 − ほかの勘定の使用量} のまま。
     */
    public synchronized ResourceAccount openNeeded(String name) {
        return open(new ResourceAccount(this, name, false, false));
    }

    private ResourceAccount open(ResourceAccount a) {
        accounts.add(a);
        return a;
    }

    public synchronized long cpuLimit() { return limit[CPU]; }

    public synchronized long gpuLimit() { return limit[GPU]; }

    /** 上限を変える（負は 0。{@link #UNLIMITED} は上限なし）。持ち主を起こし、超えた勘定は次のフレームの初めに返す。 */
    public void limits(long cpuBytes, long gpuBytes) {
        synchronized (this) {
            limit[CPU] = Math.max(0L, cpuBytes);
            limit[GPU] = Math.max(0L, gpuBytes);
        }
        wakeAll();
    }

    /** 低メモリの知らせ（全ての勘定が次のフレームの初めに再生成できる資源を返す）。 */
    public void trim() {
        synchronized (this) {
            trims++;
        }
        wakeAll();
    }

    /** 今の使用量（全ての勘定の合計）。 */
    public synchronized Usage usage() {
        long[] cats = new long[ResourceAccount.CATEGORIES];
        for (ResourceAccount a : accounts) for (int c = 0; c < cats.length; c++) cats[c] += a.held[c];
        return new Usage(total[CPU], total[GPU], peak[CPU], peak[GPU], allocations, reclaimedBytes, views(),
                ResourceAccount.named(cats));
    }

    /** 最大を今の使用量へ戻す（試験の区間ごとの最大を測る）。 */
    public synchronized void resetPeaks() {
        peak[CPU] = total[CPU];
        peak[GPU] = total[GPU];
        for (ResourceAccount a : accounts) a.resetPeaks();
    }

    /** 開いているビューの描画器の勘定の数。 */
    public synchronized int views() {
        int n = 0;
        for (ResourceAccount a : accounts) if (a.view) n++;
        return n;
    }

    /** 種類 {@code kind} を分け合う勘定の数（ビューの描画器の全てと、今持っている分け合う資源の勘定）。 */
    private int sharers(int kind) {
        int n = 0;
        for (ResourceAccount a : accounts) if (a.view || a.own[kind] > 0) n++;
        return n;
    }

    // ---- 勘定から（同期の中） ----

    /** 勘定 {@code a} が種類 {@code kind} を今使ってよい量（0 以上）。 */
    synchronized long allowance(ResourceAccount a, int kind) {
        long others = total[kind] - a.own[kind];
        long l = limit[kind];
        long allow = l == UNLIMITED ? UNLIMITED : l - others;
        if (l != UNLIMITED && a.yields && accounts.size() > 1 && otherStarving(a, kind)) allow = Math.min(allow, l / Math.max(1, sharers(kind)));
        return Math.max(0L, allow);
    }

    private boolean otherStarving(ResourceAccount a, int kind) {
        for (ResourceAccount o : accounts) if (o != a && o.starving[kind]) return true;
        return false;
    }

    /** 勘定 {@code a} の分類 {@code cat} のバイトを {@code bytes} にする。 */
    synchronized void hold(ResourceAccount a, int cat, long bytes) {
        int kind = ResourceAccount.KIND[cat];
        long d = bytes - a.held[cat];
        if (d == 0 || a.closed) return; // 閉じた描画器を後から描いても数えない
        a.held[cat] = bytes;
        a.own[kind] += d;
        a.peak[kind] = Math.max(a.peak[kind], a.own[kind]);
        total[kind] += d;
        peak[kind] = Math.max(peak[kind], total[kind]);
    }

    synchronized void counted(ResourceAccount a, long allocated, long reclaimed) {
        if (a.closed) return;
        a.allocations += allocated;
        a.reclaimedBytes += reclaimed;
        allocations += allocated;
        reclaimedBytes += reclaimed;
    }

    synchronized void starving(ResourceAccount a, boolean cpu, boolean gpu) {
        if (a.closed) return;
        a.starving[CPU] = cpu;
        a.starving[GPU] = gpu;
    }

    synchronized long trims() { return trims; }

    /**
     * 勘定 {@code a} が返すべきか（読むだけ）: 知らせを見ていない、または再生成できる資源を持ったまま使ってよい量を超えた種類がある。
     */
    synchronized boolean pending(ResourceAccount a) {
        if (a.closed) return false;
        return a.seenTrims != trims && (a.view || a.reclaimable() > 0) || over(a);
    }

    /** 勘定 {@code a} が、再生成できる資源を持ったまま、使ってよい量を超えているか。 */
    synchronized boolean over(ResourceAccount a) {
        for (int kind = 0; kind < 2; kind++) if (a.own[kind] > allowance(a, kind) && a.reclaimable(kind) > 0) return true;
        return false;
    }

    /** 勘定 {@code a} を閉じる（使用量を 0 にして外す。累計は予算に残る）。 */
    synchronized void close(ResourceAccount a) {
        if (a.closed) return;
        for (int c = 0; c < ResourceAccount.CATEGORIES; c++) hold(a, c, 0L);
        a.starving[CPU] = a.starving[GPU] = false;
        a.closed = true;
        accounts.remove(a);
    }

    /** 全ての勘定の持ち主を起こす（同期の外で。起こす口は窓の系を叩くだけ）。 */
    private void wakeAll() {
        List<ResourceAccount> copy;
        synchronized (this) {
            copy = List.copyOf(accounts);
        }
        for (ResourceAccount a : copy) a.wake();
    }
}
