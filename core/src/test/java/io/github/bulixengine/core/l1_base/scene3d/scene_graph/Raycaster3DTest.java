package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.extension.scene3d.Box3;
import io.github.bulixengine.extension.scene3d.Matrix4;
import io.github.bulixengine.extension.scene3d.Ray;
import io.github.bulixengine.extension.scene3d.Vector3;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/** X3-3: レイキャスト（BVH で絞り、三角形で厳密に判定）。BVH の結果は全ノードを 1 つずつ試した結果と一致しなければならない。 */
class Raycaster3DTest {
    private static int addCube(Scene3DWorld w, MeshHandle cube, float x, float y, float z, int tag) {
        Scene3DArena a = w.arena();
        int n = a.allocateNode();
        a.setMesh(n, cube.meshId());
        a.setPosition(n, x, y, z);
        a.setEntityTag(n, tag);
        return n;
    }

    @Test
    void hitsTheNearestCubeAndReportsPointAndTag() {
        Scene3DWorld w = new Scene3DWorld();
        MeshHandle cube = w.geometry().createCube(2f); // ±1
        addCube(w, cube, 0, 0, 0, 7);
        addCube(w, cube, 0, 0, -5, 9);
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit();
        assertTrue(rc.cast(w.snapshot(), 0, 0, 10, 0, 0, -1, Float.POSITIVE_INFINITY, h));
        assertEquals(7, h.entityTag);
        assertEquals(9f, h.t, 1e-4f, "手前の立方体の +Z 面（z=1）まで 9");
        assertEquals(1f, h.z, 1e-4f);
        assertFalse(rc.cast(w.snapshot(), 3f, 0, 10, 0, 0, -1, Float.POSITIVE_INFINITY, h), "横に外れる");
        assertFalse(h.hit());
        assertFalse(rc.cast(w.snapshot(), 0, 0, 10, 0, 0, -1, 5f, h), "tMax より遠い");
    }

    @Test
    void honoursRotationScaleAndTranslation() {
        Scene3DWorld w = new Scene3DWorld();
        MeshHandle cube = w.geometry().createCube(1f); // ±0.5
        int n = addCube(w, cube, 10, 0, 0, 1);
        w.arena().setScale(n, 4f, 2f, 2f); // x 方向に ±2
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit();
        assertTrue(rc.cast(w.snapshot(), 0, 0, 0, 1, 0, 0, 100f, h));
        assertEquals(8f, h.t, 1e-4f, "x=10-2 の面");
        // z 軸まわりに 90° 回すと、x の幅 ±2 が y の幅になり、x 方向の幅は ±1 になる
        w.arena().setRotationEulerRadians(n, 0, 0, (float) (Math.PI / 2));
        assertTrue(rc.cast(w.snapshot(), 0, 0, 0, 1, 0, 0, 100f, h));
        assertEquals(9f, h.t, 1e-3f);
        assertTrue(rc.cast(w.snapshot(), 10, 1.5f, 5, 0, 0, -1, 100f, h), "y 方向に伸びた分には当たる");
        assertFalse(rc.cast(w.snapshot(), 10, 3f, 5, 0, 0, -1, 100f, h));
    }

    @Test
    void invisibleNodesAreSkipped() {
        Scene3DWorld w = new Scene3DWorld();
        MeshHandle cube = w.geometry().createCube(2f);
        int front = addCube(w, cube, 0, 0, 0, 1);
        addCube(w, cube, 0, 0, -5, 2);
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit();
        w.arena().setVisible(front, false);
        assertTrue(rc.cast(w.snapshot(), 0, 0, 10, 0, 0, -1, 100f, h));
        assertEquals(2, h.entityTag);
    }

    @Test
    void pickScreenUnprojectsThroughTheCamera() {
        Scene3DWorld w = new Scene3DWorld();
        ViewportState wView = TestScenes.of(w);
        addCube(w, w.geometry().createCube(2f), 0, 0, 0, 5);
        wView.camera().lookAt(0, 0, 8, 0, 0, 0, 0, 1, 0);
        wView.camera().setPerspective((float) Math.toRadians(60), 800f / 600f, 0.1f, 100f);
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit();
        assertTrue(rc.pickScreen(wView.snapshot(), 400, 300, 800, 600, h), "画面の中心");
        assertEquals(5, h.entityTag);
        assertEquals(6.9f, h.t, 1e-2f); // レイの始点は近クリップ面（z=7.9）なので、面 z=1 まで 6.9
        assertEquals(1f, h.z, 1e-3f);
        assertFalse(rc.pickScreen(wView.snapshot(), 5, 5, 800, 600, h), "隅は何も無い");
    }

