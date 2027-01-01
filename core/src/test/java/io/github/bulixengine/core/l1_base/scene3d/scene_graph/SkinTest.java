package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.scene3d.draw_batches.ShadowCamera;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshSource;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.test_support.renderer_checks.SceneMotionCheck;
import io.github.bulixengine.test_support.renderer_checks.SceneMotionCheck;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** BX-213K: 骨で動く形（{@link SkinPart}）の姿勢・箱・写しの不変・当たり判定と、影のカメラ（{@link ShadowCamera}）。 */
class SkinTest {
    /** 写しの {@code node} の、動かした後の頂点（xyz を続けて）。 */
    private static float[] moved(Scene3DSnapshot s, int node) {
        MeshHandle mesh = s.geometry().mesh(s.meshId(node));
        float[] m = new float[12], p = new float[6], out = new float[mesh.vertexCount() * 3];
        for (int v = 0; v < mesh.vertexCount(); v++) {
            for (int k = 0; k < 6; k++) p[k] = mesh.vertices().data().getFloat((mesh.firstVertex() + v) * mesh.vertices().stride() + k * 4);
            mesh.skin().move(v, s.pose(node), m, p);
            System.arraycopy(p, 0, out, v * 3, 3);
        }
        return out;
    }

    private static int skinned(Scene3DSnapshot s, int nth) {
        for (int i = s.next(0); i >= 0; i = s.next(i + 1)) if (s.pose(i) != null && nth-- == 0) return i;
        throw new AssertionError();
    }

    @Test
    void theRestPoseLeavesTheShapeAndBonesCarryIt() {
        SceneMotionCheck.Bent b = SceneMotionCheck.bent();
        Scene3DSnapshot s = b.world().snapshot();
        int node = skinned(s, 0);
        MeshSource tube = SceneMotionCheck.tube();
        assertArrayEquals(tube.position(), moved(s, node), 1e-5f, "形を作ったときの姿勢では動かない");
        b.world().arena().setPosition(b.bones()[0], 3, 0, 0); // 根元の骨を (3, 1, 0) だけ動かす
        float[] after = moved(b.world().snapshot(), node), before = tube.position();
        for (int i = 0; i < before.length; i += 3) {
            assertEquals(before[i] + 3, after[i], 1e-5);
            assertEquals(before[i + 1] + 1, after[i + 1], 1e-5);
        }
    }

    @Test
    void theBoxAlwaysHoldsEveryVertexAndOldPicturesStay() {
        SceneMotionCheck.Bent b = SceneMotionCheck.bent();
        Random r = new Random(5);
        Scene3DSnapshot was = null;
        float[] then = null;
        int node = skinned(b.world().snapshot(), 0);
        for (int step = 0; step < 200; step++) {
            for (int bone : b.bones()) {
                b.world().arena().setRotationEulerRadians(bone, r.nextFloat() * 6, r.nextFloat() * 6, r.nextFloat() * 6);
                b.world().arena().setScale(bone, 0.3f + r.nextFloat() * 2, (r.nextBoolean() ? 1 : -1) * (0.3f + r.nextFloat()), 0.3f + r.nextFloat());
            }
            Scene3DSnapshot s = b.world().snapshot();
            float[] p = moved(s, node);
            for (int i = 0; i < p.length; i++) {
                assertTrue(p[i] >= s.bound(node, i % 3) - 1e-3f && p[i] <= s.bound(node, 3 + i % 3) + 1e-3f, "箱の外の頂点 " + i / 3);
            }
            if (was != null) assertArrayEquals(then, moved(was, node), 0f, "前の写しは変わらない");
            was = s;
            then = p;
        }
    }

    /** 骨の動くフレームの写しの確保は、骨の数と変わった塊の分だけで、頂点の数に依らない（形は写さない）。 */
    @Test
    void aBendingShapeAllocatesOnlyItsPoseAndChunk() {
        var mx = (com.sun.management.ThreadMXBean) java.lang.management.ManagementFactory.getThreadMXBean();
        long id = Thread.currentThread().threadId();
        SceneMotionCheck.Bent b = SceneMotionCheck.bent();
        for (int i = 0; i < 3000; i++) {
            b.bend(i * 0.01f, i * 0.02f);
            b.world().snapshot();
        }
        long t0 = mx.getThreadAllocatedBytes(id);
        for (int i = 0; i < 1000; i++) {
            b.bend(i * 0.03f, i * 0.02f);
            b.world().snapshot();
        }
        long perFrame = (mx.getThreadAllocatedBytes(id) - t0) / 1000;
        System.out.println("SCENE3D bending bones: " + perFrame + " B/frame");
        assertTrue(perFrame < 5_000, perFrame + " B");
    }

    @Test
    void theRayHitsTheBentShape() {
        SceneMotionCheck.Bent b = SceneMotionCheck.bent();
        b.bend(0.3f, 1.2f);
        Scene3DSnapshot s = b.world().snapshot();
        int node = skinned(s, 0);
        MeshHandle mesh = s.geometry().mesh(s.meshId(node));
        float[] p = moved(s, node);
        Raycaster3D caster = new Raycaster3D();
        Raycaster3D.Hit hit = new Raycaster3D.Hit();
        int hits = 0;
        for (int i = 0; i < mesh.indexCount(); i += 3) {
            float[] c = new float[3];
            for (int k = 0; k < 3; k++) {
                int v = mesh.indices().data().getInt((mesh.firstIndex() + i + k) * mesh.indices().stride());
                for (int a = 0; a < 3; a++) c[a] += p[v * 3 + a] / 3;
            }
            // 三角形の真ん中を通る光線: 当たる距離は真ん中まで以下で、当たった所は箱の中
            if (!caster.cast(s, c[0], c[1], 20, 0, 0, -1, 100, hit)) fail("三角形 " + i / 3 + " に当たらない");
            assertTrue(hit.t <= 20 - c[2] + 1e-3f);
            if (hit.node == node && hit.triangle == i / 3) {
                assertEquals(20 - c[2], hit.t, 1e-3);
                hits++;
            }
        }
        assertTrue(hits > mesh.indexCount() / 3 / 4, "手前の三角形: " + hits);
        assertFalse(caster.cast(s, 50, 50, 60, 0, 0, -1, 100, hit), "自分の姿勢の所には居ない");
    }

