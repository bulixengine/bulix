package io.github.bulixengine.core.l1_base.scene3d.geometry;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.draw_batches.InstancedBatcher;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.Scene3DUploadPlan;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.NodeChunk;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.NodePart;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Raycaster3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DArena;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DWorld;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.LightDesc;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import com.sun.management.ThreadMXBean;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import java.lang.management.ManagementFactory;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** BX-213A: 世界の写し（変わった部分だけを作り直す）と、描く順の不変条件。 */
class Scene3DWorldTest {

    /**
     * 乱数の変更（ノードの追加・削除・付け替え・切り離し・可視・姿勢・形・形の書き換え・材質・カメラ・ライト）を重ね、部分だけを作り直した写しが、同じ中身の
     * 世界を最初から組んで取った写しと、描けるノード・行列・箱・カメラ・ライトの全てで一致する。
     */
    @Test
    void theCarriedSnapshotMatchesAWorldBuiltFromScratch() {
        for (int seed = 1; seed <= 12; seed++) {
            Random r = new Random(seed);
            Scene3DWorld w = new Scene3DWorld();
            ViewportState wView = TestScenes.of(w);
            int[] shapes = {w.geometry().createCube(1f).meshId(), w.geometry().createBox(1f, 2f, 3f).meshId()};
            List<Integer> nodes = new ArrayList<>(), lights = new ArrayList<>();
            for (int step = 0; step < 60; step++) {
                for (int k = r.nextInt(6); k >= 0; k--) change(wView, r, nodes, lights, shapes);
                assertSameDump(dump(rebuild(wView, lights)), dump(wView), "seed " + seed + " step " + step);
                Scene3DSnapshot s = w.snapshot();
                assertSame(s, w.snapshot());
            }
        }
    }

    private static void change(ViewportState v, Random r, List<Integer> nodes, List<Integer> lights, int[] shapes) {
        Scene3DWorld w = v.world();
        Scene3DArena a = w.arena();
        nodes.removeIf(n -> !a.isAlive(n));
        int n = nodes.isEmpty() ? -1 : nodes.get(r.nextInt(nodes.size()));
        switch (n < 0 ? 0 : r.nextInt(13)) {
            case 0, 1, 2 -> {
                for (int i = 0; i < 12; i++) { // 塊（64）をまたぐ数へ育てる
                    int made = r.nextInt(4) == 0 ? a.allocateDetachedNode() : a.allocateNode(n >= 0 && r.nextBoolean() ? n : Scene3DArena.NULL_NODE);
                    if (r.nextInt(5) > 0) a.setMesh(made, shapes[r.nextInt(2)]);
                    a.setPosition(made, r.nextFloat() * 8 - 4, r.nextFloat() * 8 - 4, r.nextFloat() * 8 - 4);
                    nodes.add(made);
                }
            }
            case 3 -> {
                a.freeNode(n);
                lights.removeIf(l -> !a.isAlive(l)); // 番号を使い回す前に
            }
            case 4 -> {
                int p = nodes.get(r.nextInt(nodes.size()));
                for (int up = p; up != Scene3DArena.NULL_NODE; up = a.parentOf(up)) if (up == n) return;
                a.setParent(n, r.nextInt(3) == 0 ? Scene3DArena.NULL_NODE : p);
            }
            case 5 -> a.detach(n);
            case 6 -> a.setVisible(n, r.nextBoolean());
            case 7 -> a.setRotationEulerRadians(n, r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6);
            case 8 -> a.setScale(n, 0.5f + r.nextFloat(), 0.5f + r.nextFloat(), 0.5f + r.nextFloat());
            case 9 -> a.setMaterial(n, w.materials().registerColor(r.nextInt() | 0xFF000000).materialId());
            case 10 -> {
                if (a.meshId(n) >= 0 || a.part(n) instanceof NodePart.Light) return;
                if (r.nextBoolean()) {
                    lights.add(n);
                    w.setPart(n, new NodePart.Light(NodePart.LightKind.values()[r.nextInt(4)], r.nextInt(0x1000000), 1f, 5f, 10f, 20f));
                } else {
                    w.setPart(n, new NodePart.Camera(r.nextBoolean(), 1f, 3f, 0.1f, 50f, 0f, 0f, 0f));
                    v.useCamera(n);
                }
            }
            case 11 -> w.geometry().replace(shapes[r.nextInt(2)], MeshShapes.box(0.5f + r.nextInt(4), 0.5f + r.nextInt(4), 0.5f + r.nextInt(4)));
            default -> a.setMesh(n, shapes[r.nextInt(2)]);
        }
    }

