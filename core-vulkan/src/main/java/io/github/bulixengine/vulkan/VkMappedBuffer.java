package io.github.bulixengine.vulkan;

import static io.github.bulixengine.vulkan.VkConst.*;
import static io.github.bulixengine.vulkan.VkStack.getInt;
import static io.github.bulixengine.vulkan.VkStack.getLong;
import static io.github.bulixengine.vulkan.VkStack.putInt;
import static io.github.bulixengine.vulkan.VkStack.putLong;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.vulkan.VkStructs.*;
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
        return create(ctx, stack, sizeBytes, usageFlags, preferredMemProps, true);
    }

    /** {@code zeroed} でなければ中身を決めない（使う前に書く範囲だけを読む使い手）。 */
    static VkMappedBuffer create(VkContext ctx, VkStack stack, int sizeBytes, int usageFlags, int preferredMemProps, boolean zeroed) {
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

            long mem = 0L;
            try {
                MemorySegment req = s.calloc(VkMemoryRequirements.SIZEOF);
                vk.vkGetBufferMemoryRequirements(ctx.device, buf, req.address());
                int types = getInt(req, VkMemoryRequirements.memoryTypeBits), writable = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
                int memType = ctx.findMemoryType(types, writable, preferredMemProps);
                MemorySegment ma = s.calloc(VkMemoryAllocateInfo.SIZEOF);
                putInt(ma, VkMemoryAllocateInfo.sType, VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO);
                putLong(ma, VkMemoryAllocateInfo.allocationSize, getLong(req, VkMemoryRequirements.size));
                putInt(ma, VkMemoryAllocateInfo.memoryTypeIndex, memType);
                int err = vk.vkAllocateMemory(ctx.device, ma.address(), 0L, p.address());
                int rest = types & ~(1 << memType);
                if (err == VK_ERROR_OUT_OF_DEVICE_MEMORY && preferredMemProps != 0 && ctx.hasMemoryType(rest, writable)) {
                    putInt(ma, VkMemoryAllocateInfo.memoryTypeIndex, ctx.findMemoryType(rest, writable, 0)); // 望んだ置き場（多くは 256 MB）が埋まっている
                    err = vk.vkAllocateMemory(ctx.device, ma.address(), 0L, p.address());
                }
                VkContext.vkCheck(err, "vkAllocateMemory(buffer)");
                mem = p.get(JAVA_LONG, 0);
                VkContext.vkCheck(vk.vkBindBufferMemory(ctx.device, buf, mem, 0L), "vkBindBufferMemory");

                VkContext.vkCheck(vk.vkMapMemory(ctx.device, mem, 0L, cap, 0, p.address()), "vkMapMemory");
                MemorySegment mapped = MemorySegment.ofAddress(p.get(JAVA_LONG, 0)).reinterpret(cap);
                if (zeroed) mapped.fill((byte) 0);
                VkMappedBuffer done = new VkMappedBuffer(buf, mem, cap, mapped.asByteBuffer().order(ByteOrder.nativeOrder()));
                buf = mem = 0L;
                return done;
            } finally { // 途中で失敗したら残さない
                if (buf != 0L) vk.vkDestroyBuffer(ctx.device, buf, 0L);
                if (mem != 0L) vk.vkFreeMemory(ctx.device, mem, 0L);
            }
        }
    }

    void destroy(VkContext ctx) {
        VkFunctions vk = ctx.vk;
        vk.vkUnmapMemory(ctx.device, memory);
        vk.vkDestroyBuffer(ctx.device, buffer, 0L);
        vk.vkFreeMemory(ctx.device, memory, 0L);
    }
}
