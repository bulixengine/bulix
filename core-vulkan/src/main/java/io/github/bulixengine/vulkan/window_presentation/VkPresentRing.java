package io.github.bulixengine.vulkan.window_presentation;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;

import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.vulkan.gpu_device.VkCommands;
import io.github.bulixengine.vulkan.gpu_device.VkContext;
import io.github.bulixengine.vulkan.gpu_device.VkDevice;
import io.github.bulixengine.vulkan.gpu_device.VkFrame;
import io.github.bulixengine.vulkan.gpu_device.VkImageUploads;
import io.github.bulixengine.vulkan.gpu_device.VkMappedBuffer;
import io.github.bulixengine.vulkan.gpu_device.VkTexture;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.lang.foreign.MemorySegment;

/**
 * 1 つの窓の面（{@link VkSwapchain}）の、絵をスワップチェーンの画像へ写す命令の枠（BX-371 ②）。枠ごとにコマンドプール・フェンス・画像を受け取った
 * 合図・帯の画素のバッファを持ち、フレームの記録の面（{@link VkDevice} のリング）とは分ける。
 *
 * <p>枠は {@link #SLOTS} 個を順に使い、待つのは同じ枠の前の写し（2 つ前の提示）だけ。直前の提示も、そのフレームの描画も待たない。以前はフレームの
 * 記録の面を借りて写し、提示のたびに写し終わりを待ったので、CPU は毎フレーム GPU の描画が終わるまで止まった。枠を 2 つに限るのは、
 * GPU が遅いときに CPU が先へ進みすぎて、入力から画面までが延びるのを防ぐため。</p>
 */
final class VkPresentRing {
    static final int SLOTS = 2;

    /** 中身の上の帯の画素（事前乗算 ARGB・行は上から。作った後は書かない）。 */
    record Band(int[] argb, int width, int height) { }

    /** 1 つの枠。 */
    static final class Slot {
        private long pool, cmd, fence;
        /** スワップチェーンの画像を受け取った合図（スワップチェーンと一緒に作り直す）。 */
        long acquired;
        /** 出した写しの番号（待ち終えていれば 0）。 */
        private long pending;
        private VkMappedBuffer bandPixels;
        /** {@link #bandPixels} に入れてある帯と、その並び。 */
        private Band bandIn;
        private boolean bandBgra;
    }

    /** 写す先（スワップチェーンの画像 1 枚）と、その並び。 */
    record Target(long image, int width, int height, boolean bgra, long rendered) { }

    private final VkDevice device;
    private final VkContext ctx;
    private final VkFunctions vk;
    private final VkStack stack;
    private final VkCommands commands;
    private final Slot[] slots = new Slot[SLOTS];
    private int next;

    /** 枠の物は {@code owner} が持つ（作れなければ投げ、途中の物は {@code owner} が消す）。 */
    VkPresentRing(VkDevice device, OwnedResources owner) {
        this.device = device;
        this.ctx = device.context();
        this.vk = ctx.vk;
        this.stack = device.stack();
        this.commands = device.commands();
        for (int i = 0; i < SLOTS; i++) {
            Slot s = slots[i] = new Slot();
            owner.own(() -> device.retire(s.bandPixels));
            s.pool = commands.pool(owner);
            s.cmd = VkImageUploads.commandBuffer(ctx, stack, s.pool);
            s.fence = commands.fence(owner);
        }
    }

    /** 画像を受け取る合図を作り直す（スワップチェーンを作るとき。全ての仕事は終わっている。{@code chain} が持つ）。 */
    void semaphores(OwnedResources chain) {
        for (Slot s : slots) s.acquired = commands.semaphore(chain);
    }

    /** 次の枠（前にこの枠で写した仕事が終わっていなければ待つ）。使ったら {@link #copy} が次へ進める。 */
    Slot next() {
        Slot s = slots[next];
        await(s);
        return s;
    }

    /** 枠 {@code s} で出した写しが終わるのを待つ（出していなければ何もしない）。 */
    void await(Slot s) {
        if (s.pending == 0L) return;
        commands.waitFence(s.fence, VkDevice.FENCE_TIMEOUT_NS, "vkWaitForFences(present)");
        long done = s.pending;
        s.pending = 0L;
        device.finished(done);
    }

