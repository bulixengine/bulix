package com.nishiyu.enderframelib.core.paint.vulkan;

import static com.nishiyu.enderframelib.core.paint.vulkan.VkConst.*;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putInt;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putLong;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.BufferDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.BufferUsage;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuBuffer;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.ViewFormat;
import com.nishiyu.enderframelib.core.paint.vulkan.VkStructs.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;

/**
 * {@link VkDevice} のバッファ（3 面リング）。CPU 側の写し（{@link #map}）へ書き、フレームの面へ汚れた範囲だけを写す。
 * 計画書 §3.8 M6c ⑤ で {@link VkDevice} の内側の型から分けた。
 */
final class VkBuffer implements GpuBuffer {
    final long uid;
    final BufferDesc desc;
    final ByteBuffer shadow;
    final VkMappedBuffer[] segs;
    final int[] dirtyLo;
    final int[] dirtyHi;
    final long[] floatViews;
    final long[] intViews;
    final long[] halfViews;
    final long[] rgbaFloatViews;
    final long[] rgbaIntViews;
    boolean explicitDirty;
    boolean closed;
    private final VkDevice dev;

    VkBuffer(VkDevice dev, long uid, BufferDesc desc, int ringSize) {
        if (desc.size() > Integer.MAX_VALUE - 128) throw new IllegalArgumentException("size: " + desc.size());
        this.dev = dev;
        this.uid = uid;
        this.desc = desc;
        int bytes = (int) desc.size();
        // 64 バイトに揃えた CPU 側の写し（0 で埋まっている）。alignedSlice は始まりを上へ、終わりを下へ 64 に揃えるので、
        // 大きさを 64 の倍数へ切り上げた上に 64 を足して確保する（切り上げないと 64 の倍数でない大きさで末尾が足りない）
        int padded = (int) ((bytes + 63L) & ~63L);
        this.shadow = ByteBuffer.allocateDirect(padded + 64).alignedSlice(64).slice(0, bytes).order(ByteOrder.nativeOrder());

        int usageFlags = switch (desc.usage()) {
            case RECORD -> VK_BUFFER_USAGE_UNIFORM_TEXEL_BUFFER_BIT | VK_BUFFER_USAGE_STORAGE_BUFFER_BIT;
            case UNIFORM -> VK_BUFFER_USAGE_UNIFORM_BUFFER_BIT;
            case VERTEX -> VK_BUFFER_USAGE_VERTEX_BUFFER_BIT;
            case INDEX -> VK_BUFFER_USAGE_INDEX_BUFFER_BIT;
            case STAGING -> VK_BUFFER_USAGE_TRANSFER_SRC_BIT | VK_BUFFER_USAGE_TRANSFER_DST_BIT;
        };
        this.segs = new VkMappedBuffer[ringSize];
        for (int i = 0; i < ringSize; i++) {
            this.segs[i] = VkMappedBuffer.create(dev.context(), dev.stack(), bytes, usageFlags, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
        }
        this.dirtyLo = new int[ringSize];
        this.dirtyHi = new int[ringSize];
        Arrays.fill(this.dirtyLo, Integer.MAX_VALUE);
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
        if (offset < 0 || length < 0 || offset + length > desc.size()) {
            throw new IllegalArgumentException("dirty range out of bounds: " + offset + " + " + length + " > " + desc.size());
        }
        explicitDirty = true;
        if (length == 0) return;
        int lo = (int) offset;
        int hi = (int) (offset + length);
        for (int s = 0; s < segs.length; s++) {
            if (lo < dirtyLo[s]) dirtyLo[s] = lo;
            if (hi > dirtyHi[s]) dirtyHi[s] = hi;
        }
    }

    /** CPU 側の写しのうち面 {@code seg} に未反映の範囲（印が無ければ全体）を写す。 */
    void flushSegment(int seg) {
        if (!explicitDirty) {
            segs[seg].map.put(0, shadow, 0, (int) desc.size());
            return;
        }
        int lo = dirtyLo[seg], hi = dirtyHi[seg];
        if (hi <= lo) return;
        segs[seg].map.put(lo, shadow, lo, hi - lo);
        dirtyLo[seg] = Integer.MAX_VALUE;
        dirtyHi[seg] = 0;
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
