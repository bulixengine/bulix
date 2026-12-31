package io.github.bulixengine.core.l4_paint.resource_budget;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 描画器 1 つか、ビューの間で分け合う画像（{@link ResourcePool#openShared}。BX-396）・作業用の層（{@link ResourcePool#openNeeded}。BX-403）の資源の勘定（BX-313J）: 分類ごとの今のバイトを予算（{@link ResourcePool}）へ知らせ、置き場が使ってよい量を聞き、予算が求めたら
 * 返す。書くのは持ち主の描画器（描くスレッド）だけで、読むのは予算の同期の中。
 *
 * <p><b>分類</b>: CPU は画面の画素（{@link #CPU_SCREEN}）と保つ層のタイル・作業用の画素（{@link #CPU_RETAINED}。再生成できる）・復号した画像（{@link #CPU_IMAGES}。BX-396）。GPU は
 * 主の描画先（{@link #GPU_TARGET}）・作業用の層（{@link #GPU_WORK}。再生成できる。GPU が使い終えるのを待つ閉じた層は数えない）・保つ層
 * （{@link #GPU_RETAINED}。再生成できる）・字形のアトラス・画像のテクスチャ・CPU の画素を重ねるテクスチャ。</p>
 *
 * <p><b>1 フレーム</b>: 持ち主は描く前に {@link #takeReclaim} を見て、求めがあれば空きの作業用の層、保つ層の順に返し、置き場は
 * {@link #headroom} で上限を決め、予算に削られたら {@link #starve} で知らせ、描いた後に {@link #hold} で今のバイトを書く。</p>
 */
public final class ResourceAccount {
    public static final int CPU_SCREEN = 0, CPU_RETAINED = 1, CPU_IMAGES = 2, GPU_TARGET = 3, GPU_WORK = 4, GPU_RETAINED = 5, GPU_ATLAS = 6,
            GPU_IMAGES = 7, GPU_OVERLAY = 8, CATEGORIES = 9;
    static final String[] NAMES = {"cpu.screen", "cpu.retained", "cpu.images", "gpu.target", "gpu.work", "gpu.retained", "gpu.atlas", "gpu.images",
            "gpu.overlay"};
    static final int[] KIND = {ResourcePool.CPU, ResourcePool.CPU, ResourcePool.CPU, ResourcePool.GPU, ResourcePool.GPU, ResourcePool.GPU,
            ResourcePool.GPU, ResourcePool.GPU, ResourcePool.GPU};
    /** 再生成できる（予算が求めたら返す）分類。画像は、描いていないものだけを返す（描いているものは上限を超えても持つ）。 */
    private static final boolean[] RECLAIMABLE = {false, true, true, false, true, true, false, false, false};

    /** {@link #takeReclaim} の答え: 何もしない・低メモリの知らせ（再生成できる資源を全て返す）・使ってよい量を超えた（超えた分を返す）。 */
    public static final int NONE = 0, TRIM = 1, OVER = 2;

    private final ResourcePool pool;
    private final String name;
    /** ビューの描画器の勘定か（偽ならビューの間で分け合う資源の勘定。ビューの数に数えない）。 */
    final boolean view;
    /** ほかの勘定が削られたら、取り分まで返すか。 */
    final boolean yields;
    /** この勘定の持ち主も返せる、分け合う資源の勘定（{@link #alsoReturns}。無ければ null）。 */
    private ResourceAccount shared;
    // 予算の同期の中で読み書きする
    final long[] held = new long[CATEGORIES];
    final long[] own = new long[2], peak = new long[2];
    final boolean[] starving = new boolean[2];
    long seenTrims, allocations, reclaimedBytes;
    boolean closed;
    // 持ち主だけ
    private final boolean[] starvedNow = new boolean[2];
    private volatile Runnable waker = () -> { };

    ResourceAccount(ResourcePool pool, String name, boolean view, boolean yields) {
        this.pool = pool;
        this.name = name;
        this.view = view;
        this.yields = yields;
        this.seenTrims = pool.trims();
    }

    /** 上限の無い自分だけの予算の勘定（予算を渡されない描画器の既定）。 */
    public static ResourceAccount detached() {
        return ResourcePool.unlimited().open("view");
    }

    /** 分け合う資源の勘定 {@code shared}（同じ予算）が超えたときも、この勘定の持ち主に返すよう求める（作業用の層。BX-403）。 */
    public void alsoReturns(ResourceAccount shared) {
        synchronized (pool) {
            this.shared = shared == this || shared.pool != pool ? null : shared;
        }
    }

    public ResourcePool pool() { return pool; }

    public String name() { return name; }

    /** 分類 {@code cat} の今のバイトを書く（持ち主）。 */
    public void hold(int cat, long bytes) {
        pool.hold(this, cat, Math.max(0L, bytes));
    }

    /** 新しく確保した回数と、返したバイトを足す（持ち主）。 */
    public void count(long allocated, long reclaimed) {
        if (allocated != 0 || reclaimed != 0) pool.counted(this, allocated, reclaimed);
    }

    /**
     * 分類 {@code cat} の置き場が持ってよいバイト（{@code cat} の今の分を除いた自分の使用量を、予算が使ってよいとする量から引いたもの。0 以上。
     * 上限の無い予算なら {@link Long#MAX_VALUE} に近い大きな値）。
     */
    public long headroom(int cat) {
        int kind = KIND[cat];
        long allow = pool.allowance(this, kind);
        if (allow == ResourcePool.UNLIMITED) return ResourcePool.UNLIMITED;
        long rest;
        synchronized (pool) {
            rest = own[kind] - held[cat];
        }
        return Math.max(0L, allow - rest);
    }

    /** 分類 {@code cat} の置き場が、自分の上限には収まるのに予算に削られた（このフレーム。{@link #publish} で予算へ出す）。 */
    public void starve(int cat) {
        starvedNow[KIND[cat]] = true;
    }

    /** このフレームの削られた印を予算へ出して下ろす（持ち主。描いた後）。 */
    public void publish() {
        pool.starving(this, starvedNow[ResourcePool.CPU], starvedNow[ResourcePool.GPU]);
        starvedNow[ResourcePool.CPU] = starvedNow[ResourcePool.GPU] = false;
    }

    /** 返す求めがあるか（どのスレッドからも。読むだけ。{@code needsFrame} が見る）。 */
    public boolean pending() {
        synchronized (pool) {
            return pool.pending(this) || !closed && shared != null && pool.over(shared);
        }
    }

    /**
     * 返す求めを受け取る（持ち主。描く前か、描かないフレームの初め）: {@link #TRIM}・{@link #OVER}・{@link #NONE}。{@link #TRIM} を受け取ると
     * 知らせを見たことにする。
     */
    public int takeReclaim() {
        synchronized (pool) {
            if (closed) return NONE;
            long trims = pool.trims();
            if (seenTrims != trims) {
                seenTrims = trims;
                if (view || reclaimable() > 0) return TRIM; // ビューの描画器は、分け合う画像も手放す（BX-396。自分の勘定には無い）
            }
            return pool.over(this) || shared != null && pool.over(shared) ? OVER : NONE;
        }
    }

    /** 種類 {@code kind} の使用量が使ってよい量を超えているか（持ち主。返した後に見る）。 */
    public boolean over(int kind) {
        synchronized (pool) {
            return own[kind] > pool.allowance(this, kind);
        }
    }

    /** 予算が返すよう求めたときに持ち主を起こす口（窓の系の知らせ。どのスレッドからも呼ばれる）。 */
    public void onPending(Runnable r) {
        waker = r != null ? r : () -> { };
    }

    void wake() {
        waker.run();
    }

    /** 勘定を閉じる（使用量を 0 にして予算から外す。描画器を閉じた）。 */
    public void close() {
        pool.close(this);
    }

    public boolean closed() {
        synchronized (pool) {
            return closed;
        }
    }

    /** この勘定の使用量（ビュー 1 つ分）。 */
    public ResourcePool.Usage usage() {
        synchronized (pool) {
            return new ResourcePool.Usage(own[ResourcePool.CPU], own[ResourcePool.GPU], peak[ResourcePool.CPU], peak[ResourcePool.GPU], allocations,
                    reclaimedBytes, closed || !view ? 0 : 1, named(held));
        }
    }

    /** 分類 {@code cat} の今のバイト（試験）。 */
    public long held(int cat) {
        synchronized (pool) {
            return held[cat];
        }
    }

    long reclaimable() {
        return reclaimable(ResourcePool.CPU) + reclaimable(ResourcePool.GPU);
    }

    long reclaimable(int kind) {
        long n = 0;
        for (int c = 0; c < CATEGORIES; c++) if (RECLAIMABLE[c] && KIND[c] == kind) n += held[c];
        return n;
    }

    void resetPeaks() {
        peak[ResourcePool.CPU] = own[ResourcePool.CPU];
        peak[ResourcePool.GPU] = own[ResourcePool.GPU];
    }

    static Map<String, Long> named(long[] cats) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (int c = 0; c < CATEGORIES; c++) m.put(NAMES[c], cats[c]);
        return m;
    }
}
