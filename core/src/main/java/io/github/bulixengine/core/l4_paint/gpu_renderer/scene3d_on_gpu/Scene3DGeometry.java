package io.github.bulixengine.core.l4_paint.gpu_renderer.scene3d_on_gpu;

import io.github.bulixengine.core.l1_base.scene3d.geometry.GeometryPage;
import io.github.bulixengine.core.l1_base.scene3d.material.MaterialDesc;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshBuffers;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.Scene3DSnapshot;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuOwnership;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.gpu.GpuDevice;
import java.util.IdentityHashMap;
import java.util.Map;

/**
 * 1 つの世界の形の GPU 側の写し: {@link GeometryPage} ごとに同じ大きさのバッファを持ち、送ってある表と実体の違う形の区間だけを写す
 * （費用は変わった形の大きさに比例する。形を書き換え続けても、ページが増えない間はバッファを作らない）。ページのメモリをそのまま装置のバッファの
 * CPU 側にするので、写すのは描く命令を積むとき（{@link #sync} の表は、積み終えるまで確保しておく）。
 */
final class Scene3DGeometry implements AutoCloseable {
    private final GpuDevice device;
    private final OwnedResources mine = new OwnedResources();
    private final Map<GeometryPage, GpuBuffer> buffers = new IdentityHashMap<>();
    /** 送ってある表。 */
    private MeshBuffers uploaded;
    /** 描く口を用意してある材質の表と、骨で動く形・直射の光の無い世界・ある世界の分もそうか（{@link Scene3DPipelines#ready}）。 */
    private MaterialDesc[] ready;
    private boolean skinReady, shadeReady, lightReady;
    /** 骨で動く形を送ったことがあるか。 */
    private boolean skinned;

    Scene3DGeometry(GpuDevice device) {
        this.device = device;
    }

    /** {@code now}（描き終えるまで {@link MeshBuffers#pin} してある表）の中身を GPU 側へ合わせる。 */
    void sync(MeshBuffers now) {
        if (now == uploaded) return;
        for (int id = now.nextChanged(uploaded, 0); id >= 0; id = now.nextChanged(uploaded, id + 1)) {
            MeshHandle h = now.mesh(id);
            copy(h.vertices(), h.firstVertex(), h.vertexCount());
            copy(h.indices(), h.firstIndex(), h.indexCount());
            if (h.skin() == null) continue;
            copy(h.skin().page(), h.skin().first(), h.vertexCount());
            skinned = true;
        }
        GpuOwnership.releaseIf(buffers.entrySet(), e -> !now.uses(e.getKey()), Map.Entry::getValue, mine::release);
        uploaded = now;
    }

    /** 世界 {@code world} の材質の描く口を開く（前と同じ表で、ライトの有無も同じなら、開いてある）。 */
    void ready(Scene3DSnapshot world, Scene3DPipelines pipelines) {
        if (world.materials() == ready && skinReady == skinned && shadeReady == world.mayBe(false) && lightReady == world.mayBe(true)) return;
        pipelines.ready(world, skinned);
        ready = world.materials();
        skinReady = skinned;
        shadeReady = world.mayBe(false);
        lightReady = world.mayBe(true);
    }

    private void copy(GeometryPage page, int first, int count) {
        GpuBuffer to = buffers.get(page);
        if (to == null) {
            to = mine.own(device.createBuffer(new BufferDesc(page.sizeBytes(),
                    page.isVertices() ? BufferUsage.VERTEX : page.isSkin() ? BufferUsage.RECORD : BufferUsage.INDEX), page.data()));
            buffers.put(page, to);
        }
        to.markDirty((long) first * page.stride(), (long) count * page.stride());
    }

    /** 形（無い・三角形が無いなら null）。 */
    MeshHandle mesh(int meshId) {
        MeshHandle h = uploaded.mesh(meshId);
        return h == null || h.isEmpty() ? null : h;
    }

    long bytes() {
        long sum = 0;
        for (GpuBuffer b : buffers.values()) sum += b.size();
        return sum;
    }

    GpuBuffer buffer(GeometryPage page) { return buffers.get(page); }

    @Override
    public void close() {
        buffers.clear();
        uploaded = null;
        mine.close();
    }
}
