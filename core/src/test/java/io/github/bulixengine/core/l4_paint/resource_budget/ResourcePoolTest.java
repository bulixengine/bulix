package io.github.bulixengine.core.l4_paint.resource_budget;

import static org.junit.jupiter.api.Assertions.*;

import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * BX-313J: 資源の予算（{@link ResourcePool}）と勘定（{@link ResourceAccount}）の配り方・返す求め・閉じた後。描画器を使わず値だけで見る
 * （描画器をつないだ形は {@code ResourceBudgetTest}、長時間は {@code ResourceSoak}）。
 */
class ResourcePoolTest {
    private static final long MB = 1L << 20;

    @Test
    void anUnlimitedPoolNeverCapsOrAsksForAnything() {
        ResourceAccount a = ResourceAccount.detached();
        a.hold(ResourceAccount.GPU_RETAINED, 900 * MB);
        assertEquals(ResourcePool.UNLIMITED, a.headroom(ResourceAccount.GPU_WORK));
        assertFalse(a.pending());
        assertEquals(ResourceAccount.NONE, a.takeReclaim());
    }

    /** 使ってよい量は上限からほかの勘定の使用量を引いたもの。置き場の空きは自分の別の分類も引く。合計と最大と分類が数わる。 */
    @Test
    void headroomIsTheLimitMinusOthersAndOwnOtherCategories() {
        ResourcePool pool = new ResourcePool(100 * MB, 200 * MB);
        ResourceAccount a = pool.open("a"), b = pool.open("b");
        a.hold(ResourceAccount.GPU_TARGET, 10 * MB);
        a.hold(ResourceAccount.GPU_RETAINED, 30 * MB);
        b.hold(ResourceAccount.GPU_WORK, 50 * MB);
        assertEquals(200 * MB - 50 * MB - 10 * MB, a.headroom(ResourceAccount.GPU_RETAINED), "a の保つ層は、b の 50 と自分の描画先の 10 を除いた量");
        assertEquals(200 * MB - 50 * MB - 40 * MB, a.headroom(ResourceAccount.GPU_WORK));
        assertEquals(100 * MB, a.headroom(ResourceAccount.CPU_RETAINED), "CPU は別の上限");
        ResourcePool.Usage u = pool.usage();
        assertEquals(90 * MB, u.gpuBytes());
        assertEquals(90 * MB, u.gpuPeak());
        assertEquals(2, u.views());
        assertEquals(30 * MB, u.categories().get("gpu.retained"));
        a.hold(ResourceAccount.GPU_RETAINED, 0);
        assertEquals(60 * MB, pool.usage().gpuBytes());
        assertEquals(90 * MB, pool.usage().gpuPeak(), "最大は残る");
    }

    /**
     * 先に取った面が予算を占めても、取り分（上限 ÷ 面の数）に届かずに削られた面がある間は、占めた面の使ってよい量が取り分まで下がり、超えた分を
     * 返すよう求められる（起こす口が呼ばれる）。削られた面が足りれば元に戻る。
     */
    @Test
    void aStarvedViewCapsTheOthersAtTheFairShare() {
        ResourcePool pool = new ResourcePool(100 * MB, 120 * MB);
        ResourceAccount a = pool.open("a"), b = pool.open("b");
        AtomicInteger woke = new AtomicInteger();
        a.onPending(woke::incrementAndGet);
        a.hold(ResourceAccount.GPU_RETAINED, 120 * MB); // a が全部を持つ
        assertFalse(a.pending());
        assertEquals(0, b.headroom(ResourceAccount.GPU_RETAINED), "b の空きは 0");
        b.starve(ResourceAccount.GPU_RETAINED);
        b.publish();
        assertEquals(60 * MB, a.headroom(ResourceAccount.GPU_RETAINED), "削られた面がある間、a は取り分まで");
        assertTrue(a.pending(), "a は取り分を超えて再生成できる資源を持つ");
        assertEquals(ResourceAccount.OVER, a.takeReclaim());
        a.hold(ResourceAccount.GPU_RETAINED, 60 * MB); // a が返した
        assertFalse(a.pending());
        assertEquals(60 * MB, b.headroom(ResourceAccount.GPU_RETAINED));
        b.hold(ResourceAccount.GPU_RETAINED, 60 * MB);
        b.publish(); // 削られなかった
        assertEquals(60 * MB, a.headroom(ResourceAccount.GPU_RETAINED), "取り分の制限が外れても、b の 60 を引いた量");
        assertEquals(120 * MB, pool.usage().gpuBytes());
        pool.limits(100 * MB, 60 * MB);
        assertTrue(woke.get() > 0, "上限を変えると持ち主を起こす");
        assertTrue(a.pending() && b.pending(), "どちらも縮めた上限を超えた");
    }