    @Test
    void aBoneThatIsGoneKeepsItsLastPose() {
        SceneMotionCheck.Bent b = SceneMotionCheck.bent();
        b.bend(0.2f, 0.7f);
        Scene3DSnapshot s = b.world().snapshot();
        int node = skinned(s, 0);
        float[] before = moved(s, node);
        b.world().arena().freeNode(b.bones()[1]);
        int reused = b.world().arena().allocateNode();
        b.world().arena().setPosition(reused, 9, 9, 9); // 同じ番号の別の物は骨ではない
        assertArrayEquals(before, moved(b.world().snapshot(), node), 1e-5f);
    }

    @Test
    void shapesWithoutEnoughBonesAreRefused() {
        MeshSource t = SceneMotionCheck.tube();
        float[] joint = t.joint().clone(), weight = t.weight().clone();
        Scene3DWorld w = new Scene3DWorld();
        weight[0] = Float.NaN;
        assertThrows(IllegalArgumentException.class, () -> w.geometry().register(with(t, joint, weight)));
        weight[0] = 1;
        joint[0] = -1;
        assertThrows(IllegalArgumentException.class, () -> w.geometry().register(with(t, joint, weight)));
        joint[0] = 70_000;
        assertThrows(IllegalArgumentException.class, () -> w.geometry().register(with(t, joint, weight)));
        assertThrows(IllegalArgumentException.class, () -> w.geometry().register(with(t, joint, null)));
    }

    private static MeshSource with(MeshSource t, float[] joint, float[] weight) {
        return new MeshSource(t.position(), t.normal(), null, null, 4, null, t.index(), t.vertexCount(), t.indexCount(), joint, weight);
    }

    /** 面の中心の、1 画素の升目からのずれの最大。 */
    private static double offGrid(ShadowCamera f) {
        float[] vp = f.camera().viewProjMatrix();
        double u = vp[12] * ShadowCamera.SIZE / 2, v = vp[13] * ShadowCamera.SIZE / 2;
        return Math.max(Math.abs(u - Math.rint(u)), Math.abs(v - Math.rint(v)));
    }

    @Test
    void theShadowCoversTheSceneAndDoesNotCrawl() {
        Scene3DWorld w = new Scene3DWorld();
        int cube = w.geometry().createCube(1f).meshId();
        for (int i = 0; i < 9; i++) {
            int n = w.arena().allocateNode();
            w.arena().setMesh(n, cube);
            w.arena().setPosition(n, i % 3 * 40 - 40, 0, i / 3 * 40 - 40);
        }
        w.light().setDirection(-0.3f, -1f, 0.2f);
        ShadowCamera f = new ShadowCamera();
        CameraSpec view = new CameraSpec();
        view.setPerspective(1f, 1.5f, 0.1f, 1000f);
        view.lookAt(0, 5, 20, 0, 0, 0, 0, 1, 0);
        assertFalse(f.fit(w.snapshot(), view), "影を落とさないライト");
        w.light().setShadow(true, 1000f);
        Scene3DSnapshot s = shadowed(w, 1000f);
        assertTrue(f.fit(s, view));
        float whole = f.texel();
        for (int i = s.next(0); i >= 0; i = s.next(i + 1)) {
            for (int c = 0; c < 8; c++) {
                float[] ndc = project(f, s.bound(i, (c & 1) * 3), s.bound(i, 1 + (c >> 1 & 1) * 3), s.bound(i, 2 + (c >> 2) * 3));
                for (float v : ndc) assertTrue(Math.abs(v) <= 1f, "影の面からはみ出す");
            }
        }
        // 影の距離が場面より短いと、見える範囲だけを細かく写し、視点を動かしても升目はずれない
        s = shadowed(w, 15f);
        for (int k = 0; k < 40; k++) {
            view.lookAt(k * 0.013f, 5, 20 - k * 0.021f, k * 0.03f, 0, 0, 0, 1, 0);
            assertTrue(f.fit(s, view));
            assertTrue(f.texel() < whole / 2, "細かくなる: " + f.texel() + " / " + whole);
            assertTrue(offGrid(f) < 0.02, "升目からのずれ " + offGrid(f));
            // 視点の前の見える範囲は面の中
            for (float d : new float[] {1f, 7f, 14.9f}) {
                float x = view.eyeX() + (view.targetX() - view.eyeX()) * d / 21, y = 5 - 5 * d / 21, z = view.eyeZ() * (1 - d / 21);
                float[] ndc = project(f, x, y, z);
                assertTrue(Math.abs(ndc[0]) <= 1f && Math.abs(ndc[1]) <= 1f, "見える点が影の面の外");
            }
        }
    }

    private static Scene3DSnapshot shadowed(Scene3DWorld w, float distance) {
        w.light().setShadow(true, distance);
        return w.snapshot();
    }

    private static float[] project(ShadowCamera f, float x, float y, float z) {
        float[] m = f.camera().viewProjMatrix(), out = new float[3];
        for (int r = 0; r < 3; r++) out[r] = m[r] * x + m[4 + r] * y + m[8 + r] * z + m[12 + r];
        return out;
    }
}
