package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.getInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.getLong;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putLong;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * CPU から書ける（host visible・coherent）Vulkan のバッファと、写し続ける番地の窓（計画書 §3.8 BX-259 ⑤ で {@link VkDevice} から分けた）。
 * 動的な UBO・転送の段・読み戻しの段・記録列のリングの 1 面に使う。
 */
public final class VkMappedBuffer implements AutoCloseable {
    private final OwnedResources names = new OwnedResources();
    public final long buffer;
    public final int capacity;
    public final ByteBuffer map;

    /** {@code sizeBytes}（16 に丸める）の用途 {@code usageFlags} のバッファを作り、0 で埋めて写しておく。 */
    static VkMappedBuffer create(VkContext ctx, VkStack stack, int sizeBytes, int usageFlags, int preferredMemProps) {
        return create(ctx, stack, sizeBytes, usageFlags, preferredMemProps, true);
    }

    /** {@code zeroed} でなければ中身を決めない（使う前に書く範囲だけを読む使い手）。 */
    static VkMappedBuffer create(VkContext ctx, VkStack stack, int sizeBytes, int usageFlags, int preferredMemProps, boolean zeroed) {
        return new VkMappedBuffer(ctx, stack, Math.max(64, (sizeBytes + 15) & ~15), usageFlags, preferredMemProps, zeroed);
    }

    private VkMappedBuffer(VkContext ctx, VkStack stack, int cap, int usageFlags, int preferredMemProps, boolean zeroed) {
        VkFunctions vk = ctx.vk;
        this.capacity = cap;
        try (VkStack s = stack.push()) {
            MemorySegment bCi = s.calloc(VkBufferCreateInfo.SIZEOF);
            putInt(bCi, VkBufferCreateInfo.sType, VK_STRUCTURE_TYPE_BUFFER_CREATE_INFO);
            putLong(bCi, VkBufferCreateInfo.size, cap);
            putInt(bCi, VkBufferCreateInfo.usage, usageFlags);
            putInt(bCi, VkBufferCreateInfo.sharingMode, VK_SHARING_MODE_EXCLUSIVE);
            this.buffer = VkNames.create(stack, names, "vkCreateBuffer", p -> vk.vkCreateBuffer(ctx.device, bCi.address(), 0L, p),
                    h -> vk.vkDestroyBuffer(ctx.device, h, 0L));

            MemorySegment req = s.calloc(VkMemoryRequirements.SIZEOF);
            vk.vkGetBufferMemoryRequirements(ctx.device, buffer, req.address());
            int types = getInt(req, VkMemoryRequirements.memoryTypeBits), writable = VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT;
            int memType = ctx.findMemoryType(types, writable, preferredMemProps);
            MemorySegment ma = s.calloc(VkMemoryAllocateInfo.SIZEOF);
            putInt(ma, VkMemoryAllocateInfo.sType, VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO);
            putLong(ma, VkMemoryAllocateInfo.allocationSize, getLong(req, VkMemoryRequirements.size));
            putInt(ma, VkMemoryAllocateInfo.memoryTypeIndex, memType);
            long mem = VkNames.create(stack, names, "vkAllocateMemory(buffer)", p -> {
                int err = vk.vkAllocateMemory(ctx.device, ma.address(), 0L, p);
                int rest = types & ~(1 << memType);
                if (err != VK_ERROR_OUT_OF_DEVICE_MEMORY || preferredMemProps == 0 || !ctx.hasMemoryType(rest, writable)) return err;
                putInt(ma, VkMemoryAllocateInfo.memoryTypeIndex, ctx.findMemoryType(rest, writable, 0)); // 望んだ置き場（多くは 256 MB）が埋まっている
                return vk.vkAllocateMemory(ctx.device, ma.address(), 0L, p);
            }, h -> vk.vkFreeMemory(ctx.device, h, 0L));
            VkContext.vkCheck(vk.vkBindBufferMemory(ctx.device, buffer, mem, 0L), "vkBindBufferMemory");
            long at = VkNames.create(stack, names, "vkMapMemory", p -> vk.vkMapMemory(ctx.device, mem, 0L, cap, 0, p),
                    h -> vk.vkUnmapMemory(ctx.device, mem));
            MemorySegment mapped = MemorySegment.ofAddress(at).reinterpret(cap);
            if (zeroed) mapped.fill((byte) 0);
            this.map = mapped.asByteBuffer().order(ByteOrder.nativeOrder());
        } catch (RuntimeException | Error e) { // 途中で失敗したら残さない
            names.closeAfter(e);
            throw e;
        }
    }

    @Override
    public void close() {
        names.close();
    }
}
