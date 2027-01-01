package io.github.bulixengine.core.l4_paint.gpu_renderer.scene3d_on_gpu;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.RecordingGpuDevice;
import io.github.bulixengine.core.l1_base.scene3d.geometry.GeometryPool;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshBuffers;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshHandle;
import io.github.bulixengine.core.l1_base.scene3d.geometry.MeshSource;
import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuDevice;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import org.junit.jupiter.api.Test;

/** BX-213I: 形の GPU への送り込みは、変わった形の大きさに比例する。 */
class Scene3DGeometryTest {
    private long sent;
    private int created, closed;

    private final class Counting implements GpuBuffer {
        private final GpuBuffer to;
        /** 印の付いた範囲だけを写した、GPU 側の中身。 */
        final ByteBuffer gpu;

        Counting(GpuBuffer to) {
            this.to = to;
            this.gpu = ByteBuffer.allocate((int) to.size()).order(ByteOrder.nativeOrder());
        }

        @Override public long size() { return to.size(); }
        @Override public BufferUsage usage() { return to.usage(); }
        @Override public ByteBuffer map() { return to.map(); }
        @Override public void markDirty(long offset, long length) {
            sent += length;
            gpu.put((int) offset, to.map(), (int) offset, (int) length);
        }
        @Override public void close() { closed++; }
    }

    /** {@link RecordingGpuDevice} に、バッファの数と送ったバイト数の計測を足した装置。 */
    private GpuDevice device() {
        RecordingGpuDevice real = new RecordingGpuDevice();
        return (GpuDevice) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] {GpuDevice.class}, (p, m, args) -> {
            if (m.getName().equals("createBuffer")) {
                created++;
                assertEquals(2, args.length, "形はページのメモリをそのまま装置へ渡す（写しを別に持たない）");
                return new Counting(real.createBuffer((BufferDesc) args[0], (ByteBuffer) args[1]));
            }
            try {
                return m.invoke(real, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        });
    }

    private static MeshSource strip(int n, float x) {
        float[] p = new float[n * 3];
        for (int i = 0; i < p.length; i += 3) p[i] = x;
        return new MeshSource(p, new float[n * 3], null, null, 4, null, null, n, n);
    }

    private static long bytes(MeshHandle h) {
        return (long) h.vertexCount() * GeometryPool.VERTEX_STRIDE_BYTES + (long) h.indexCount() * GeometryPool.INDEX_STRIDE_BYTES;
    }

    private long sync(Scene3DGeometry g, GeometryPool pool) {
        long before = sent;
        MeshBuffers t = pool.buffers();
        assertTrue(t.pin());
        g.sync(t);
        for (int id = t.nextChanged(null, 0); id >= 0; id = t.nextChanged(null, id + 1)) { // GPU 側の中身 = 論理の側の中身
            MeshHandle h = g.mesh(id);
            int n = h.vertexCount() * GeometryPool.VERTEX_STRIDE_BYTES;
            assertEquals(h.vertices().data().slice(h.vertexAt(0), n), ((Counting) g.buffer(h.vertices())).gpu.slice(h.vertexAt(0), n), "形 " + id);
        }
        t.unpin();
        return sent - before;
    }

    @Test
    void onlyTheChangedShapeIsSent() {
        GeometryPool pool = new GeometryPool();
        long all = 0;
        for (int i = 0; i < 200; i++) all += bytes(pool.register(strip(600, i)));
        try (Scene3DGeometry g = new Scene3DGeometry(device())) {
            assertEquals(all, sync(g, pool));
            assertEquals(0, sync(g, pool), "変わらなければ何も送らない");
            int made = created;
            for (int i = 0; i < 50; i++) {
                MeshHandle h = pool.replace(i * 7 % 200, strip(570 + i % 30 / 3 * 3, -i));
                assertEquals(bytes(h), sync(g, pool), "書き換えた 1 つの形だけ");
            }
            assertTrue(created <= made + 2, "書き換えてもバッファを作り続けない: " + made + " → " + created);
            MeshHandle added = pool.register(strip(30, 1));
            assertEquals(bytes(added), sync(g, pool));
            assertNull(g.mesh(pool.register(strip(0, 0)).meshId() + 1));
            assertEquals(0, sync(g, pool), "空の形は送らない");
        }
        assertEquals(created, closed, "閉じ忘れが無い");
    }

    @Test
    void buffersOfDroppedPagesAreReleased() {
        GeometryPool pool = new GeometryPool() ;
        try (Scene3DGeometry g = new Scene3DGeometry(device())) {
            int small = pool.register(strip(30, 0)).meshId(), big = pool.register(strip(90000, 1)).meshId();
            sync(g, pool);
            int open = created - closed;
            pool.replace(big, strip(3, 1));
            for (int i = 0; i < 4; i++) {
                pool.replace(small, strip(30, i));
                sync(g, pool);
            }
            assertEquals(open - 2, created - closed, "大きな形の専用のページを捨てたら、GPU 側も手放す");
        }
        assertEquals(created, closed);
    }
}
