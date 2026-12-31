package io.github.bulixengine.core.l1_base.primitives;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 貸した中身の決まり（BX-382）: 持ち主が終わると券から中身が外れ、券を手放せば持ち主に触らなくても中身が回収できる。 */
class LeasesTest {

    @Test
    void theContentIsThereUntilTheOwnerEnds() {
        Leases owner = new Leases("場面は終わった");
        Object content = new Object();
        Lease<Object> lease = owner.lend(content);
        assertSame(content, lease.get());
        assertSame(content, lease.orNull());
        assertFalse(lease.isClosed());
        assertTrue(owner.holds(lease));

        owner.close();
        owner.close();
        assertTrue(owner.isClosed());
        assertTrue(lease.isClosed());
        assertNull(lease.orNull());
        assertFalse(owner.holds(lease));
        assertEquals("場面は終わった", assertThrows(IllegalStateException.class, lease::get).getMessage());
        assertEquals("場面は終わった", assertThrows(IllegalStateException.class, () -> owner.lend(content)).getMessage());
    }

    @Test
    void anotherOwnersLeaseIsNotMine() {
        Leases a = new Leases("a"), b = new Leases("b");
        Lease<String> lease = a.lend("x");
        assertFalse(b.holds(lease));
        assertFalse(b.holds(null));
        b.close();
        assertEquals("x", lease.get(), "ほかの持ち主の終わりは関わらない");
    }

    /** 券の中身は、持ち主の終わりの後は券から届かない（券を持ち続けても回収できる）。 */
    @Test
    void anEndedOwnerLeavesNothingInTheLease() throws InterruptedException {
        Leases owner = new Leases("終わった");
        Lease<byte[]> lease = owner.lend(new byte[1024]);
        WeakReference<byte[]> content = new WeakReference<>(lease.get());
        owner.close();
        assertCollected(content);
        assertTrue(lease.isClosed());
    }

    /** 券を手放せば、持ち主に触らなくても中身は消える（弱い鍵の表は、次に触るまで古い値を手放さない）。中身が自分の券へ届いていてもよい。 */
    @Test
    void aDroppedLeaseFreesItsContentWithoutTouchingTheOwner() throws InterruptedException {
        Leases owner = new Leases("終わった");
        List<Object> content = new ArrayList<>();
        content.add(owner.lend(content));
        WeakReference<Object> dropped = new WeakReference<>(content);
        content = null;
        assertCollected(dropped);
        assertFalse(owner.isClosed());
    }

    /** 控えは手放された券を除くので、貸し続けても増え続けない。残っている券は全て切れる。 */
    @Test
    void theOwnerForgetsDroppedLeasesAndStillEndsTheRest() throws Exception {
        Leases owner = new Leases("終わった");
        List<Lease<Integer>> kept = new ArrayList<>();
        for (int i = 0; i < 10_000; i++) {
            Lease<Integer> lease = owner.lend(i);
            if (i % 1_000 == 0) kept.add(lease);
        }
        assertCollected(new WeakReference<>(owner.lend(-1))); // ここまでに手放した券は回収できる
        var lent = Leases.class.getDeclaredField("lent");
        lent.setAccessible(true);
        int later = 0;
        while (((List<?>) lent.get(owner)).size() > later + kept.size() && later < 20_000) {
            owner.lend(later);
            later++;
        }
        assertTrue(((List<?>) lent.get(owner)).size() <= later + kept.size(), "控えに残った数: " + ((List<?>) lent.get(owner)).size() + "（後から貸した数 " + later + "）");
        for (int i = 0; i < kept.size(); i++) assertEquals(i * 1_000, kept.get(i).get());
        owner.close();
        for (Lease<Integer> lease : kept) assertTrue(lease.isClosed());
    }

    private static void assertCollected(WeakReference<?> ref) throws InterruptedException {
        for (int i = 0; i < 40 && ref.get() != null; i++) {
            System.gc();
            Thread.sleep(25);
        }
        assertNull(ref.get(), "中身が残った");
    }
}