    @Test
    void bvhMatchesTestingEveryNodeAlone() {
        Random r = new Random(42);
        Scene3DWorld w = new Scene3DWorld();
        MeshHandle cube = w.geometry().createCube(1f);
        int count = 80;
        int[] nodes = new int[count];
        for (int i = 0; i < count; i++) {
            nodes[i] = addCube(w, cube, r.nextFloat() * 20 - 10, r.nextFloat() * 20 - 10, r.nextFloat() * 20 - 10, i);
            w.arena().setScale(nodes[i], 0.5f + r.nextFloat() * 2, 0.5f + r.nextFloat() * 2, 0.5f + r.nextFloat() * 2);
            w.arena().setRotationEulerRadians(nodes[i], r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6);
        }
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit(), one = new Raycaster3D.Hit();
        int hits = 0;
        for (int ray = 0; ray < 150; ray++) {
            float ox = r.nextFloat() * 30 - 15, oy = r.nextFloat() * 30 - 15, oz = r.nextFloat() * 30 - 15;
            float dx = r.nextFloat() - 0.5f, dy = r.nextFloat() - 0.5f, dz = r.nextFloat() - 0.5f;
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            dx /= len; dy /= len; dz /= len;
            boolean got = rc.cast(w.snapshot(), ox, oy, oz, dx, dy, dz, Float.POSITIVE_INFINITY, h);
            float bestT = Float.POSITIVE_INFINITY;
            int bestNode = -1;
            for (int i = 0; i < count; i++) {
                for (int k = 0; k < count; k++) w.arena().setVisible(nodes[k], k == i);
                if (rc.cast(w.snapshot(), ox, oy, oz, dx, dy, dz, Float.POSITIVE_INFINITY, one) && one.t < bestT) {
                    bestT = one.t;
                    bestNode = one.node;
                }
            }
            for (int k = 0; k < count; k++) w.arena().setVisible(nodes[k], true);
            assertEquals(bestNode >= 0, got, "ray " + ray);
            if (got) {
                hits++;
                assertEquals(bestNode, h.node, "ray " + ray);
                assertEquals(bestT, h.t, 1e-3f);
            }
        }
        assertTrue(hits > 10, "試験が当たりを含む: " + hits);
    }

    @Test
    void theTreeIsTouchedOnlyWhenTransformsChange() {
        Scene3DWorld w = new Scene3DWorld();
        MeshHandle cube = w.geometry().createCube(1f);
        int n = addCube(w, cube, 0, 0, 0, 1);
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit();
        rc.cast(w.snapshot(), 0, 0, 5, 0, 0, -1, 100f, h);
        int before = rc.rebuilds();
        for (int i = 0; i < 20; i++) rc.cast(w.snapshot(), 0, 0, 5, 0, 0, -1, 100f, h);
        assertEquals(before, rc.rebuilds(), "動かさない間は作り直さない");
        w.arena().setPosition(n, 5, 0, 0);
        assertFalse(rc.cast(w.snapshot(), 0, 0, 5, 0, 0, -1, 100f, h), "動いたので外れる");
        assertEquals(before, rc.rebuilds(), "動いただけなら木は作り直さず、");
        assertEquals(1, rc.refits(), "箱だけを直す");
        assertTrue(rc.cast(w.snapshot(), 5, 0, 5, 0, 0, -1, 100f, h));
    }

    /** 1 辺 1 の立方体への、レイの最も近い当たり（三角形も木も使わず、物の座標へ戻したレイと箱の交わりで解く）。当たらなければ無限大。 */
    private static double distance(Matrix4 world, Vector3 from, Vector3 dir) {
        Matrix4 back = world.copy().invert();
        Vector3 a = from.copy().applyMatrix4(back), b = from.copy().add(dir).applyMatrix4(back);
        Vector3 at = new Ray(a, b.sub(a)).intersectBox(new Box3(new Vector3(-0.5, -0.5, -0.5), new Vector3(0.5, 0.5, 0.5)), new Vector3());
        return at == null ? Double.POSITIVE_INFINITY : at.applyMatrix4(world).distanceTo(from);
    }

    private static Matrix4 matrix(Scene3DWorld w, int node) {
        w.solve();
        Matrix4 m = new Matrix4();
        for (int i = 0; i < 16; i++) m.set(i % 4, i / 4, w.arena().worldMat().get(node * Scene3DArena.MAT_STRIDE + i));
        return m;
    }