    /** 同じ番号・同じ中身のノードを持つ新しい世界（番号は詰めた列で割り当てるので、全ての番号を作ってから空きを返す）。 */
    private static ViewportState rebuild(ViewportState view, List<Integer> lights) {
        Scene3DWorld from = view.world(), w = new Scene3DWorld();
        ViewportState v = TestScenes.of(w);
        for (int i = 0; i < 2; i++) {
            MeshHandle h = from.geometry().meshOrNull(i);
            w.geometry().createBox(h.maxX() * 2, h.maxY() * 2, h.maxZ() * 2);
        }
        for (int i = w.materials().count(); i < from.materials().count(); i++) w.materials().registerColor(from.materials().get(i).baseColorArgb());
        for (int i = 0; i < from.materials().count(); i++) w.materials().replace(i, from.materials().get(i));
        Scene3DArena a = from.arena(), b = w.arena();
        int n = a.highWater();
        for (int i = 0; i < n; i++) assertEquals(i, b.allocateDetachedNode());
        for (int i = 0; i < n; i++) {
            if (!a.isAlive(i)) continue;
            int t = i * Scene3DArena.TRS_STRIDE;
            var trs = a.localTrs();
            b.setPosition(i, trs.get(t), trs.get(t + 1), trs.get(t + 2));
            b.setRotationQuat(i, trs.get(t + 3), trs.get(t + 4), trs.get(t + 5), trs.get(t + 6));
            b.setScale(i, trs.get(t + 7), trs.get(t + 8), trs.get(t + 9));
            b.setMesh(i, a.meshId(i));
            b.setMaterial(i, a.materialId(i));
            b.setVisible(i, a.isVisible(i));
            if (!a.isDetached(i)) b.setParent(i, a.parentOf(i));
        }
        for (int id : lights) w.setPart(id, a.part(id)); // 作った順
        for (int i = 0; i < n; i++) if (a.isAlive(i) && a.part(i) instanceof NodePart.Camera c) w.setPart(i, c);
        if (view.cameraInUse() >= 0) v.useCamera(view.cameraInUse());
        for (int i = 0; i < n; i++) if (!a.isAlive(i) && b.isAlive(i)) b.freeNode(i);
        return v;
    }

    private static String dump(ViewportState w) {
        ViewportSnapshot view = w.snapshot();
        Scene3DSnapshot s = view.world();
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (int i = s.next(0); i >= 0; i = s.next(i + 1), count++) {
            out.append(i).append(" m").append(s.meshId(i)).append(" c").append(s.material(i).baseColorArgb());
            for (int k = 0; k < 16; k++) out.append(' ').append(rounded(s.matrix(i, k)));
            out.append(" |");
            for (int k = 0; k < 6; k++) out.append(' ').append(rounded(s.bound(i, k)));
            out.append('\n');
        }
        assertEquals(count, s.count());
        CameraSpec c = view.cameraInto(new CameraSpec(), 100, 100);
        for (float v : c.viewProjMatrix()) out.append(' ').append(rounded(v));
        LightDesc l = s.light();
        out.append("\n").append(rounded(l.dirX())).append(rounded(l.dirY())).append(rounded(l.dirZ())).append(' ').append(rounded(l.intensity()))
                .append(' ').append(rounded(l.ambientR())).append(' ').append(l.extraCount());
        for (int k = 0; k < l.extraCount() * 12; k++) out.append(' ').append(rounded(l.extraData()[k]));
        return out.toString();
    }

    /** 計算の順の違いによる最後の桁の差（丸めの境目では 0.001 になる）だけを許して比べる。 */
    private static void assertSameDump(String expected, String actual, String what) {
        String[] a = expected.split("\\s+"), b = actual.split("\\s+");
        assertEquals(a.length, b.length, what);
        for (int i = 0; i < a.length; i++) {
            if (a[i].equals(b[i])) continue;
            boolean close = false;
            try {
                close = Math.abs(Double.parseDouble(a[i]) - Double.parseDouble(b[i])) < 0.0015;
            } catch (NumberFormatException e) {
                // 数でない印は同じでなければならない
            }
            if (!close) assertEquals(expected, actual, what);
        }
    }

    private static double rounded(float v) { return Math.round(v * 1e3) / 1e3 + 0.0; }

