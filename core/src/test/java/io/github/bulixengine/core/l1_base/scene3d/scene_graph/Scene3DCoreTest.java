package io.github.bulixengine.core.l1_base.scene3d.scene_graph;

import io.github.bulixengine.core.l1_base.scene3d.ViewportState;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.InstancedBatcher;
import io.github.bulixengine.core.l1_base.scene3d.draw_batches.Scene3DUploadPlan;
import io.github.bulixengine.core.l1_base.scene3d.geometry.GeometryPool;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.BlendMode3D;
import io.github.bulixengine.core.l1_base.scene3d.scene_settings.CameraSpec;
import io.github.bulixengine.test_support.page_samples.TestScenes;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.PersistentVramBuffer;
import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.shader_sources.Scene3DKind;
import io.github.bulixengine.test_support.page_samples.TestScenes;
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

        ViewportSnapshot snap = worldView.snapshot(); // 論理の側の写し（BX-248B）。描画の側はこれをカリングしてまとめる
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

    /** 透けない物は、同じシェーダーの物を続けて描く（BX-405C。シェーダーの切り替えは、描く命令の費用の数倍かかる）。 */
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
        for (int b = 1; b < 60; b++) if (snap.world().kind(plan.batchLook(b)) != snap.world().kind(plan.batchLook(b - 1))) changes++;
        assertEquals(2, changes);
    }

    /** 形が 1 つと、材質 {@code looks} を順に使う {@code count} 個（奥から手前へ）の計画。{@code sun} は主ライトの強さ（環境光はいつもある）。 */
    private static Scene3DUploadPlan row(Scene3DWorld world, int count, float sun, boolean oneShape, MaterialDesc... looks) {
        ViewportState view = TestScenes.of(world);
        view.camera().lookAt(0, 0, 100, 0, 0, 0, 0, 1, 0);
        view.camera().setPerspective((float) Math.toRadians(60.0), 1.0f, 0.5f, 200.0f);
        world.light().setAmbient(1, 1, 1);
        world.light().setColor(1, 1, 1, sun);
        int cube = world.geometry().createCube(1).meshId();
        for (int i = 0; i < count; i++) {
            int n = world.arena().allocateNode();
            world.arena().setPosition(n, 0, 0, i);
            world.arena().setMesh(n, oneShape ? cube : world.geometry().createCube(1 + i * 0.01f).meshId());
            world.arena().setMaterial(n, looks[i % looks.length].materialId());
        }
        ViewportSnapshot snap = view.snapshot();
        Scene3DUploadPlan plan = new Scene3DUploadPlan();
        new InstancedBatcher().preparePlan(snap.world(), snap.cameraInto(new CameraSpec(), 800, 800), plan);
        assertEquals(count, plan.instanceCount());
        return plan;
    }

    private static int shaderChanges(Scene3DWorld world, Scene3DUploadPlan plan) {
        int changes = 0;
        for (int b = 1; b < plan.batchCount(); b++) if (world.snapshot().kind(plan.batchLook(b)) != world.snapshot().kind(plan.batchLook(b - 1))) changes++;
        return changes;
    }

    /** 直射の光が無いとき、軽いシェーダーで描けるのは、面の向きに色が依らない材質だけ（BX-405D）。 */
    @Test
    void theShaderOfAMaterialDependsOnTheLightsOfTheWorld() {
        for (BlendMode3D mode : new BlendMode3D[] {BlendMode3D.OPAQUE, BlendMode3D.MASK, BlendMode3D.TRANSPARENT}) {
            Scene3DWorld world = new Scene3DWorld(42L);
            MaterialDesc matte = world.materials().register(-1, 1, 1, 0, 0, mode, false, false), glowing = world.materials().register(-1, 0, 1, 0x112233, 1, mode, false, false),
                    unlit = world.materials().register(-1, 0, 0.5f, 0, 0, mode, false, true), lamp = world.materials().register(-1, 0, 0.5f, 0x112233, 1, mode, false, true);
            assertEquals(Scene3DKind.LIT, world.snapshot().kind(matte), "ライトを置かない世界は、既定のライトで照らす");
            world.light().setColor(1, 1, 1, 0);
            boolean glass = mode == BlendMode3D.TRANSPARENT; // 透ける物は、最も重い物にそろえる
            assertEquals(glass ? Scene3DKind.GLOW : Scene3DKind.MATTE, world.snapshot().kind(matte));
            assertEquals(Scene3DKind.GLOW, world.snapshot().kind(glowing));
            assertEquals(Scene3DKind.PLAIN, world.snapshot().kind(unlit));
            assertEquals(Scene3DKind.GLOW, world.snapshot().kind(lamp));
            MaterialDesc shiny = world.materials().register(-1, 0, 0.99f, 0, 0, mode, false, false), nearly = world.materials().register(-1, 0, 0.999f, 0, 0, mode, false, false);
            world.light().setAmbient(1, 1, 1);
            assertEquals(Scene3DKind.LIT, world.snapshot().kind(shiny), "照り返しが見る向きで変わる");
            assertEquals(glass ? Scene3DKind.LIT : Scene3DKind.MATTE, world.snapshot().kind(nearly), "8 bit では粗さ 1");
            assertEquals(glass ? Scene3DKind.LIT : Scene3DKind.MATTE, world.snapshot().kind(matte));
            world.light().addPoint(0, 0, 0, 0, 0, 0, 5, 5);
            assertEquals(glass ? Scene3DKind.LIT : Scene3DKind.MATTE, world.snapshot().kind(matte), "黒い光は無いのと同じ");
            world.light().addPoint(0, 0, 0, 0, 0.1f, 0, 5, 5);
            for (MaterialDesc m : new MaterialDesc[] {matte, glowing, shiny}) assertEquals(Scene3DKind.LIT, world.snapshot().kind(m));
            assertEquals(Scene3DKind.PLAIN, world.snapshot().kind(unlit));
        }
    }

    /** 透ける物は奥から描くので、粗さや光る色の違う物が 1 つおきに並んでも、照明を受ける物どうしではシェーダーを切り替えない（切り替えは 1 回 4 µs 以上かかる）。 */
    @Test
    void seeThroughThingsUnderLightDoNotSwitchShadersOneByOne() {
        for (float sun : new float[] {0, 1}) {
            Scene3DWorld world = new Scene3DWorld(42L);
            MaterialDesc[] looks = {world.materials().register(0x80FFFFFF, 1, 1, 0, 0, BlendMode3D.TRANSPARENT, false, false),
                    world.materials().register(0x80FFFFFF, 0, 0.5f, 0, 0, BlendMode3D.TRANSPARENT, false, false),
                    world.materials().register(0x80FFFFFF, 0, 1, 0x112233, 1, BlendMode3D.TRANSPARENT, false, false)};
            assertEquals(0, shaderChanges(world, row(world, 60, sun, false, looks)), "主ライト " + sun);
        }
    }

    /** 粗さだけが違う同じ形の物は、直射の光があれば 1 回、無くてもシェーダーごとの 2 回の命令で描ける。 */
    @Test
    void thingsThatDifferOnlyInRoughnessAreStillDrawnTogether() {
        for (float sun : new float[] {0, 1}) {
            Scene3DWorld world = new Scene3DWorld(42L);
            MaterialDesc[] looks = {world.materials().register(-1, 1, 1, 0, 0, BlendMode3D.OPAQUE, false, false), world.materials().register(-1, 0, 0.5f, 0, 0, BlendMode3D.OPAQUE, false, false),
                    world.materials().register(-1, 0, 1, 0, 0, BlendMode3D.OPAQUE, false, false)};
            assertEquals(sun == 0 ? 2 : 1, row(world, 60, sun, true, looks).batchCount(), "主ライト " + sun);
        }
    }
}
