package com.nishiyu.enderframelib.core.paint.gpu;

import com.nishiyu.enderframelib.core.kernel.gpu.GpuRecords;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.BufferDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.BufferUsage;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuBuffer;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuDevice;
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
    private final List<GpuBuffer> all = new ArrayList<>(5);
    private final GpuBuffer[] recordBindings;
    private final boolean persistent;

    public GpuRecordStore(GpuDevice device, int transformCap, int clipCap, int effectCap, int primitiveCap) {
        this.persistent = device.caps().persistentMap();
        this.records = new GpuRecords(transformCap, clipCap, effectCap, primitiveCap, bytes -> {
            GpuBuffer buf = device.createBuffer(new BufferDesc(bytes, BufferUsage.RECORD));
            all.add(buf);
            return buf;
        });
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
        for (GpuBuffer b : all) {
            b.close();
        }
        all.clear();
    }
}
