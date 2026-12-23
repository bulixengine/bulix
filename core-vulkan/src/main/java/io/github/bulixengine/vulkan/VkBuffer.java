package io.github.bulixengine.vulkan;

import io.github.bulixengine.platform.gpu.DirtyRanges;
import static io.github.bulixengine.vulkan.VkConst.*;
import static io.github.bulixengine.vulkan.VkStack.putInt;
import static io.github.bulixengine.vulkan.VkStack.putLong;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.platform.gpu.BufferDesc;
import io.github.bulixengine.platform.gpu.BufferUsage;
import io.github.bulixengine.platform.gpu.GpuBuffer;
import io.github.bulixengine.platform.gpu.ViewFormat;
import io.github.bulixengine.vulkan.VkStructs.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * {@link VkDevice} のバッファ（3 面リング）。CPU 側の写し（{@link #map}）へ書き、フレームの面へ汚れた範囲だけを写す。
 * 計画書 §3.8 M6c ⑤ で {@link VkDevice} の内側の型から分けた。
 */
final class VkBuffer implements GpuBuffer {
    final long uid;
    final BufferDesc desc;
    final ByteBuffer shadow;
    final VkMappedBuffer[] segs;
    final DirtyRanges dirty;
    final long[] floatViews;
    final long[] intViews;
    final long[] halfViews;
    final long[] rgbaFloatViews;
    final long[] rgbaIntViews;
    boolean closed;
    private final VkDevice dev;

    /** @param memory CPU 側の写しに使う呼び手のメモリ（null なら自分で確保する） */
    VkBuffer(VkDevice dev, long uid, BufferDesc desc, ByteBuffer memory, int ringSize) {
        if (desc.size() > Integer.MAX_VALUE - 128) throw new IllegalArgumentException("size: " + desc.size());
        this.dev = dev;
        this.uid = uid;
        this.desc = desc;
        int bytes = (int) desc.size();
        // 64 バイトに揃えた CPU 側の写し（0 で埋まっている）。alignedSlice は始まりを上へ、終わりを下へ 64 に揃えるので、
        // 大きさを 64 の倍数へ切り上げた上に 64 を足して確保する（切り上げないと 64 の倍数でない大きさで末尾が足りない）
        int padded = (int) ((bytes + 63L) & ~63L);
        this.shadow = memory != null ? memory : ByteBuffer.allocateDirect(padded + 64).alignedSlice(64).slice(0, bytes).order(ByteOrder.nativeOrder());

        int usageFlags = switch (desc.usage()) {
            case RECORD -> VK_BUFFER_USAGE_UNIFORM_TEXEL_BUFFER_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
            case UNIFORM -> VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT;
            case VERTEX -> VK_BUFFER_USAGE_VERTEX_BUFFER_BIT;
            case INDEX -> VK_BUFFER_USAGE_INDEX_BUFFER_BIT;
            case STAGING -> VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT;
        };
        this.segs = new VkMappedBuffer[ringSize];
        int made = 0;
        try {
            for (; made < ringSize; made++) {
                segs[made] = VkMappedBuffer.create(dev.context(), dev.stack(), bytes, usageFlags, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, memory == null);
            }
        } finally {
            if (made < ringSize) for (int i = 0; i < made; i++) segs[i].destroy(dev.context()); // 途中でメモリが尽きた: 作れた面を残さない
        }
        this.dirty = new DirtyRanges(ringSize, desc.size());
        if (memory != null) dirty.mark(0, 0);
        this.floatViews = new long[ringSize];
        this.intViews = new long[ringSize];
        this.halfViews = new long[ringSize];
        this.rgbaFloatViews = new long[ringSize];
        this.rgbaIntViews = new long[ringSize];
    }

    @Override public long size() { return desc.size(); }
    @Override public BufferUsage usage() { return desc.usage(); }
    @Override public ByteBuffer map() { return shadow; }

    @Override
    public void markDirty(long offset, long length) {
        dirty.mark(offset, length);
    }

    /** CPU 側の写しのうち面 {@code seg} に未反映の範囲（印が無ければ全体）を写す。 */
    void flushSegment(int seg) {
        long r = dirty.pending(seg);
        if (r < 0) return;
        int lo = DirtyRanges.offset(r);
        segs[seg].map.put(lo, shadow, lo, DirtyRanges.length(r));
        dirty.flushed(seg);
    }

    /** 面 {@code seg} を形式 {@code fmt} で読むテクセルバッファのビュー（作ったら持ち続ける）。 */
    long bufferView(ViewFormat fmt, int seg) {
        long[] cache = switch (fmt) {
            case FLOAT32 -> floatViews;
            case INT32 -> intViews;
            case HALF16 -> halfViews;
            case RGBA_FLOAT32 -> rgbaFloatViews;
            case RGBA_INT32 -> rgbaIntViews;
        };
        if (cache[seg] != 0L) return cache[seg];
        VkContext ctx = dev.context();
        try (VkStack s = dev.stack().push()) {
            MemorySegment ci = s.calloc(VkBufferViewCreateInfo.SIZEOF);
            putInt(ci, VkBufferViewCreateInfo.sType, VK_STRUCTURE_TYPE_BUFFER_VIEW_CREATE_INFO);
            putLong(ci, VkBufferViewCreateInfo.buffer, segs[seg].buffer);
            putInt(ci, VkBufferViewCreateInfo.format, VkPipelines.viewFormat(fmt));
            putLong(ci, VkBufferViewCreateInfo.range, VK_WHOLE_SIZE);
            MemorySegment p = s.calloc(8);
            VkContext.vkCheck(ctx.vk.vkCreateBufferView(ctx.device, ci.address(), 0L, p.address()), "vkCreateBufferView");
            cache[seg] = p.get(JAVA_LONG, 0);
            return cache[seg];
        }
    }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        dev.forget(this);
        VkMappedBuffer[] sCopy = segs.clone();
        long[][] views = {floatViews.clone(), intViews.clone(), halfViews.clone(), rgbaFloatViews.clone(), rgbaIntViews.clone()};
        VkContext ctx = dev.context();
        dev.retireOrDestroy(() -> {
            for (int i = 0; i < sCopy.length; i++) {
                for (long[] v : views) if (v[i] != 0L) ctx.vk.vkDestroyBufferView(ctx.device, v[i], 0L);
                if (sCopy[i] != null) sCopy[i].destroy(ctx);
            }
        });
    }
}
