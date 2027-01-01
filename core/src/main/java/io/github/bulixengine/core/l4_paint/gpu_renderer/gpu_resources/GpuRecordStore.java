package io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources;

import io.github.bulixengine.core.l1_base.primitives.gpu_buffers.GpuRecords;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.GpuDevice;
import java.util.ArrayList;
import java.util.List;

/**
 * 記録の表（変換・クリップ・効果・図形・描画順の 5 本。{@link GpuRecords}）を RHI の {@link GpuBuffer} 群として保持する。
 * {@link GpuRecords} を CPU 側の書き込み口にし、{@link #flush()} で変更範囲だけを {@link GpuBuffer#markDirty} で通知する
 * （永続マップ対応環境では転送は不要、非対応環境でも {@link GpuDevice} 側で差分だけが送られる）。
 */
public final class GpuRecordStore implements AutoCloseable {
    public final GpuRecords records;
    public final GpuBuffer transforms, clips, effects, primitives, order;
    private final OwnedResources mine = new OwnedResources();
    private final GpuBuffer[] recordBindings;
    private final boolean persistent;

    public GpuRecordStore(GpuDevice device, int transformCap, int clipCap, int effectCap, int primitiveCap) {
        this.persistent = device.caps().persistentMap();
        List<GpuBuffer> all = new ArrayList<>(5);
        try {
            this.records = new GpuRecords(transformCap, clipCap, effectCap, primitiveCap, bytes -> {
                GpuBuffer buf = mine.own(device.createBuffer(new BufferDesc(bytes, BufferUsage.RECORD)));
                all.add(buf);
                return buf;
            });
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
        this.transforms = all.get(0);
        this.clips = all.get(1);
        this.effects = all.get(2);
        this.primitives = all.get(3);
        this.order = all.get(4);
        this.recordBindings = new GpuBuffer[]{primitives, order, transforms, effects, clips};
    }

    public boolean isPersistent() {
        return persistent;
    }

    /** バインド順（{@code ShaderPrograms.RECTS} 宣言順）の 5 本の記録列配列。 */
    public GpuBuffer[] recordBindings() {
        return recordBindings;
    }

    /** CPU の書き込み範囲を RHI バッファへ通知する。 */
    public int flush() {
        return records.flush();
    }

    @Override
    public void close() {
        mine.close();
    }
}
