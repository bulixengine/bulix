package io.github.bulixengine.gl;

import static io.github.bulixengine.gl.Gl.*;

import io.github.bulixengine.spi.gpu.GpuBuffer;
import io.github.bulixengine.spi.gpu.description.BufferDesc;
import io.github.bulixengine.spi.gpu.description.BufferUsage;
import io.github.bulixengine.spi.gpu.description.DirtyRanges;
import io.github.bulixengine.spi.gpu.description.ViewFormat;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * {@link GlDevice} のバッファ（BX-389 で {@link GlDevice} から分けた）: CPU 側の写しと、GL のバッファ（永続マップなら面の数、そうでなければ 1 本）、
 * シェーダーが読む形ごとのバッファのテクスチャを持つ。GL の名前は {@link #names} が持ち、装置がその持ち主になる: このバッファを閉じても、
 * 装置を閉じても、同じ 1 つの一覧を 1 度だけ閉じる。
 */
final class GlBuffer implements GpuBuffer {
    private static final int PERSISTENT_FLAGS = GL_MAP_WRITE_BIT | GL_MAP_PERSISTENT_BIT | GL_MAP_COHERENT_BIT;
    private static final int FORMATS = ViewFormat.values().length;

    private final GlDevice device;
    private final GlApi gl;
    private final BufferDesc desc;
    private final ByteBuffer shadow;
    private final DirtyRanges dirty;
    /** 永続マップの面（永続でなければ null）。 */
    private final ByteBuffer[] maps;
    /** 読む形 × 面ごとのバッファのテクスチャ（初めて結ぶときに作る。無ければ 0）。 */
    private final int[] views;
    /** 面ごとの GL のバッファ。 */
    final int[] buffers;
    final boolean persistent;
    /** このバッファの GL の名前（装置が持ち主）。 */
    final OwnedResources names;
    int lastFlushedSeg;

    /**
     * @param memory CPU 側の写しに使う呼び手のメモリ（null なら自分で確保する）
     * @param ring   永続マップの面の数（0 なら使わない。写せなければ 1 本のバッファにする）
     */
    GlBuffer(GlDevice device, GlApi gl, BufferDesc desc, ByteBuffer memory, int ring) {
        if (desc.size() > Integer.MAX_VALUE - 64) throw new IllegalArgumentException("size: " + desc.size());
        this.device = device;
        this.gl = gl;
        this.desc = desc;
        int bytes = (int) desc.size();
        ByteBuffer raw = memory != null ? memory : direct(bytes + 64);
        this.shadow = memory != null ? memory : raw.slice((64 - raw.alignmentOffset(0, 64)) & 63, bytes).order(ByteOrder.nativeOrder());

        int[] ids = new int[Math.max(1, ring)];
        ByteBuffer[] mapped = ring > 0 ? new ByteBuffer[ring] : null;
        OwnedResources made = new OwnedResources();
        try {
            int prev = gl.glGetInteger(GL_ARRAY_BUFFER_BINDING);
            try {
                if (mapped != null && !map(made, ids, mapped, bytes)) { // 写せないドライバ: 作った面を捨てて 1 本にする
                    made.close();
                    made = new OwnedResources();
                    ids = new int[1];
                    mapped = null;
                }
                if (mapped == null) {
                    gl.glBindBuffer(GL_ARRAY_BUFFER, ids[0] = name(made));
                    if (memory != null) gl.glBufferData(GL_ARRAY_BUFFER, bytes, GL_DYNAMIC_DRAW); // 印の付いた範囲だけを後で送る
                    else gl.glBufferData(GL_ARRAY_BUFFER, shadow.duplicate(), GL_DYNAMIC_DRAW);
                }
            } finally {
                gl.glBindBuffer(GL_ARRAY_BUFFER, prev);
            }
        } catch (RuntimeException | Error e) {
            made.closeAfter(e);
            throw e;
        }
        this.names = made;
        this.buffers = ids;
        this.maps = mapped;
        this.persistent = mapped != null;
        this.dirty = new DirtyRanges(ids.length, desc.size());
        if (memory != null) dirty.mark(0, 0);
        this.views = new int[FORMATS * ids.length];
    }

    private static ByteBuffer direct(int bytes) {
        return ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder());
    }

    /** 面を全て永続マップで作る。ドライバが写せなければ false（それまでに作った面は {@code made} にある）。 */
    private boolean map(OwnedResources made, int[] ids, ByteBuffer[] mapped, int bytes) {
        for (int i = 0; i < ids.length; i++) {
            gl.glBindBuffer(GL_ARRAY_BUFFER, ids[i] = name(made));
            gl.glBufferStorage(GL_ARRAY_BUFFER, bytes, PERSISTENT_FLAGS);
            ByteBuffer m = gl.glMapBufferRange(GL_ARRAY_BUFFER, 0, bytes, PERSISTENT_FLAGS);
            if (m == null) return false;
            for (int k = 0; k < bytes; k++) m.put(k, (byte) 0);
            mapped[i] = m;
        }
        return true;
    }

    /** GL のバッファを 1 本作る。消すと写し（永続マップ）も GL が外し、番号は次のバッファが使い回す: 頂点の配列の結びつきを先に忘れる。 */
    private int name(OwnedResources made) {
        int id = GlNames.buffer(gl, made);
        made.own(() -> device.forgetMesh(id));
        return id;
    }

    @Override
    public void markDirty(long offset, long length) {
        dirty.mark(offset, length);
    }

    /** まだ写していない範囲を GPU の側へ写す（フレームの間だけ: {@code GL_ARRAY_BUFFER} の結び付けはフレームの終わりが戻す）。 */
    void flushSegment(int cur) {
        int seg = persistent ? cur : 0;
        long r = dirty.pending(seg);
        if (r < 0) return;
        int offset = DirtyRanges.offset(r), length = DirtyRanges.length(r);
        if (persistent) {
            maps[seg].put(offset, shadow, offset, length);
        } else {
            gl.glBindBuffer(GL_ARRAY_BUFFER, buffers[seg]);
            ByteBuffer view = shadow.duplicate().order(shadow.order());
            view.limit(offset + length).position(offset);
            gl.glBufferSubData(GL_ARRAY_BUFFER, offset, view);
        }
        dirty.flushed(seg);
        lastFlushedSeg = seg;
    }

    /** 形 {@code format} で読むテクスチャをユニット {@code unit} へ結ぶ（ユニットの元の結び付けは、呼び手がフレームの状態に覚えてある）。 */
    void bindView(int unit, ViewFormat format, int cur) {
        int seg = persistent ? cur : 0;
        int slot = format.ordinal() * buffers.length + seg;
        gl.glActiveTexture(GL_TEXTURE0 + unit);
        if (views[slot] != 0) gl.glBindTexture(GL_TEXTURE_BUFFER, views[slot]);
        else views[slot] = newView(internalFormat(format), seg);
    }

    private static int internalFormat(ViewFormat format) {
        return switch (format) {
            case FLOAT32 -> GL_R32F;
            case INT32 -> GL_R32I;
            case HALF16 -> GL_R16F;
            case RGBA_FLOAT32 -> GL_RGBA32F;
            case RGBA_INT32 -> GL_RGBA32I;
        };
    }

    /** 今のユニットに結んだバッファのテクスチャを作る。 */
    private int newView(int internalFormat, int seg) {
        OwnedResources made = new OwnedResources();
        try {
            int tex = GlNames.texture(gl, made);
            gl.glBindTexture(GL_TEXTURE_BUFFER, tex);
            gl.glTexBuffer(GL_TEXTURE_BUFFER, internalFormat, buffers[seg]);
            names.own(made);
            return tex;
        } catch (RuntimeException | Error e) {
            made.closeAfter(e);
            throw e;
        }
    }

    @Override public long size() { return desc.size(); }
    @Override public BufferUsage usage() { return desc.usage(); }
    @Override public ByteBuffer map() { return shadow; }

    @Override
    public void close() {
        device.closed(this);
    }
}