    @Test
    void aChangeSharesTheUntouchedParts() {
        Scene3DWorld w = new Scene3DWorld();
        int cube = w.geometry().createCube(1f).meshId();
        for (int i = 0; i < 200; i++) w.arena().setMesh(w.arena().allocateNode(), cube);
        ViewportState wView = TestScenes.of(w);
        Scene3DSnapshot a = w.snapshot();
        assertSame(a, wView.snapshot().world());
        wView.camera().lookAt(1, 2, 3, 0, 0, 0, 0, 1, 0);
        wView.bloom(true);
        assertSame(a, wView.snapshot().world(), "カメラと仕上げの変化では世界の写しを作り直さない（BVH も残る）");
        w.light().setAmbient(0.5f, 0.5f, 0.5f);
        Scene3DSnapshot b = w.snapshot();
        assertSame(a.nodes(), b.nodes(), "ライトの変化ではノードの部分を作り直さない");
        w.arena().setPosition(130, 1, 0, 0);
        NodeChunk[] was = (NodeChunk[]) b.nodes(), now = (NodeChunk[]) w.snapshot().nodes();
        for (int i = 0; i < was.length; i++) assertEquals(i == 2, was[i] != now[i], "塊 " + i);
        int hidden = w.arena().allocateDetachedNode();
        Scene3DSnapshot c = w.snapshot();
        w.arena().setPosition(hidden, 5, 5, 5);
        assertEquals(200, c.count());
        assertEquals(200, w.snapshot().count(), "場面に付いていないノードは描かない");
    }

    /** 半透明は奥から手前、不透明はその前（GPU の計画。CPU の描画器も同じ鍵）。 */
    @Test
    void transparentObjectsAreDrawnFarToNearAfterTheOpaqueOnes() {
        Random r = new Random(5);
        Scene3DWorld w = new Scene3DWorld();
        int[] shapes = {w.geometry().createCube(0.5f).meshId(), w.geometry().createSphere(0.3f, 6, 8).meshId()};
        int[] looks = new int[6];
        for (int i = 0; i < looks.length; i++) {
            looks[i] = w.materials().register(0x80123456 + i, 0, 0.5f, 0, 0, i < 2 ? BlendMode3D.OPAQUE : BlendMode3D.TRANSPARENT, i % 2 == 0, false).materialId();
        }
        ViewportState wView = TestScenes.of(w);
        wView.camera().lookAt(1, 2, 12, 0, 0, 0, 0, 1, 0);
        for (int i = 0; i < 300; i++) {
            int n = w.arena().allocateNode();
            w.arena().setPosition(n, r.nextFloat() * 6 - 3, r.nextFloat() * 6 - 3, r.nextFloat() * 12 - 6);
            w.arena().setMesh(n, shapes[r.nextInt(2)]);
            w.arena().setMaterial(n, looks[r.nextInt(looks.length)]);
        }
        ViewportSnapshot view = wView.snapshot();
        Scene3DSnapshot s = view.world();
        CameraSpec c = view.cameraInto(new CameraSpec(), 100, 100);
        Scene3DUploadPlan p = new Scene3DUploadPlan();
        new InstancedBatcher().preparePlan(s, c, p);
        assertEquals(300, p.instanceCount() + p.culledCount());
        double last = Double.POSITIVE_INFINITY;
        boolean clear = false;
        for (int i = 0; i < p.instanceCount(); i++) {
            int n = p.instance(i);
            boolean transparent = s.material(n).blendMode() == BlendMode3D.TRANSPARENT;
            assertTrue(transparent || !clear, "不透明が後ろにある");
            clear |= transparent;
            if (!transparent) continue;
            double d = Math.hypot(Math.hypot(s.matrix(n, 12) - 1, s.matrix(n, 13) - 2), s.matrix(n, 14) - 12);
            assertTrue(d <= last + 1e-4, i + ": " + d + " > " + last);
            last = d;
        }
        assertTrue(clear);
        int covered = 0;
        for (int b = 0; b < p.batchCount(); b++) {
            assertEquals(covered, p.batchFirst(b), "まとめ描きは隙間なく並ぶ");
            for (int i = 0; i < p.batchSize(b); i++) {
                int n = p.instance(covered++);
                assertEquals(p.batchMesh(b), s.meshId(n));
                assertEquals(p.batchLook(b).blendMode(), s.material(n).blendMode());
                assertEquals(p.batchLook(b).doubleSided(), s.material(n).doubleSided());
            }
        }
        assertEquals(p.instanceCount(), covered);
    }