    /** 1 つ・全部を動かす、足す、消す、隠す、別の形に替えるを混ぜても、使い続けた木の答えが、全部の物を 1 つずつ解いた答えと同じ。 */
    @Test
    void aTreeKeptAcrossChangesMatchesTestingEveryBox() {
        Random r = new Random(11);
        Scene3DWorld w = new Scene3DWorld();
        MeshHandle cube = w.geometry().createCube(1f);
        List<Integer> nodes = new ArrayList<>(), hidden = new ArrayList<>();
        for (int i = 0; i < 300; i++) nodes.add(addCube(w, cube, r.nextFloat() * 30 - 15, r.nextFloat() * 30 - 15, r.nextFloat() * 30 - 15, i));
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit();
        int hits = 0;
        for (int step = 0; step < 120; step++) {
            int pick = nodes.get(r.nextInt(nodes.size()));
            switch (step % 6) {
                case 0, 1 -> w.arena().setPosition(pick, r.nextFloat() * 40 - 20, r.nextFloat() * 40 - 20, r.nextFloat() * 40 - 20);
                case 2 -> {
                    for (int n : nodes) w.arena().setRotationEulerRadians(n, r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6);
                }
                case 3 -> nodes.add(addCube(w, cube, r.nextFloat() * 30 - 15, r.nextFloat() * 30 - 15, r.nextFloat() * 30 - 15, step));
                case 4 -> {
                    w.arena().freeNode(pick);
                    nodes.remove((Integer) pick);
                    hidden.remove((Integer) pick);
                }
                default -> {
                    boolean show = hidden.remove((Integer) pick);
                    if (!show) hidden.add(pick);
                    w.arena().setVisible(pick, show);
                    w.arena().setScale(nodes.get(r.nextInt(nodes.size())), 3f, 0.5f, 1f);
                }
            }
            List<Matrix4> shown = new ArrayList<>();
            for (int n : nodes) if (!hidden.contains(n)) shown.add(matrix(w, n));
            for (int ray = 0; ray < 6; ray++) {
                Vector3 to = new Vector3(r.nextFloat() * 20 - 10, r.nextFloat() * 20 - 10, r.nextFloat() * 20 - 10);
                Vector3 from = new Vector3(r.nextFloat() - 0.5, r.nextFloat() - 0.5, r.nextFloat() - 0.5).normalize().multiply(90);
                Vector3 dir = to.sub(from).normalize();
                double want = Double.POSITIVE_INFINITY;
                for (Matrix4 m : shown) want = Math.min(want, distance(m, from, dir));
                float[] line = {(float) from.x(), (float) from.y(), (float) from.z(), (float) dir.x(), (float) dir.y(), (float) dir.z()};
                boolean got = rc.first(w.snapshot(), line, 0f, Float.POSITIVE_INFINITY, n -> true, h);
                assertEquals(want < Double.POSITIVE_INFINITY, got, "step " + step + " ray " + ray);
                assertEquals(got, rc.any(w.snapshot(), line, 0f, Float.POSITIVE_INFINITY, n -> true));
                if (!got) continue;
                hits++;
                assertEquals(want, h.t, 2e-2, "step " + step + " ray " + ray);
                float first = h.t;
                assertFalse(rc.first(w.snapshot(), line, 0f, first - 0.05f, n -> true, h), "手前には無い");
                int[] count = {0};
                rc.all(w.snapshot(), line, 0f, Float.POSITIVE_INFINITY, n -> true, o -> {
                    count[0]++;
                    assertTrue(o.t >= first);
                });
                assertTrue(count[0] >= 1);
            }
        }
        assertTrue(hits > 100, "試験が当たりを含む: " + hits);
        assertTrue(rc.refits() > 40, "動かしただけの回は箱だけを直す: " + rc.refits());
        assertTrue(rc.rebuilds() < 90, "増減の回だけ作り直す: " + rc.rebuilds());
    }

    @Test
    void theNearLimitSkipsCloserFacesAndTheConditionSkipsNodes() {
        Scene3DWorld w = new Scene3DWorld();
        MeshHandle cube = w.geometry().createCube(2f);
        int front = addCube(w, cube, 0, 0, 0, 1);
        addCube(w, cube, 0, 0, -5, 2);
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit();
        float[] ray = {0, 0, 10, 0, 0, -1};
        assertTrue(rc.first(w.snapshot(), ray, 9.5f, 100f, n -> true, h));
        assertEquals(11f, h.t, 1e-4f, "手前の面（9）を飛ばして、同じ箱の奥の面");
        assertTrue(rc.first(w.snapshot(), ray, 0f, 100f, n -> n != front, h));
        assertEquals(2, h.entityTag);
        assertFalse(rc.any(w.snapshot(), ray, 0f, 100f, n -> false));
        assertFalse(rc.any(w.snapshot(), ray, 17f, 100f, n -> true), "どちらの箱も越えた先");
    }

