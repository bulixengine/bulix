package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putLong;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putPtr;

import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.lang.foreign.MemorySegment;

/**
 * コマンドバッファへ書く共通の命令（計画書 §3.8 BX-259 ⑤ で {@link VkDevice} から分けた）: 記録の始め・画像の配置の移り（バリア）・
 * 提出。構造体は {@link VkStack} に置く。
 */
public final class VkCommands {
    private final VkFunctions vk;
    private final VkStack stack;
    private final long device;
    private final long queue;
    private final int family;
    /** 装置のキューの鍵（{@link VkContext#queueLock}）。 */
    private final Object queueLock;

    VkCommands(VkContext ctx, VkStack stack) {
        this.queueLock = ctx.queueLock;
        this.vk = ctx.vk;
        this.stack = stack;
        this.device = ctx.device;
        this.queue = ctx.graphicsQueue;
        this.family = ctx.graphicsQueueFamily;
    }

    /** コマンドプールを作る（{@code owner} が持つ）。 */
    public long pool(OwnedResources owner) {
        try (VkStack s = stack.push()) {
            MemorySegment ci = s.calloc(VkCommandPoolCreateInfo.SIZEOF);
            putInt(ci, VkCommandPoolCreateInfo.sType, VK_STRUCTURE_TYPE_COMMAND_POOL_CREATE_INFO);
            putInt(ci, VkCommandPoolCreateInfo.flags, VK_COMMAND_POOL_CREATE_RESET_COMMAND_BUFFER_BIT);
            putInt(ci, VkCommandPoolCreateInfo.queueFamilyIndex, family);
            return VkNames.create(stack, owner, "vkCreateCommandPool", p -> vk.vkCreateCommandPool(device, ci.address(), 0L, p),
                    h -> vk.vkDestroyCommandPool(device, h, 0L));
        }
    }

    /** 合図していないフェンスを作る（{@code owner} が持つ）。 */
    public long fence(OwnedResources owner) {
        try (VkStack s = stack.push()) {
            MemorySegment ci = s.calloc(VkFenceCreateInfo.SIZEOF);
            putInt(ci, VkFenceCreateInfo.sType, VK_STRUCTURE_TYPE_FENCE_CREATE_INFO);
            return VkNames.create(stack, owner, "vkCreateFence", p -> vk.vkCreateFence(device, ci.address(), 0L, p),
                    h -> vk.vkDestroyFence(device, h, 0L));
        }
    }

    /** セマフォを作る（{@code owner} が持つ）。 */
    public long semaphore(OwnedResources owner) {
        try (VkStack s = stack.push()) {
            MemorySegment ci = s.calloc(VkSemaphoreCreateInfo.SIZEOF);
            putInt(ci, VkSemaphoreCreateInfo.sType, VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO);
            return VkNames.create(stack, owner, "vkCreateSemaphore", p -> vk.vkCreateSemaphore(device, ci.address(), 0L, p),
                    h -> vk.vkDestroySemaphore(device, h, 0L));
        }
    }

    /** 1 度だけ提出する記録を始める。 */
    public void begin(long cmd) {
        try (VkStack s = stack.push()) {
            MemorySegment bi = s.calloc(VkCommandBufferBeginInfo.SIZEOF);
            putInt(bi, VkCommandBufferBeginInfo.sType, VK_STRUCTURE_TYPE_COMMAND_BUFFER_BEGIN_INFO);
            putInt(bi, VkCommandBufferBeginInfo.flags, VK_COMMAND_BUFFER_USAGE_ONE_TIME_SUBMIT_BIT);
            VkContext.vkCheck(vk.vkBeginCommandBuffer(cmd, bi.address()), "vkBeginCommandBuffer");
        }
    }

    /** 画像 {@code image} の配置を {@code oldLayout} から {@code newLayout} へ移すバリア（同じなら何もしない）。 */
    public void barrier(long cmd, long image, int aspectMask, int oldLayout, int newLayout,
                 int srcStage, int dstStage, int srcAccess, int dstAccess) {
        if (oldLayout == newLayout) return;
        try (VkStack s = stack.push()) {
            MemorySegment b = s.calloc(VkImageMemoryBarrier.SIZEOF);
            putInt(b, VkImageMemoryBarrier.sType, VK_STRUCTURE_TYPE_IMAGE_MEMORY_BARRIER);
            putInt(b, VkImageMemoryBarrier.srcAccessMask, srcAccess);
            putInt(b, VkImageMemoryBarrier.dstAccessMask, dstAccess);
            putInt(b, VkImageMemoryBarrier.oldLayout, oldLayout);
            putInt(b, VkImageMemoryBarrier.newLayout, newLayout);
            putInt(b, VkImageMemoryBarrier.srcQueueFamilyIndex, VK_QUEUE_FAMILY_IGNORED);
            putInt(b, VkImageMemoryBarrier.dstQueueFamilyIndex, VK_QUEUE_FAMILY_IGNORED);
            putLong(b, VkImageMemoryBarrier.image, image);
            subresourceRange(b, VkImageMemoryBarrier.subresourceRange, aspectMask);
            vk.vkCmdPipelineBarrier(cmd, srcStage, dstStage, 0, 0, 0L, 0, 0L, 1, b.address());
        }
    }

