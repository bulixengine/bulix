package io.github.bulixengine.core.l1_base.scene3d.geometry;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.management.ThreadMXBean;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Raycaster3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import java.lang.management.ManagementFactory;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** BX-213I: 書き換えられる形の置き場（区間の使い回し・読んでいる表の中身を守る・確保が頂点の数に依らない）。 */
class GeometryPoolTest {

    @Test
    void rangesNeverOverlapAndMergeBackIntoOne() {
        for (int seed = 1; seed <= 20; seed++) {
            Random r = new Random(seed);
            FreeRanges ranges = new FreeRanges(8192);
            List<int[]> taken = new ArrayList<>();
            boolean[] used = new boolean[8192];
            for (int step = 0; step < 500; step++) {
                if (taken.isEmpty() || r.nextInt(5) > 1) {
                    int n = 1 + r.nextInt(700), at = ranges.take(n);
                    if (at < 0) continue;
                    for (int i = at; i < at + n; i++) {
                        assertFalse(used[i], "重なり " + i);
                        used[i] = true;
                    }
                    taken.add(new int[] {at, n});
                } else {
                    give(ranges, taken.remove(r.nextInt(taken.size())), used);
                }
            }
            while (!taken.isEmpty()) give(ranges, taken.remove(r.nextInt(taken.size())), used);
            assertEquals(0, ranges.used());
            assertEquals(0, ranges.take(8192), "空きが 1 つに戻る");
            assertEquals(-1, ranges.take(1));
        }
        FreeRanges ranges = new FreeRanges(256);
        ranges.take(64);
        assertThrows(IllegalArgumentException.class, () -> ranges.give(64, 64), "取っていない区間");
    }

    private static void give(FreeRanges ranges, int[] t, boolean[] used) {
        ranges.give(t[0], t[1]);
        Arrays.fill(used, t[0], t[0] + t[1], false);
    }

    /** 全ての頂点の x が {@code value} の、頂点 {@code n} 個の形。 */
    private static MeshSource filled(int n, float value) {
        float[] p = new float[n * 3], normal = new float[n * 3];
        Arrays.fill(p, value);
        return new MeshSource(p, normal, null, null, 4, null, null, n, n / 3 * 3);
    }

    private static void assertFilled(MeshHandle h, int n, float value, String what) {
        assertEquals(n, h.vertexCount(), what);
        for (int i = 0; i < n; i++) if (h.vertices().data().getFloat(h.vertexAt(i)) != value) fail(what + ": 頂点 " + i + " が書き換わった");
        for (int i = 0; i < h.indexCount(); i++) if (h.index(i) != i) fail(what + ": 添字 " + i + " が書き換わった");
    }

    /** 乱数の追加・書き換え・破棄・公開・固定を重ね、今の形と、固定した表の形が、いつも書いたとおりの中身を持つ。 */
    @Test
    void liveShapesAndPinnedTablesKeepTheirContents() {
        for (int seed = 1; seed <= 8; seed++) {
            Random r = new Random(seed);
            GeometryPool pool = new GeometryPool();
            Map<Integer, float[]> model = new HashMap<>(); // 番号 → 頂点の数・値
            record Pinned(MeshBuffers table, Map<Integer, float[]> model) { }
            List<Pinned> pinned = new ArrayList<>();
            List<Integer> ids = new ArrayList<>();
            float next = 1;
            long most = 0, live = 0;
            for (int step = 0; step < 600; step++) {
                int n = r.nextInt(20) == 0 ? 0 : 3 + r.nextInt(r.nextInt(10) == 0 ? 6000 : 400);
                int op = r.nextInt(10);
                if (ids.size() < 5 || op == 0 && ids.size() < 100) {
                    int id = pool.register(filled(n, next)).meshId();
                    assertFalse(ids.contains(id));
                    ids.add(id);
                    model.put(id, new float[] {n, next++});
                } else if (op == 1) {
                    int id = ids.remove(r.nextInt(ids.size()));
                    pool.dispose(id);
                    model.remove(id);
                    assertNull(pool.meshOrNull(id));
                } else if (op < 8) {
                    int id = ids.get(r.nextInt(ids.size()));
                    pool.replace(id, filled(n, next));
                    model.put(id, new float[] {n, next++});
                }
                if (r.nextInt(3) == 0) {
                    MeshBuffers t = pool.buffers();
                    assertSame(t, pool.buffers());
                    if (pinned.size() < 3 && r.nextInt(4) == 0) {
                        assertTrue(t.pin());
                        pinned.add(new Pinned(t, Map.copyOf(model)));
                    }
                }
                if (!pinned.isEmpty() && r.nextInt(12) == 0) pinned.remove(r.nextInt(pinned.size())).table.unpin();
                if (step % 20 == 0) {
                    String at = "seed " + seed + " step " + step;
                    for (var e : model.entrySet()) check(pool.meshOrNull(e.getKey()), e.getValue(), at);
                    for (Pinned p : pinned) for (var e : p.model.entrySet()) check(p.table.mesh(e.getKey()), e.getValue(), at + " 固定した表");
                }
                live = Math.max(live, model.values().stream().mapToLong(v -> (long) v[0]).sum());
                most = Math.max(most, pool.reservedBytes());
            }
            assertTrue(most < 10 * live * 48 + (1 << 20), "置き場が育ち続けない: " + most + " / 使う頂点 " + live);
        }
    }

