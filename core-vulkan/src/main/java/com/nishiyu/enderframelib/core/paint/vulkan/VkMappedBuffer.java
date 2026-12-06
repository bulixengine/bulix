package com.nishiyu.enderframelib.core.paint.vulkan;

import static com.nishiyu.enderframelib.core.paint.vulkan.VkConst.*;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.getInt;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.getLong;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putInt;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putLong;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import com.nishiyu.enderframelib.core.paint.vulkan.VkStructs.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * CPU から書ける（host visible・coherent）Vulkan のバッファと、写し続ける番地の窓（計画書 §3.8 M6c ⑤ で {@link VkDevice} から分けた）。
 * 動的な UBO・転送の段・読み戻しの段・記録列のリングの 1 面に使う。
 */
final class VkMappedBuffer {
    final long buffer;
    final long memory;
    final int capacity;
    final ByteBuffer map;

    private VkMappedBuffer(long buffer, long memory, int capacity, ByteBuffer map) {
        this.buffer = buffer;
        this.memory = memory;
        this.capacity = capacity;
        this.map = map;
    }

    /** {@code sizeBytes}（16 に丸める）の用途 {@code usageFlags} のバッファを作り、0 で埋めて写しておく。 */
    static VkMappedBuffer create(VkContext ctx, VkStack stack, int sizeBytes, int usageFlags, int preferredMemProps) {
        int cap = Math.max(64, (sizeBytes + 15) & ~15);
        VkFunctions vk = ctx.vk;
        try (VkStack s = stack.push()) {
            MemorySegment bCi = s.calloc(VkBufferCreateInfo.SIZEOF);
            putInt(bCi, VkBufferCreateInfo.sType, VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO);
            putLong(bCi, VkBufferCreateInfo.size, cap);
            putInt(bCi, VkBufferCreateInfo.usage, usageFlags);
            putInt(bCi, VkBufferCreateInfo.sharingMode, VK_SHARING_MODE_EXCLUSIVE);
            MemorySegment p = s.calloc(8);
            VkContext.vkCheck(vk.vkCreateBuffer(ctx.device, bCi.address(), 0L, p.address()), "vkCreateBuffer");
            long buf = p.get(JAVA_LONG, 0);

            MemorySegment req = s.calloc(VkMemoryRequirements.SIZEOF);
            vk.vkGetBufferMemoryRequirements(ctx.device, buf, req.address());
            int memType = ctx.findMemoryType(getInt(req, VkMemoryRequirements.memoryTypeBits),
                    VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT, preferredMemProps);
            MemorySegment ma = s.calloc(VkMemoryAllocateInfo.SIZEOF);
            putInt(ma, VkMemoryAllocateInfo.sType, VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO);
            putLong(ma, VkMemoryAllocateInfo.allocationSize, getLong(req, VkMemoryRequirements.size));
            putInt(ma, VkMemoryAllocateInfo.memoryTypeIndex, memType);
            VkContext.vkCheck(vk.vkAllocateMemory(ctx.device, ma.address(), 0L, p.address()), "vkAllocateMemory(buffer)");
            long mem = p.get(JAVA_LONG, 0);
            VkContext.vkCheck(vk.vkBindBufferMemory(ctx.device, buf, mem, 0L), "vkBindBufferMemory");

            VkContext.vkCheck(vk.vkMapMemory(ctx.device, mem, 0L, cap, 0, p.address()), "vkMapMemory");
            MemorySegment mapped = MemorySegment.ofAddress(p.get(JAVA_LONG, 0)).reinterpret(cap);
            mapped.fill((byte) 0);
            return new VkMappedBuffer(buf, mem, cap, mapped.asByteBuffer().order(ByteOrder.nativeOrder()));
        }
    }

    void destroy(VkContext ctx) {
        VkFunctions vk = ctx.vk;
        vk.vkUnmapMemory(ctx.device, memory);
        vk.vkDestroyBuffer(ctx.device, buffer, 0L);
        vk.vkFreeMemory(ctx.device, memory, 0L);
    }
}
