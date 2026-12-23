package io.github.bulixengine.core.paint.gpu;

import io.github.bulixengine.core.scene3d.GeometryPage;
import io.github.bulixengine.core.scene3d.MeshBuffers;
import io.github.bulixengine.core.scene3d.MeshHandle;
import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.BufferUsage;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.GpuDevice;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * 1 つの世界の形の GPU 側の写し: {@link GeometryPage} ごとに同じ大きさのバッファを持ち、送ってある表と実体の違う形の区間だけを写す
 * （費用は変わった形の大きさに比例する。形を書き換え続けても、ページが増えない間はバッファを作らない）。ページのメモリをそのまま装置のバッファの
 * CPU 側にするので、写すのは描く命令を積むとき（{@link #sync} の表は、積み終えるまで確保しておく）。
 */
final class Scene3DGeometry implements AutoCloseable {
    private final GpuDevice device;
    private final Map<GeometryPage, GpuBuffer> buffers = new IdentityHashMap<>();
    /** 送ってある表。 */
    private MeshBuffers uploaded;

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
            if (h.skin() != null) copy(h.skin().page(), h.skin().first(), h.vertexCount());
        }
        for (Iterator<Map.Entry<GeometryPage, GpuBuffer>> it = buffers.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<GeometryPage, GpuBuffer> e = it.next();
            if (now.uses(e.getKey())) continue;
            e.getValue().close();
            it.remove();
        }
        uploaded = now;
    }

    private void copy(GeometryPage page, int first, int count) {
        GpuBuffer to = buffers.get(page);
        if (to == null) {
            to = device.createBuffer(new BufferDesc(page.sizeBytes(),
                    page.isVertices() ? BufferUsage.VERTEX : page.isSkin() ? BufferUsage.RECORD : BufferUsage.INDEX), page.data());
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
        for (GpuBuffer b : buffers.values()) b.close();
        buffers.clear();
        uploaded = null;
    }
}