    /** 置き場のメモリが無くて失敗しても、形の表・番号・区間・前の中身は変わらない（足すときも、差し替えるときも。BX-382）。 */
    @Test
    void aFailedRegistrationOrReplacementChangesNothing() {
        int[] left = {Integer.MAX_VALUE};
        GeometryPool pool = new GeometryPool(() -> { }, bytes -> {
            if (left[0]-- <= 0) throw new OutOfMemoryError("試験");
            return ByteBuffer.allocateDirect(bytes);
        });
        int kept = pool.register(filled(300, 1)).meshId();
        long reserved = pool.reservedBytes();
        int big = 50_000;
        float[] p = new float[big * 3];
        MeshSource skinned = new MeshSource(p, p, null, null, 4, null, null, big, big / 3 * 3, new float[big * 4], new float[big * 4]);
        for (int pages = 0; pages < 3; pages++) { // 頂点・添字・骨のページを作る所で順に失敗させる
            String at = "ページ " + pages + " 枚の後";
            left[0] = pages;
            assertThrows(OutOfMemoryError.class, () -> pool.register(skinned), at);
            left[0] = pages;
            assertThrows(OutOfMemoryError.class, () -> pool.replace(kept, skinned), at);
            assertEquals(reserved, pool.reservedBytes(), at);
            assertNull(pool.meshOrNull(kept + 1), at);
            assertFilled(pool.meshOrNull(kept), 300, 1, at);
        }
        left[0] = Integer.MAX_VALUE;
        assertEquals(kept + 1, pool.register(filled(30, 2)).meshId(), "失敗した分の番号は減らない");
        assertEquals(reserved, pool.reservedBytes(), "失敗した分の区間も使える");
        assertEquals(big, pool.replace(kept, skinned).vertexCount());
    }

    private static void check(MeshHandle h, float[] m, String what) {
        if (m[0] == 0) assertTrue(h.isEmpty(), what);
        else assertFilled(h, (int) m[0], m[1], what);
    }

    /** 期限の切れた表は読めない（最新の表の中身を、前の写しの姿勢・境界箱と組にして読ませない。BX-213 §3.1）。 */
    @Test
    void anExpiredTableCannotBeRead() {
        GeometryPool pool = new GeometryPool();
        int id = pool.register(filled(30, 1)).meshId();
        MeshBuffers first = pool.buffers();
        pool.replace(id, filled(30, 2));
        MeshBuffers second = pool.buffers();
        assertTrue(first.pin(), "1 つ前の表はまだ読める");
        pool.replace(id, filled(30, 3));
        MeshBuffers third = pool.buffers();
        assertFilled(first.mesh(id), 30, 1, "読んでいる間は残る");
        first.unpin();
        pool.replace(id, filled(30, 4));
        MeshBuffers fourth = pool.buffers();
        assertFalse(first.pin());
        assertFalse(second.pin());
        assertTrue(third.pin());
        third.unpin();
        assertTrue(fourth.pin());
        fourth.unpin();
    }

    /** 読み手が全ての表を読んでいる間に増えた置き場は、読み終えて書き換えが続けば元の大きさへ戻る（空になったページを残さない）。 */
    @Test
    void theStoreShrinksAfterASlowReader() {
        GeometryPool pool = new GeometryPool();
        int id = pool.register(filled(300, 0)).meshId();
        List<MeshBuffers> slow = new ArrayList<>();
        for (int i = 1; i <= 2000; i++) {
            MeshBuffers t = pool.buffers();
            assertTrue(t.pin());
            slow.add(t);
            pool.replace(id, filled(300, i));
        }
        long grown = pool.reservedBytes();
        assertFilled(slow.get(7).mesh(id), 300, 7, "読んでいる間は残る");
        for (MeshBuffers t : slow) t.unpin();
        for (int i = 0; i < 3; i++) {
            pool.replace(id, filled(300, i));
            pool.buffers();
        }
        assertTrue(grown > 8 << 20 && pool.reservedBytes() < 2 << 20, "置き場: " + grown + " → " + pool.reservedBytes());
    }