    /** 記録を閉じて {@code queue} へ出す（{@code fence}・{@code waitSem}・{@code signalSem} は 0 なら使わない）。{@code fence} は出す前に戻す。 */
    public void endAndSubmit(long cmd, long fence, long waitSem, int waitStage, long signalSem) {
        VkContext.vkCheck(vk.vkEndCommandBuffer(cmd), "vkEndCommandBuffer");
        try (VkStack s = stack.push()) {
            MemorySegment si = s.calloc(VkSubmitInfo.SIZEOF);
            putInt(si, VkSubmitInfo.sType, VK_STRUCTURE_TYPE_SUBMIT_INFO);
            if (waitSem != 0L) {
                putInt(si, VkSubmitInfo.waitSemaphoreCount, 1);
                putPtr(si, VkSubmitInfo.pWaitSemaphores, s.longs(waitSem));
                putPtr(si, VkSubmitInfo.pWaitDstStageMask, s.ints(waitStage));
            }
            putInt(si, VkSubmitInfo.commandBufferCount, 1);
            putPtr(si, VkSubmitInfo.pCommandBuffers, s.longs(cmd));
            if (signalSem != 0L) {
                putInt(si, VkSubmitInfo.signalSemaphoreCount, 1);
                putPtr(si, VkSubmitInfo.pSignalSemaphores, s.longs(signalSem));
            }
            if (fence != 0L) VkContext.vkCheck(vk.vkResetFences(device, 1, s.longs(fence).address()), "vkResetFences");
            synchronized (queueLock) {
                VkContext.vkCheck(vk.vkQueueSubmit(queue, 1, si.address(), fence), "vkQueueSubmit");
            }
        }
    }

    /** {@code fence} が合図するまで待つ。 */
    public void waitFence(long fence, long timeoutNs, String op) {
        try (VkStack s = stack.push()) {
            VkContext.vkCheck(vk.vkWaitForFences(device, 1, s.longs(fence).address(), VK_TRUE, timeoutNs), op);
        }
    }

    /** {@code fence} の仕事が終わっているか（待たない。確かめられなければ偽）。 */
    boolean done(long fence) {
        try (VkStack s = stack.push()) {
            return vk.vkWaitForFences(device, 1, s.longs(fence).address(), VK_TRUE, 0L) == VK_SUCCESS;
        }
    }

    /** {@code VkImageSubresourceRange}（全ての段・層 0）を {@code at} に書く。 */
    static void subresourceRange(MemorySegment s, long at, int aspectMask) {
        putInt(s, at + VkImageSubresourceRange.aspectMask, aspectMask);
        putInt(s, at + VkImageSubresourceRange.levelCount, VK_REMAINING_MIP_LEVELS);
        putInt(s, at + VkImageSubresourceRange.layerCount, 1);
    }

    /** {@code VkImageSubresourceLayers}（色・mip 0・層 0 の 1 つ）を {@code at} に書く。 */
    public static void colorLayers(MemorySegment s, long at) {
        putInt(s, at + VkImageSubresourceLayers.aspectMask, VK_IMAGE_ASPECT_COLOR_BIT);
        putInt(s, at + VkImageSubresourceLayers.layerCount, 1);
    }

    /** 3 つの整数（{@code VkOffset3D}・{@code VkExtent3D}）を {@code at} に書く。 */
    public static void xyz(MemorySegment s, long at, int x, int y, int z) {
        putInt(s, at, x);
        putInt(s, at + 4, y);
        putInt(s, at + 8, z);
    }

    static int depthAspectMask(int vkFormat) {
        boolean hasStencil = vkFormat == VK_FORMAT_D24_UNORM_S8_UINT
                || vkFormat == VK_FORMAT_D32_SFLOAT_S8_UINT
                || vkFormat == VK_FORMAT_D16_UNORM_S8_UINT;
        return hasStencil ? (VK_IMAGE_ASPECT_DEPTH_BIT | VK_IMAGE_ASPECT_STENCIL_BIT) : VK_IMAGE_ASPECT_DEPTH_BIT;
    }
}