    /** 視錐台で落とす箱は、8 つの角が全て同じ面の外にあるものだけ（見えるものを落とさない）。 */
    @Test
    void cullingNeverDropsAVisibleBox() {
        Random r = new Random(9);
        CameraSpec c = new CameraSpec();
        int kept = 0, dropped = 0;
        for (int i = 0; i < 4000; i++) {
            if (i % 40 == 0) {
                c.lookAt(r.nextFloat() * 10 - 5, r.nextFloat() * 10 - 5, 8, r.nextFloat(), r.nextFloat(), 0, 0, 1, 0);
                if (i % 80 == 0) c.setPerspective(0.9f, 1.5f, 0.5f, 30f);
                else c.setOrthographic(6f, 1.5f, 0.5f, 30f);
            }
            float x = r.nextFloat() * 40 - 20, y = r.nextFloat() * 40 - 20, z = r.nextFloat() * 60 - 40, h = r.nextFloat() * 2;
            boolean inside = c.intersectsAabb(x - h, y - h, z - h, x + h, y + h, z + h), center = inClip(c.viewProjMatrix(), x, y, z);
            assertTrue(inside || !center, "中心が見えている箱を落とした");
            if (inside) kept++;
            else dropped++;
        }
        assertTrue(kept > 100 && dropped > 100, kept + " " + dropped);
    }

    private static boolean inClip(float[] m, float x, float y, float z) {
        float cx = m[0] * x + m[4] * y + m[8] * z + m[12], cy = m[1] * x + m[5] * y + m[9] * z + m[13];
        float cz = m[2] * x + m[6] * y + m[10] * z + m[14], cw = m[3] * x + m[7] * y + m[11] * z + m[15];
        return cw > 0 && Math.abs(cx) < cw && Math.abs(cy) < cw && Math.abs(cz) < cw;
    }

    @Test
    void theRayReportsEveryNodeOnceLikeTestingEachAlone() {
        Random r = new Random(3);
        Scene3DWorld w = new Scene3DWorld();
        int cube = w.geometry().createCube(1f).meshId();
        List<Scene3DWorld> alone = new ArrayList<>();
        for (int i = 0; i < 60; i++) {
            float x = r.nextFloat() * 8 - 4, y = r.nextFloat() * 8 - 4, z = r.nextFloat() * 8 - 4;
            Scene3DWorld one = new Scene3DWorld();
            one.geometry().createCube(1f);
            for (Scene3DWorld to : new Scene3DWorld[] {w, one}) {
                int n = to.arena().allocateNode();
                to.arena().setMesh(n, cube);
                to.arena().setPosition(n, x, y, z);
            }
            alone.add(one);
        }
        Raycaster3D rc = new Raycaster3D(), single = new Raycaster3D();
        int total = 0;
        for (int k = 0; k < 40; k++) {
            float ox = r.nextFloat() * 4 - 2, oy = r.nextFloat() * 4 - 2;
            List<Integer> got = new ArrayList<>(), want = new ArrayList<>();
            rc.all(w.snapshot(), new float[] {ox, oy, 20, 0, 0, -1}, 0f, 100f, n -> true, h -> got.add(h.node));
            for (int i = 0; i < alone.size(); i++) if (single.cast(alone.get(i).snapshot(), ox, oy, 20, 0, 0, -1, 100f, new Raycaster3D.Hit())) want.add(i);
            Collections.sort(got);
            assertEquals(want, got);
            total += got.size();
        }
        assertTrue(total > 20, "当たりを含む: " + total);
        assertEquals(1, rc.rebuilds());
    }

    /** 静止した世界は何も確保せず、動くノードは塊の数に比例する分だけ（世界の大きさに依らない）。 */
    @Test
    void aStillWorldAllocatesNothingAndAMovingNodeOnlyItsChunk() {
        ThreadMXBean mx = (ThreadMXBean) ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        long[] moving = new long[2];
        for (int size = 0; size < 2; size++) {
            Scene3DWorld w = new Scene3DWorld();
            int cube = w.geometry().createCube(1f).meshId(), n = 0;
            for (int i = 0; i < (size == 0 ? 64 : 6400); i++) w.arena().setMesh(n = w.arena().allocateNode(), cube);
            for (int i = 0; i < 3000; i++) {
                w.arena().setPosition(n, i, 0, 0);
                w.snapshot();
                w.snapshot();
            }
            long t0 = mx.getThreadAllocatedBytes(id);
            for (int i = 0; i < 1000; i++) w.snapshot();
            long still = mx.getThreadAllocatedBytes(id) - t0;
            assertTrue(still < 1000, "静止: " + still + " B / 1000 回");
            t0 = mx.getThreadAllocatedBytes(id);
            for (int i = 0; i < 1000; i++) {
                w.arena().setPosition(n, -i, 0, 0);
                w.snapshot();
            }
            moving[size] = (mx.getThreadAllocatedBytes(id) - t0) / 1000;
        }
        System.out.println("SCENE3D moving node: " + Arrays.toString(moving) + " B/frame (64, 6400 nodes)");
        assertTrue(moving[0] < 8_000, Arrays.toString(moving));
        assertTrue(moving[1] < moving[0] + 1_000, "100 倍の世界でも塊の列の分しか増えない: " + Arrays.toString(moving));
    }
}