    /** 遅い読み手が 1 つの表を読み続けても、その後の表の中身は使い回す（置き場は育たず、読んでいる表の中身は残る）。 */
    @Test
    void theStoreStaysSmallBehindASlowReader() {
        GeometryPool pool = new GeometryPool();
        int id = pool.register(filled(300, 0)).meshId(), gone = pool.register(filled(600, -1)).meshId();
        MeshBuffers slow = pool.buffers();
        assertTrue(slow.pin());
        pool.dispose(gone);
        for (int i = 1; i <= 2000; i++) {
            pool.replace(id, filled(300, i));
            if (i == 5) assertEquals(gone, pool.register(filled(600, -2)).meshId(), "番号は使い回す");
            pool.buffers();
        }
        assertFilled(slow.mesh(id), 300, 0, "読んでいる間は残る");
        assertFilled(slow.mesh(gone), 600, -1, "番号を使い回しても、読んでいる表の中身は残る");
        long during = pool.reservedBytes();
        slow.unpin();
        for (int i = 0; i < 3; i++) {
            pool.replace(id, filled(300, i));
            pool.buffers();
        }
        assertTrue(during < 1 << 20 && pool.reservedBytes() <= during, "置き場: " + during + " → " + pool.reservedBytes());
    }

    /** 書き手が同じ形を書き換え続ける間、別のスレッドの読み手は、1 つの書き換えの中身だけを見る（混ざらない）。 */
    @Test
    void aReaderOnAnotherThreadNeverSeesAMixedShape() throws Exception {
        GeometryPool pool = new GeometryPool();
        int id = pool.register(filled(300, 0)).meshId();
        AtomicReference<MeshBuffers> published = new AtomicReference<>(pool.buffers());
        AtomicBoolean done = new AtomicBoolean();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread reader = new Thread(() -> {
            try {
                while (!done.get()) {
                    MeshBuffers t = published.get();
                    if (!t.pin()) continue; // 書き手が 2 つ以上先へ進んだ: 新しい表を読み直す
                    try {
                        MeshHandle h = t.mesh(id);
                        assertFilled(h, h.vertexCount(), h.vertices().data().getFloat(h.vertexAt(0)), "読み手");
                    } finally {
                        t.unpin();
                    }
                }
            } catch (Throwable e) {
                failure.set(e);
            }
        });
        reader.start();
        for (int i = 1; i <= 20000 && failure.get() == null; i++) {
            pool.replace(id, filled(150 + i % 5 * 30, i));
            published.set(pool.buffers());
        }
        done.set(true);
        reader.join();
        if (failure.get() != null) throw new AssertionError(failure.get());
        for (int i = 0; i < 3; i++) { // 読み手が止まっていた間に増えた分は、次の書き換えで返る
            pool.replace(id, filled(300, i));
            pool.buffers();
        }
        assertTrue(pool.reservedBytes() < 2 << 20, "置き場: " + pool.reservedBytes());
    }

    @Test
    void rewritingAShapeAllocatesTheSameForAnySize() {
        long small = bytesPerRewrite(300), large = bytesPerRewrite(24000);
        System.out.println("SCENE3D rewrite: [" + small + ", " + large + "] B (300, 24000 vertices)");
        assertTrue(large < 4096 && Math.abs(large - small) < 256, "300 頂点 " + small + " B / 24,000 頂点 " + large + " B");
    }

    private static long bytesPerRewrite(int vertices) {
        Scene3DWorld w = new Scene3DWorld();
        MeshSource source = new MeshSource(filled(vertices, 1).position(), null, null, null, 4, null, null, vertices, vertices);
        int id = w.geometry().register(source).meshId();
        w.arena().setMesh(w.arena().allocateNode(), id);
        ThreadMXBean bean = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long reserved = 0, start = 0;
        for (int i = 0; i < 60; i++) {
            if (i == 20) {
                reserved = w.geometry().reservedBytes();
                start = bean.getCurrentThreadAllocatedBytes();
            }
            source.position()[0] = i;
            w.geometry().replace(id, source);
            w.snapshot();
        }
        long bytes = (bean.getCurrentThreadAllocatedBytes() - start) / 40;
        assertEquals(reserved, w.geometry().reservedBytes(), "ページを増やさない");
        return bytes;
    }

