package io.github.bulixengine.core.scene3d;

import io.github.bulixengine.core.scene3d.ViewportState;
import io.github.bulixengine.common.host.TestScenes;
import io.github.bulixengine.core.scene3d.ViewportSnapshot;
import io.github.bulixengine.core.kernel.gpu.PersistentVramBuffer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class Scene3DCoreTest {

    @Test
    void arenaColumnsRemain64ByteAlignedAcrossGrowthAndFreeSubtrees() {
        Scene3DArena arena = new Scene3DArena(16);
        assertTrue(arena.localTrs().isAligned());
        assertTrue(arena.worldMat().isAligned());
        assertTrue(arena.bounds().isAligned());
        assertTrue(arena.topology().isAligned());
        assertTrue(arena.renderRef().isAligned());

        int root = arena.allocateNode();
        int c1 = arena.allocateNode(root);
        int g1 = arena.allocateNode(c1);
        int c2 = arena.allocateNode(root);
        assertEquals(4, arena.aliveCount());

        // 16 スロットを超えて拡張しても 64B アラインメントと既存トポロジが保たれること
        for (int i = 0; i < 40; i++) {
            arena.allocateNode();
        }
        assertTrue(arena.capacity() >= 44);
        assertTrue(arena.localTrs().isAligned());
        assertTrue(arena.worldMat().isAligned());
        assertTrue(arena.bounds().isAligned());
        assertTrue(arena.topology().isAligned());
        assertTrue(arena.renderRef().isAligned());

        // c1 サブツリー (c1, g1) を解放すると c1 と g1 の両方が再利用キューに戻る
        arena.freeNode(c1);
        assertFalse(arena.isAlive(c1));
        assertFalse(arena.isAlive(g1));
        assertTrue(arena.isAlive(root));
        assertTrue(arena.isAlive(c2));
        assertEquals(42, arena.aliveCount());

        int reused1 = arena.allocateNode();
        int reused2 = arena.allocateNode();
        assertTrue(reused1 == c1 || reused1 == g1);
        assertTrue(reused2 == c1 || reused2 == g1);
        assertNotEquals(reused1, reused2);
    }

    @Test
    void transformSystemComputesHierarchyAndWorldAabb() {
        Scene3DArena arena = new Scene3DArena();
        GeometryPool geometry = new GeometryPool();
        MeshHandle box = geometry.createBox(2.0f, 4.0f, 6.0f);

        int parent = arena.allocateNode();
        arena.setPosition(parent, 10.0f, 0.0f, 0.0f);
        arena.setRotationEulerRadians(parent, 0.0f, 0.0f, (float) (Math.PI * 0.5));

        int child = arena.allocateNode(parent);
        arena.setPosition(child, 2.0f, 0.0f, 0.0f);
        arena.setMesh(child, box.meshId());

        Transform3DSystem.update(arena, geometry);

        // 親: (10, 0, 0) + 90 deg Z 回転 → 子ローカル (2, 0, 0) はワールド (10, 2, 0)
        int cw = child * Scene3DArena.MAT_STRIDE;
        assertEquals(10.0f, arena.worldMat().get(cw + 12), 1e-4f);
        assertEquals(2.0f, arena.worldMat().get(cw + 13), 1e-4f);
        assertEquals(0.0f, arena.worldMat().get(cw + 14), 1e-4f);

        // ローカル AABB [-1..1, -2..2, -3..3] が 90 deg Z 回転してワールド X=[-2..2], Y=[-1..1], Z=[-3..3] + offset(10, 2, 0)
        int cb = child * Scene3DArena.BOUNDS_STRIDE;
        assertEquals(8.0f, arena.bounds().get(cb), 1e-4f);
        assertEquals(1.0f, arena.bounds().get(cb + 1), 1e-4f);
        assertEquals(-3.0f, arena.bounds().get(cb + 2), 1e-4f);
        assertEquals(12.0f, arena.bounds().get(cb + 3), 1e-4f);
        assertEquals(3.0f, arena.bounds().get(cb + 4), 1e-4f);
        assertEquals(3.0f, arena.bounds().get(cb + 5), 1e-4f);
    }

    @Test
    void batcherPacks128BytesAndCullsAndBatchesOverThousandInstances() {
        Scene3DWorld world = new Scene3DWorld(42L);
        ViewportState worldView = TestScenes.of(world);
        MeshHandle cube = world.geometry().createCube(1.0f);
        MaterialDesc matFirst = world.materials().register(
                0xFF336699, 0.5f, 0.25f, 0x00112233, 2.0f, BlendMode3D.OPAQUE, false, false);
        MaterialDesc matOpaque = world.materials().register(
                0xFF4477AA, 0.2f, 0.5f, 0, 0.0f, BlendMode3D.OPAQUE, false, false);
        MaterialDesc matTransparent = world.materials().register(
                0x80FF0000, 0.0f, 0.8f, 0, 0.0f, BlendMode3D.TRANSPARENT, true, true);

        worldView.camera().lookAt(0, 0, 10, 0, 0, 0, 0, 1, 0);
        worldView.camera().setPerspective((float) Math.toRadians(60.0), 1.0f, 0.5f, 100.0f);

        // 1,200 個の可視 OPAQUE ノード（非一様スケール・最小 materialId で先頭スロットに確定配置、残りと同じまとめ描きに統合）
        int first = world.arena().allocateNode();
        world.arena().setPosition(first, 0.0f, 0.0f, 0.0f);
        world.arena().setScale(first, 2.0f, 1.0f, 0.5f);
        world.arena().setMesh(first, cube.meshId());
        world.arena().setMaterial(first, matFirst.materialId());

        for (int i = 1; i < 1200; i++) {
            int n = world.arena().allocateNode();
            world.arena().setPosition(n, ((i % 20) - 10) * 0.2f, ((i / 20) % 20 - 10) * 0.2f, 0.0f);
            world.arena().setMesh(n, cube.meshId());
            world.arena().setMaterial(n, matOpaque.materialId());
        }

        // 透明ノード 1 個（ブレンド順で最後になるはず）
        int trans = world.arena().allocateNode();
        world.arena().setPosition(trans, 0.0f, 0.0f, 1.0f);
        world.arena().setMesh(trans, cube.meshId());
        world.arena().setMaterial(trans, matTransparent.materialId());

        // カメラ後方 (z = +50) のノードはフラスタムカリングされる
        int behind = world.arena().allocateNode();
        world.arena().setPosition(behind, 0.0f, 0.0f, 50.0f);
        world.arena().setMesh(behind, cube.meshId());
        world.arena().setMaterial(behind, matOpaque.materialId());

        ViewportSnapshot snap = worldView.snapshot(); // 論理の側の写し（M4-5b）。描画の側はこれをカリングしてまとめる
        Scene3DUploadPlan plan = new Scene3DUploadPlan();
        InstancedBatcher batcher = new InstancedBatcher();
        batcher.preparePlan(snap.world(), snap.cameraInto(new CameraSpec(), 800, 800), plan);
        assertEquals(1202, plan.totalRenderableCount());
        assertEquals(1, plan.culledCount());
        assertEquals(1201, plan.instanceCount());
        assertEquals(2, plan.batchCount());

        assertEquals(BlendMode3D.OPAQUE, plan.batchLook(0).blendMode());
        assertEquals(0, plan.batchFirst(0));
        assertEquals(1200, plan.batchSize(0));

        assertEquals(BlendMode3D.TRANSPARENT, plan.batchLook(1).blendMode());
        assertEquals(1200, plan.batchFirst(1));
        assertEquals(1, plan.batchSize(1));
        assertTrue(plan.batchLook(1).doubleSided());

        // CPU シャドウ側 PersistentVramBuffer に 128B/インスタンスでパックして中身を検証
        PersistentVramBuffer vram = new PersistentVramBuffer(InstancedBatcher.INSTANCE_STRIDE_BYTES, 1300, (PersistentVramBuffer.Device) null);
        int written = batcher.writeInstances(snap.world(), plan, vram, 0);
        assertEquals(1201, written);

        // 先頭スロット（first ノード: 非一様スケール 2, 1, 0.5）のモデル・法線行列（逆転置 0.5, 1, 2）を確認
        assertEquals(2.0f, vram.getFloat(0, 0), 1e-5f);
        assertEquals(1.0f, vram.getFloat(0, 20), 1e-5f);
        assertEquals(0.5f, vram.getFloat(0, 40), 1e-5f);
        assertEquals(0.5f, vram.getFloat(0, 64), 1e-5f);
        assertEquals(1.0f, vram.getFloat(0, 80), 1e-5f);
        assertEquals(2.0f, vram.getFloat(0, 96), 1e-5f);
        assertEquals(0xFF336699, vram.getInt(0, 112));
        assertEquals(128 | 64 << 8 | 1 << 16, vram.getInt(0, 116), "金属らしさ・粗さ・影を受ける");
        assertEquals(0x80112233, vram.getInt(0, 120), "光る色と、4 分の 1 の強さ");
        assertEquals(0, vram.getInt(0, 124), "骨は無い");
        assertEquals(0x80FF0000, vram.getInt(1200, 112), "最後のスロットは透ける物");
    }

    /** 透けない物は、同じシェーダーの物を続けて描く（M9-13C。シェーダーの切り替えは、描く命令の費用の数倍かかる）。 */
    @Test
    void opaqueThingsOfOneShaderAreDrawnTogether() {
        Scene3DWorld world = new Scene3DWorld(42L);
        ViewportState view = TestScenes.of(world);
        view.camera().lookAt(0, 0, 10, 0, 0, 0, 0, 1, 0);
        view.camera().setPerspective((float) Math.toRadians(60.0), 1.0f, 0.5f, 100.0f);
        MaterialDesc[] looks = {world.materials().register(0xFF4477AA, 0.2f, 0.5f, 0, 0, BlendMode3D.OPAQUE, false, false),
                world.materials().register(0xFF4477AA, 0.2f, 0.5f, 0, 0, BlendMode3D.OPAQUE, false, true),
                world.materials().register(0xFF4477AA, 0.2f, 0.5f, 0x112233, 1, BlendMode3D.OPAQUE, false, true)};
        for (int i = 0; i < 60; i++) { // 形は全て別: まとめては描けない
            int n = world.arena().allocateNode();
            world.arena().setMesh(n, world.geometry().createCube(1 + i * 0.01f).meshId());
            world.arena().setMaterial(n, looks[i % 3].materialId());
        }
        ViewportSnapshot snap = view.snapshot();
        Scene3DUploadPlan plan = new Scene3DUploadPlan();
        new InstancedBatcher().preparePlan(snap.world(), snap.cameraInto(new CameraSpec(), 800, 800), plan);
        assertEquals(60, plan.batchCount());
        int changes = 0;
        for (int b = 1; b < 60; b++) if (plan.batchLook(b).kind() != plan.batchLook(b - 1).kind()) changes++;
        assertEquals(2, changes);
    }
}