    /**
     * {@code src} の {@code srcW × srcH} を、画像 {@code to} の上 {@code top} 行（帯）の下へ写す命令を枠 {@code s} で出す。画像を受け取った合図を待ち、
     * 写し終わりを {@code to.rendered()} に合図する。{@code capture} が 0 でなければ、写した後の画像をそのバッファへも写す。
     */
    void copy(Slot s, VkTexture src, int srcW, int srcH, Target to, int top, Band band, long capture) {
        if (band != null) fill(s, band, to.bgra());
        VkContext.vkCheck(vk.vkResetCommandPool(ctx.device, s.pool, 0), "vkResetCommandPool");
        long cmd = s.cmd, image = to.image();
        commands.begin(cmd);
        commands.barrier(cmd, src.image, VK_IMAGE_ASPECT_COLOR_BIT, src.layout(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_MEMORY_WRITE_BIT | VK_ACCESS_SHADER_READ_BIT, VK_ACCESS_TRANSFER_READ_BIT);
        // 前の段は、受け取った合図を待つ段（TRANSFER）と同じにする: 違うと、合図より先に配置を移しうる
        commands.barrier(cmd, image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_UNDEFINED, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, 0, VK_ACCESS_TRANSFER_WRITE_BIT);
        try (VkStack st = stack.push()) {
            MemorySegment blit = st.calloc(VkImageBlit.SIZEOF);
            VkCommands.colorLayers(blit, VkImageBlit.srcSubresource);
            VkCommands.xyz(blit, VkImageBlit.srcOffsets + VkOffset3D.SIZEOF, srcW, srcH, 1);
            VkCommands.colorLayers(blit, VkImageBlit.dstSubresource);
            VkCommands.xyz(blit, VkImageBlit.dstOffsets, 0, top, 0);
            VkCommands.xyz(blit, VkImageBlit.dstOffsets + VkOffset3D.SIZEOF, to.width(), to.height(), 1);
            vk.vkCmdBlitImage(cmd, src.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                    image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, blit.address(), VK_FILTER_NEAREST);
            if (band != null) { // 上の帯（窓の自前の枠の題の棒）は画素をそのまま写す
                MemorySegment region = VkFrame.bufferImageCopy(st, 0L, 0, 0, Math.min(band.width(), to.width()), Math.min(band.height(), top));
                putInt(region, VkBufferImageCopy.bufferRowLength, band.width());
                vk.vkCmdCopyBufferToImage(cmd, s.bandPixels.buffer, image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, region.address());
            }
            if (capture != 0L) { // 試験: 出す画像をそのまま読む
                commands.barrier(cmd, image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                        VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_READ_BIT);
                vk.vkCmdCopyImageToBuffer(cmd, image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, capture, 1,
                        VkFrame.bufferImageCopy(st, 0L, 0, 0, to.width(), to.height()).address());
            }
        }
        commands.barrier(cmd, src.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_SHADER_READ_BIT);
        commands.barrier(cmd, image, VK_IMAGE_ASPECT_COLOR_BIT,
                capture != 0L ? VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL : VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_PRESENT_SRC_KHR,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_BOTTOM_OF_PIPE_BIT, VK_ACCESS_TRANSFER_WRITE_BIT, 0);
        commands.endAndSubmit(cmd, s.fence, s.acquired, VK_PIPELINE_STAGE_TRANSFER_BIT, to.rendered());
        s.pending = device.submitted();
        src.layout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL); // 出せたときだけ移る
        next = (next + 1) % SLOTS;
    }

    /** 帯の画素を枠 {@code s} のバッファへ入れる（もう入っていれば何もしない。枠の前の写しは終わっているので、読まれていない）。 */
    private void fill(Slot s, Band band, boolean bgra) {
        if (s.bandIn == band && s.bandBgra == bgra) return;
        int n = band.width() * band.height();
        if (s.bandPixels == null || s.bandPixels.capacity < n * 4) {
            VkMappedBuffer old = s.bandPixels;
            s.bandPixels = device.mapped(n * 4, VK_BUFFER_USAGE_TRANSFER_SRC_BIT);
            device.retire(old);
        }
        s.bandIn = null; // 途中で失敗したら、次は入れ直す
        java.nio.ByteBuffer map = s.bandPixels.map; // 小さな端の並びの int の ARGB は B・G・R・A のバイト
        int[] argb = band.argb();
        for (int i = 0; i < n; i++) {
            int p = argb[i];
            map.putInt(i * 4, bgra ? p : (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16));
        }
        s.bandIn = band;
        s.bandBgra = bgra;
    }
}