    @Test
    void aRewrittenShapeMovesItsBoundsAndHits() {
        Scene3DWorld w = new Scene3DWorld();
        int id = w.geometry().createBox(1, 1, 1).meshId(), n = w.arena().allocateNode();
        w.arena().setMesh(n, id);
        Raycaster3D ray = new Raycaster3D();
        Raycaster3D.Hit hit = new Raycaster3D.Hit();
        Scene3DSnapshot before = w.snapshot();
        assertFalse(ray.cast(before, 2, 0, 5, 0, 0, -1, Float.POSITIVE_INFINITY, hit));
        w.geometry().replace(id, MeshShapes.box(6, 1, 1));
        Scene3DSnapshot after = w.snapshot();
        assertNotSame(before, after);
        assertEquals(3f, after.bound(n, 3));
        assertTrue(ray.cast(after, 2, 0, 5, 0, 0, -1, Float.POSITIVE_INFINITY, hit));
        w.geometry().replace(id, filled(0, 0));
        assertEquals(0, w.snapshot().count(), "空の形は描かない");
        w.geometry().replace(id, MeshShapes.box(1, 1, 1));
        assertEquals(1, w.snapshot().count());
        w.disposeGeometry(id);
        assertEquals(0, w.snapshot().count());
        assertEquals(id, w.geometry().createCube(1).meshId(), "番号は使い回す");
        assertEquals(0, w.snapshot().count(), "前の形を使っていた物は、同じ番号の新しい形を使わない");
    }

    @Test
    void badSourcesAreRejectedBeforeAnythingChanges() {
        GeometryPool pool = new GeometryPool();
        MeshHandle h = pool.createCube(1);
        MeshSource good = filled(3, 1);
        List<MeshSource> bad = List.of(
                new MeshSource(good.position(), null, null, null, 4, null, new int[] {0, 1, 3}, 3, 3),
                new MeshSource(good.position(), null, null, null, 4, null, new int[] {0, 1}, 3, 3),
                new MeshSource(good.position(), null, null, null, 4, null, null, 3, 2),
                new MeshSource(good.position(), null, null, null, 4, null, null, 4, 3),
                new MeshSource(good.position(), null, new float[5], null, 4, null, null, 3, 3),
                new MeshSource(new float[] {0, 0, 0, 0, Float.POSITIVE_INFINITY, 0, 0, 0, 0}, null, null, null, 4, null, null, 3, 3),
                new MeshSource(good.position(), null, null, new float[] {0, 0, Float.NaN, 0, 0, 0, 0, 0, 0}, 3, null, null, 3, 3));
        for (MeshSource s : bad) {
            assertThrows(IllegalArgumentException.class, () -> pool.replace(h.meshId(), s));
            assertThrows(IllegalArgumentException.class, () -> pool.register(s));
        }
        assertSame(h, pool.meshOrNull(h.meshId()));
        assertNull(pool.meshOrNull(h.meshId() + 1));
    }

    @Test
    void colorsAndLightAreStoredInBytes() {
        GeometryPool pool = new GeometryPool();
        MeshHandle h = pool.register(new MeshSource(new float[9], new float[9], null, new float[] {0, 0.5f, 1, 2, -1, 0, 1, 1, 1}, 3,
                new float[] {0.2f, 0.4f, 1, 0, 0, 1}, null, 3, 3));
        int at = h.vertexAt(0) + MeshHandle.COLOR_AT;
        int[] got = new int[6];
        for (int i = 0; i < 6; i++) got[i] = h.vertices().data().get(at + i) & 0xFF;
        assertArrayEquals(new int[] {0, 128, 255, 255, 51, 102}, got);
        assertEquals(255, h.vertices().data().get(h.vertexAt(1) + MeshHandle.COLOR_AT) & 0xFF, "範囲の外は端へ");
        MeshHandle plain = pool.createCube(1);
        assertEquals(-1, plain.vertices().data().getInt(plain.vertexAt(5) + MeshHandle.COLOR_AT), "既定は白");
        assertEquals(0xFF, plain.vertices().data().get(plain.vertexAt(5) + MeshHandle.LIGHT_AT) & 0xFF, "既定は空の光だけ");
        assertEquals(0, plain.vertices().data().get(plain.vertexAt(5) + MeshHandle.LIGHT_AT + 1));
    }
}