    /** 物が散らばって箱が広がり過ぎたら、木を作り直す（直すだけだと、どのレイもほとんどの節を通る）。 */
    @Test
    void aWornTreeIsRebuilt() {
        Random r = new Random(3);
        Scene3DWorld w = new Scene3DWorld();
        MeshHandle cube = w.geometry().createCube(1f);
        int[] n = new int[500];
        for (int i = 0; i < n.length; i++) n[i] = addCube(w, cube, i % 25 * 4, i / 25 * 4, 0, i);
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit();
        rc.cast(w.snapshot(), 0, 0, 5, 0, 0, -1, 100f, h);
        assertEquals(1, rc.rebuilds());
        for (int id : n) w.arena().setPosition(id, r.nextFloat() * 100, r.nextFloat() * 80, 0);
        rc.cast(w.snapshot(), 0, 0, 5, 0, 0, -1, 100f, h);
        assertEquals(2, rc.rebuilds());
        w.arena().setPosition(n[0], 1, 1, 0);
        rc.cast(w.snapshot(), 0, 0, 5, 0, 0, -1, 100f, h);
        assertEquals(2, rc.rebuilds(), "1 つ動いただけなら作り直さない");
    }

    /** 1 つ動かした後の最初のレイは、木を直すのに物の数に比例する確保をしない。 */
    @Test
    void aRayAfterAMoveAllocatesOnlyTheSnapshot() {
        var bean = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long[] per = new long[2];
        for (int k = 0; k < 2; k++) {
            Scene3DWorld w = new Scene3DWorld();
            MeshHandle cube = w.geometry().createCube(1f);
            int n = 0;
            for (int i = 0, size = k == 0 ? 64 : 6400; i < size; i++) n = addCube(w, cube, i % 80 * 2, i / 80 * 2, 0, i);
            Raycaster3D rc = new Raycaster3D();
            Raycaster3D.Hit h = new Raycaster3D.Hit();
            long id = Thread.currentThread().threadId(), before = 0;
            for (int i = 0; i < 300; i++) {
                if (i == 200) before = bean.getThreadAllocatedBytes(id);
                w.arena().setPosition(n, (i & 1) * 0.1f, 0, 0);
                rc.cast(w.snapshot(), 1, 0, 5, 0, 0, -1, 100f, h);
            }
            per[k] = (bean.getThreadAllocatedBytes(id) - before) / 100;
            assertEquals(1, rc.rebuilds());
        }
        System.out.println("RAYCAST after a move: " + per[0] + " / " + per[1] + " B (64 / 6400 nodes)");
        assertTrue(per[1] < per[0] + 1024, per[0] + " -> " + per[1]);
    }

    @Test
    @Tag("timing") // 実時間で合否を決める（共有ランナーの CI では外す）
    void tenThousandMeshesRaycastUnderTheBudget() {
        Random r = new Random(7);
        Scene3DWorld w = new Scene3DWorld();
        MeshHandle cube = w.geometry().createCube(1f);
        for (int i = 0; i < 10_000; i++) addCube(w, cube, r.nextFloat() * 400 - 200, r.nextFloat() * 400 - 200, r.nextFloat() * 400 - 200, i);
        Raycaster3D rc = new Raycaster3D();
        Raycaster3D.Hit h = new Raycaster3D.Hit();
        int rays = 2000;
        float[][] dirs = new float[rays][6];
        for (float[] d : dirs) {
            d[0] = r.nextFloat() * 400 - 200; d[1] = r.nextFloat() * 400 - 200; d[2] = r.nextFloat() * 400 - 200;
            float dx = r.nextFloat() - 0.5f, dy = r.nextFloat() - 0.5f, dz = r.nextFloat() - 0.5f;
            float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
            d[3] = dx / len; d[4] = dy / len; d[5] = dz / len;
        }
        for (int rep = 0; rep < 3; rep++) for (float[] d : dirs) rc.cast(w.snapshot(), d[0], d[1], d[2], d[3], d[4], d[5], 1000f, h); // 温め
        long t0 = System.nanoTime();
        for (float[] d : dirs) rc.cast(w.snapshot(), d[0], d[1], d[2], d[3], d[4], d[5], 1000f, h);
        double ms = (System.nanoTime() - t0) / 1e6 / rays;
        System.out.printf("RAYCAST 10000 meshes: %.4f ms/ray%n", ms);
        assertTrue(ms < 0.1, "1 本あたり " + ms + " ms");
    }
}
