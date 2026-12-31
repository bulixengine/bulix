package io.github.bulixengine.core.l2_document.dom.node_tree;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Set;
import org.junit.jupiter.api.Test;

/** 節の番号の空間（BX-198 で {@code DocumentArena} から木の形・タグ・Bloom の写しを除いたもの）。 */
class NodeIdsTest {

    @Test
    void allocateGrowsPastInitialCapacityAndKeepsOwners() {
        NodeIds a = new NodeIds(16);
        Object[] owners = new Object[1000];
        for (int i = 0; i < owners.length; i++) {
            owners[i] = new Object();
            assertEquals(i, a.allocate(owners[i]));
        }
        assertTrue(a.capacity() >= 1000);
        for (int i = 0; i < owners.length; i++) assertSame(owners[i], a.owner(i));
        assertEquals(1000, a.liveCount());
    }

    @Test
    void staticIdsAreNeverReusedButDynamicIdsAre() {
        NodeIds a = new NodeIds();
        Object s0 = new Object(), s1 = new Object(), s2 = new Object();
        int i0 = a.allocate(s0), i1 = a.allocate(s1), i2 = a.allocate(s2);
        a.sealStatic();
        assertEquals(3, a.staticCount());

        a.free(i1); // 静的: 番号は予約のまま
        assertFalse(a.isLive(i1));
        int d0 = a.allocate(new Object());
        assertEquals(3, d0, "静的な欠番は再利用されず、新しい番号は動的領域から");

        int gen = a.generation(d0);
        a.free(d0);
        assertEquals(gen + 1, a.generation(d0), "解放で世代が進む");
        int d1 = a.allocate(new Object());
        assertEquals(d0, d1, "動的な番号は再利用される");

        assertTrue(a.resume(i1, a.generation(i1), s1), "静的な節は同じ番号で戻れる");
        assertSame(s1, a.owner(i1));
        assertFalse(a.resume(i0, a.generation(i0), s0), "使用中の番号は取り戻せない");
        assertEquals(2, i2);
    }

    /** 番号を読んだ組み立てがある番号は、載せないフレームが確定するまで再利用に回らない（BX-386）。 */
    @Test
    void aNumberThatWasReadWaitsForAFrameWithoutIt() {
        NodeIds a = new NodeIds();
        Object n = new Object();
        int id = a.allocate(n), gen = a.generation(id);
        a.reading();
        a.committed(a.readings()); // id を載せたフレーム
        a.free(id);
        assertEquals(1, a.waitingCount());
        assertNotEquals(id, a.allocate(new Object()), "同じフレームの中では、ほかの節へ渡らない");
        assertTrue(a.resume(id, gen, n), "最後の持ち主は取り戻せる");
        assertEquals(0, a.waitingCount());

        a.free(id);
        a.reading();
        assertEquals(1, a.waitingCount(), "組んだだけでは、確定したフレームにまだ載っている");
        a.committed(a.readings());
        assertEquals(0, a.waitingCount());
        assertFalse(a.resume(id, gen, n), "再利用に回った番号は取り戻せない");
        assertEquals(id, a.allocate(new Object()));
    }

    /** 番号を組み立てが読む前に外したならすぐ返し、組んだだけで確定していないなら、組み直したら返す（BX-386）。 */
    @Test
    void aNumberNeverCommittedDoesNotWaitForACommit() {
        NodeIds a = new NodeIds();
        a.reading();
        a.committed(a.readings());
        int early = a.allocate(new Object());
        a.free(early);
        assertEquals(0, a.waitingCount(), "どの組み立ても読んでいない");
        int id = a.allocate(new Object());
        a.reading(); // 位置の問いのための組み立て（確定しない）
        a.free(id);
        assertEquals(1, a.waitingCount(), "組んだ箱がまだ読まれ得る");
        a.reading();
        assertEquals(0, a.waitingCount(), "確定しないビューでも、待つ番号は増え続けない");
    }