    /** 描くのに要る資源（描画先など）だけで超えても返す求めにならない（返せない物で描き続けさせない）。 */
    @Test
    void fixedResourcesAloneNeverMakeAViewPending() {
        ResourcePool pool = new ResourcePool(10 * MB, 10 * MB);
        ResourceAccount a = pool.open("a");
        a.hold(ResourceAccount.GPU_TARGET, 32 * MB);
        a.hold(ResourceAccount.CPU_SCREEN, 32 * MB);
        assertFalse(a.pending());
        assertEquals(ResourceAccount.NONE, a.takeReclaim());
        assertEquals(0, a.headroom(ResourceAccount.GPU_WORK));
        a.hold(ResourceAccount.GPU_WORK, MB);
        assertTrue(a.pending());
    }

    /**
     * 低メモリの知らせは、ビューの描画器の全てに 1 度だけ {@code TRIM} を渡す（自分の勘定に返せる物が無くても、ビューの間で分け合うテクスチャを
     * 閉じる。BX-396）。分け合う資源の勘定は、持っているときだけ。
     */
    @Test
    void trimIsDeliveredOncePerAccount() {
        ResourcePool pool = new ResourcePool(ResourcePool.UNLIMITED, ResourcePool.UNLIMITED);
        ResourceAccount a = pool.open("a"), b = pool.open("b"), empty = pool.openShared("textures"), images = pool.openShared("images");
        a.hold(ResourceAccount.CPU_RETAINED, MB);
        b.hold(ResourceAccount.CPU_SCREEN, MB);
        images.hold(ResourceAccount.CPU_IMAGES, MB);
        pool.trim();
        for (ResourceAccount r : new ResourceAccount[]{a, b, images}) {
            assertTrue(r.pending());
            assertEquals(ResourceAccount.TRIM, r.takeReclaim());
            assertFalse(r.pending());
            assertEquals(ResourceAccount.NONE, r.takeReclaim());
        }
        assertFalse(empty.pending());
        assertEquals(ResourceAccount.NONE, empty.takeReclaim());
        assertEquals(2, pool.usage().views(), "分け合う資源の勘定はビューに数えない");
        a.count(0, MB);
        assertEquals(MB, pool.usage().reclaimedBytes());
    }

    /** 閉じた勘定は使用量を 0 にして外れ、後から書いても数えない。累計は予算に残る。 */
    @Test
    void closingAnAccountLeavesNothingBehind() {
        ResourcePool pool = new ResourcePool(100 * MB, 100 * MB);
        ResourceAccount a = pool.open("a");
        a.hold(ResourceAccount.GPU_RETAINED, 40 * MB);
        a.hold(ResourceAccount.CPU_RETAINED, 20 * MB);
        a.count(3, 0);
        a.close();
        a.hold(ResourceAccount.GPU_RETAINED, 40 * MB);
        ResourcePool.Usage u = pool.usage();
        assertEquals(0, u.gpuBytes());
        assertEquals(0, u.cpuBytes());
        assertEquals(0, u.views());
        assertEquals(3, u.allocations());
        assertFalse(a.pending());
    }
}
