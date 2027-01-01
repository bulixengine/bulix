package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putLong;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;
import java.util.Arrays;

/**
 * 書き換えない画像（{@link VkSharedImage}）の中身を、フレームの記録とは別の提出で先に送る（BX-396）: 出した時点で、同じキューへ後から出す全ての
 * 提出が読める（作ったフレームの提出を待たない・失敗に巻き込まれない）。コマンドバッファはフレームの面の池から取り、写しの元は面の転送の段に
 * 置く。どちらも、その面のフレームのフェンス（先に出した提出の全てを覆う）が合図した後に使い直す。
 */
public final class VkImageUploads {
    private final VkDevice dev;
    private final VkFunctions vk;
    private final long[] pools;
    private final long[][] buffers;
    private final int[] used;
    /** 送った後、まだフェンスで待っていない面。 */
    private final boolean[] sent;

    VkImageUploads(VkDevice dev, long[] pools) {
        this.dev = dev;
        this.vk = dev.context().vk;
        this.pools = pools;
        this.buffers = new long[pools.length][0];
        this.used = new int[pools.length];
        this.sent = new boolean[pools.length];
    }

    /** 面 {@code seg} のフレームの間に、{@code desc} の画像を作って {@code bytes} バイトの中身を送る。 */
    VkSharedImage send(int seg, TextureDesc desc, ByteBuffer pixels, int bytes) {
        VkCommands commands = dev.commands();
        VkSharedImage made = VkSharedImage.image(dev.context(), dev.stack(), desc);
        try {
            int at = dev.allocUploadSlice(seg, bytes);
            VkMappedBuffer from = dev.uploadArena(seg);
            from.map.put(at, pixels, pixels.position(), bytes);
            long cmd = next(seg);
            commands.begin(cmd);
            commands.barrier(cmd, made.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                    VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, VK_ACCESS_TRANSFER_WRITE_BIT);
            try (VkStack s = dev.stack().push()) {
                vk.vkCmdCopyBufferToImage(cmd, from.buffer, made.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1,
                        VkFrame.bufferImageCopy(s, at, 0, 0, made.w, made.h).address());
            }
            commands.barrier(cmd, made.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                    VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_READ_BIT);
            commands.endAndSubmit(cmd, 0L, 0L, 0, 0L);
            sent[seg] = true;
        } catch (RuntimeException | Error e) {
            made.abandon(e);
            throw e;
        }
        return made;
    }

    private long next(int seg) {
        int i = used[seg]++;
        if (i == buffers[seg].length) {
            long[] more = Arrays.copyOf(buffers[seg], i + 1);
            more[i] = commandBuffer(dev.context(), dev.stack(), pools[seg]);
            buffers[seg] = more;
        }
        return buffers[seg][i];
    }

    /** 面 {@code seg} のフェンスが合図した。 */
    void finished(int seg) {
        sent[seg] = false;
    }

    /** 面 {@code seg} の池を戻す前: 送った後のフレームを出せていなければ、覆うフェンスが無いので、ここで待つ。 */
    void restart(int seg) {
        if (sent[seg]) dev.context().deviceWaitIdle();
        sent[seg] = false;
        used[seg] = 0;
    }

    /** 池 {@code pool} から 1 つ取る（池と一緒に消える）。 */
    public static long commandBuffer(VkContext ctx, VkStack stack, long pool) {
        try (VkStack s = stack.push()) {
            MemorySegment ai = s.calloc(VkCommandBufferAllocateInfo.SIZEOF);
            putInt(ai, VkCommandBufferAllocateInfo.sType, VK_STRUCTURE_TYPE_COMMAND_BUFFER_ALLOCATE_INFO);
            putLong(ai, VkCommandBufferAllocateInfo.commandPool, pool);
            putInt(ai, VkCommandBufferAllocateInfo.level, VK_COMMAND_BUFFER_LEVEL_PRIMARY);
            putInt(ai, VkCommandBufferAllocateInfo.commandBufferCount, 1);
            MemorySegment out = s.calloc(8);
            VkContext.vkCheck(ctx.vk.vkAllocateCommandBuffers(ctx.device, ai.address(), out.address()), "vkAllocateCommandBuffers");
            return out.get(JAVA_LONG, 0);
        }
    }
}