    /** 待つ列は、どの順で取り戻しても・返しても壊れない（数の合計を、素直な表と照らす）。 */
    @Test
    void theQueueKeepsTrackInAnyOrder() {
        java.util.Random rnd = new java.util.Random(11);
        NodeIds a = new NodeIds();
        java.util.List<int[]> live = new java.util.ArrayList<>(), gone = new java.util.ArrayList<>(); // 番号・世代
        int built = 0;
        java.util.Set<Integer> shown = new java.util.HashSet<>(), drawn = new java.util.HashSet<>(); // 組んだ箱と確定したフレームに載る番号
        for (int step = 0; step < 20_000; step++) {
            switch (rnd.nextInt(8)) {
                case 0, 1, 2 -> {
                    int id = a.allocate("n");
                    for (int[] l : live) assertNotEquals(l[0], id);
                    assertFalse(shown.contains(id) || drawn.contains(id), "載っている番号は渡さない");
                    live.add(new int[] {id, a.generation(id)});
                }
                case 3, 4 -> {
                    if (live.isEmpty()) continue;
                    int[] l = live.remove(rnd.nextInt(live.size()));
                    a.free(l[0]);
                    gone.add(l);
                }
                case 5 -> {
                    if (gone.isEmpty()) continue;
                    int[] g = gone.remove(rnd.nextInt(gone.size()));
                    boolean held = shown.contains(g[0]) && a.generation(g[0]) == g[1];
                    if (a.resume(g[0], g[1], "n")) live.add(g);
                    else assertFalse(held, "載っている番号は取り戻せる");
                }
                case 6 -> {
                    a.reading();
                    built = a.readings();
                    shown.clear();
                    for (int[] l : live) shown.add(l[0]);
                }
                default -> {
                    a.committed(built);
                    drawn.clear();
                    drawn.addAll(shown);
                }
            }
            assertEquals(live.size(), a.liveCount());
            assertTrue(a.waitingCount() <= shown.size() + drawn.size(), "待つ番号は、組んだ箱と確定したフレームに載るものだけ");
        }
    }

    @Test
    void restoreRebuildsExactIdsAndFreeList() {
        NodeIds a = new NodeIds();
        Object o2 = new Object(), o5 = new Object(), o0 = new Object();
        a.reset();
        a.restore(5, o5);
        a.restore(0, o0);
        a.restore(2, o2);
        a.finishRestore(3);
        assertSame(o5, a.owner(5));
        assertSame(o2, a.owner(2));
        assertEquals(3, a.liveCount());
        assertEquals(3, a.staticCount());
        // 静的領域の欠番（1）は予約、動的領域の欠番（3, 4）は空きリストの小さい順
        assertEquals(3, a.allocate("x"));
        assertEquals(4, a.allocate("y"));
        assertEquals(6, a.allocate("z"));
        assertFalse(a.resume(0, a.generation(0), o0), "使用中の静的な番号は取り戻せない");
        assertThrows(IllegalStateException.class, () -> a.restore(5, new Object()));
    }

    @Test
    void steadyStateAllocationAndFreeAreZeroGc() {
        NodeIds a = new NodeIds(4096);
        Object owner = new Object();
        a.sealStatic();
        cycle(a, owner); // ウォームアップ（JIT・空きリストの形を作る）
        cycle(a, owner);
        com.sun.management.ThreadMXBean mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long tid = Thread.currentThread().getId();
        long before = mx.getThreadAllocatedBytes(tid);
        for (int round = 0; round < 50; round++) cycle(a, owner);
        long allocated = mx.getThreadAllocatedBytes(tid) - before;
        assertTrue(allocated < 16_384, "20 万回の確保・解放で Java ヒープを " + allocated + " B 使った（0 に近いはず）");
        assertEquals(0, a.liveCount());
    }

    private static void cycle(NodeIds a, Object owner) {
        for (int i = 0; i < 4000; i++) a.allocate(owner);
        for (int i = 0; i < 4000; i++) a.free(i);
    }

    /**
     * 番号の空間は番号と世代だけを持つ。木の形（親・子・兄弟）・タグ・id・Bloom の写しを戻さない
     * （BX-198。木の形の正本は子の並び、セレクタの足切りは {@link SelectorIndex}）。
     */
    @Test
    void treeAndIdentityCopiesStayRemoved() {
        Set<String> forbidden = Set.of("parent", "firstchild", "lastchild", "prevsibling", "nextsibling",
                "appendchild", "relinkchildren", "detach", "bloom", "tagandtype", "idatom", "setidentity", "dirty",
                "subtreeend");
        for (var m : NodeIds.class.getDeclaredMethods()) {
            String name = m.getName().toLowerCase();
            for (String f : forbidden) assertFalse(name.contains(f), "番号の空間に写しの API が戻った: " + m);
        }
        for (var f : NodeIds.class.getDeclaredFields()) {
            String name = f.getName().toLowerCase();
            for (String bad : forbidden) assertFalse(name.contains(bad), "番号の空間に写しの列が戻った: " + f);
            assertFalse(f.getType().getName().contains("OffHeap"), "番号の空間はヒープの配列で持つ: " + f);
        }
    }

    @Test
    void freedIdsComeBackLiveForTheNewOwner() {
        NodeIds a = new NodeIds(16);
        Object o = new Object(), p = new Object();
        a.allocate(o);
        a.sealStatic();
        int d = a.allocate(o);
        a.free(d);
        assertNull(a.owner(d));
        int again = a.allocate(p);
        assertEquals(d, again, "動的領域の番号は再利用される");
        assertSame(p, a.owner(again));
        assertTrue(a.isLive(again));
    }
}
