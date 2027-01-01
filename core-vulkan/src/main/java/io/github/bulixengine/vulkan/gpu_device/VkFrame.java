package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putFloat;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putLong;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putPtr;

import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuPass;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.lang.foreign.MemorySegment;
import java.nio.ByteBuffer;

/**
 * {@link VkDevice} の 1 フレームの記録（リングの面 {@link #seg} のコマンドバッファ）。パスを開く・画素を上げる・写す・読み戻す・提出する。
 * 計画書 §3.8 BX-259 ⑤ で {@link VkDevice} の内側の型から分けた。
 */
public final class VkFrame implements GpuFrame {
    final int seg;
    final long cmd;
    /** 閉じていないパス（無ければ null）。 */
    VkPass open;
    /** コマンドバッファへ記録できるか（読み戻しの提出の間と、その失敗の後は偽）。 */
    boolean recording = true;
    private boolean ended;
    private final VkDevice dev;
    private final VkFunctions vk;
    private final VkCommands cmds;

    VkFrame(VkDevice dev, int seg, long cmd) {
        this.dev = dev;
        this.vk = dev.context().vk;
        this.cmds = dev.commands();
        this.seg = seg;
        this.cmd = cmd;
    }

    private void live() {
        if (ended) throw new IllegalStateException("提出済みのフレーム");
        if (open != null) throw new IllegalStateException("パスが開いたまま");
        if (!recording) throw new IllegalStateException("読み戻しに失敗したフレーム");
    }

    @Override
    public GpuPass beginPass(GpuTexture target, LoadOp load, int clearArgb, int[] scissor) {
        return beginPass(target, null, load, clearArgb, 1.0f, scissor);
    }

    @Override
    public GpuPass beginPass(GpuTexture colorTarget, GpuTexture depthTarget, LoadOp load, int clearArgb, float clearDepth, int[] scissor) {
        live();
        dev.flushPendingInits(cmd);
        VkTexture t = ((VkTexture) colorTarget).writable();
        VkTexture dt = (VkTexture) depthTarget;
        if (dt != null && (dt.format != TextureFormat.DEPTH24 || dt.w != t.w || dt.h != t.h || dt.samples != t.samples)) {
            throw new IllegalArgumentException("深度ターゲットが一致しない");
        }
        VkScissor sc = new VkScissor(vk, dev.stack(), scissor, t.uw, t.uh); // 使う範囲の大きさの描画先として（BX-313H。範囲は上端の原点の側）
        boolean fullTargetClear = load == LoadOp.CLEAR && sc.coversAll(t.uw, t.uh);

        cmds.barrier(cmd, t.image, VK_IMAGE_ASPECT_COLOR_BIT, t.layout(), VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT | VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
                VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
                VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT,
                VK_ACCESS_COLOR_ATTACHMENT_READ_BIT | VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
        t.layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        if (dt != null && dt.layout() != VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL) {
            cmds.barrier(cmd, dt.image, VkCommands.depthAspectMask(dt.vkFormat), dt.layout(), VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL,
                    VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT, VK_PIPELINE_STAGE_EARLY_FRAGMENT_TESTS_BIT | VK_PIPELINE_STAGE_LATE_FRAGMENT_TESTS_BIT,
                    0, VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_READ_BIT | VK_ACCESS_DEPTH_STENCIL_ATTACHMENT_WRITE_BIT);
            dt.layout(VK_IMAGE_LAYOUT_DEPTH_STENCIL_ATTACHMENT_OPTIMAL);
        }

        LoadOp rpLoad = fullTargetClear ? LoadOp.CLEAR : LoadOp.LOAD;
        long rp = dev.pipelines().renderPass(t.vkFormat, dt == null ? 0 : dt.vkFormat, t.samples, rpLoad);
        long fb = t.framebuffer(dt);
        float cr = ((clearArgb >> 16) & 0xFF) / 255f;
        float cg = ((clearArgb >> 8) & 0xFF) / 255f;
        float cb = (clearArgb & 0xFF) / 255f;
        float ca = ((clearArgb >>> 24) & 0xFF) / 255f;

        try (VkStack s = dev.stack().push()) {
            MemorySegment rpBi = s.calloc(VkRenderPassBeginInfo.SIZEOF);
            putInt(rpBi, VkRenderPassBeginInfo.sType, VK_STRUCTURE_TYPE_RENDER_PASS_BEGIN_INFO);
            putLong(rpBi, VkRenderPassBeginInfo.renderPass, rp);
            putLong(rpBi, VkRenderPassBeginInfo.framebuffer, fb);
            putInt(rpBi, VkRenderPassBeginInfo.renderArea + VkRect2D.extent + VkExtent2D.width, t.uw);
            putInt(rpBi, VkRenderPassBeginInfo.renderArea + VkRect2D.extent + VkExtent2D.height, t.uh);
            if (fullTargetClear) {
                MemorySegment clears = s.calloc(VkClearValue.SIZEOF, dt != null ? 2 : 1);
                VkScissor.clearColor(clears, VkClearValue.color, cr, cg, cb, ca);
                if (dt != null) putFloat(clears, VkClearValue.SIZEOF + VkClearValue.depthStencil + VkClearDepthStencilValue.depth, clearDepth);
                putInt(rpBi, VkRenderPassBeginInfo.clearValueCount, dt != null ? 2 : 1);
                putPtr(rpBi, VkRenderPassBeginInfo.pClearValues, clears);
            }
            vk.vkCmdBeginRenderPass(cmd, rpBi.address(), VK_SUBPASS_CONTENTS_INLINE);
            if (load == LoadOp.CLEAR && !fullTargetClear) sc.clear(cmd, cr, cg, cb, ca, dt != null, clearDepth);
            MemorySegment vp = s.calloc(VkViewport.SIZEOF);
            putFloat(vp, VkViewport.width, t.uw);
            putFloat(vp, VkViewport.height, t.uh);
            putFloat(vp, VkViewport.maxDepth, 1f);
            vk.vkCmdSetViewport(cmd, 0, 1, vp.address());
        }
        sc.open(cmd);
        return open = new VkPass(dev, this, t, dt, sc);
    }

    @Override
    public void upload(GpuTexture dst, int level, int x, int y, int w, int h, ByteBuffer pixels) {
        live();
        dev.flushPendingInits(cmd);
        VkTexture t = ((VkTexture) dst).writable();
        GpuTexture.checkContent(t, t.samples);
        GpuTexture.checkRegion(t, level, x, y, w, h);
        int bytes = w * h * t.format.bytesPerPixel;
        if (pixels.remaining() < bytes) throw new IllegalArgumentException("画素が足りない: " + pixels.remaining() + " < " + bytes);
        if (w == 0 || h == 0) return;

        int srcOff = dev.allocUploadSlice(seg, bytes);
        VkMappedBuffer arena = dev.uploadArena(seg);
        arena.map.put(srcOff, pixels, pixels.position(), bytes);

        cmds.barrier(cmd, t.image, VK_IMAGE_ASPECT_COLOR_BIT, t.layout(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT | VK_PIPELINE_STAGE_TOP_OF_PIPE_BIT,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
        try (VkStack s = dev.stack().push()) {
            MemorySegment region = bufferImageCopy(s, srcOff, x, y, w, h);
            putInt(region, VkBufferImageCopy.imageSubresource + VkImageSubresourceLayers.mipLevel, level);
            vk.vkCmdCopyBufferToImage(cmd, arena.buffer, t.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, region.address());
        }
        cmds.barrier(cmd, t.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_READ_BIT);
        t.layout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    }

    @Override
    public void copy(GpuTexture src, GpuTexture dst, int[] region) {
        live();
        dev.flushPendingInits(cmd);
        VkTexture s = (VkTexture) src, d = ((VkTexture) dst).writable();
        GpuTexture.checkCopyable(s);
        if (s.format != d.format) throw new IllegalArgumentException("形式が違う: " + s.format + " / " + d.format);
        GpuTexture.checkRegion(s, region[0], region[1], region[2], region[3]);
        GpuTexture.checkRegion(d, region[0], region[1], region[2], region[3]);
        if (region[2] == 0 || region[3] == 0) return;

        cmds.barrier(cmd, s.image, VK_IMAGE_ASPECT_COLOR_BIT, s.layout(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_MEMORY_WRITE_BIT | VK_ACCESS_SHADER_READ_BIT, VK_ACCESS_TRANSFER_READ_BIT);
        cmds.barrier(cmd, d.image, VK_IMAGE_ASPECT_COLOR_BIT, d.layout(), VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL,
                VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_TRANSFER_WRITE_BIT);
        try (VkStack st = dev.stack().push()) {
            // VkImageCopy と VkImageResolve は同じ並び（src の層・位置、dst の層・位置、大きさ）
            MemorySegment r = st.calloc(VkImageCopy.SIZEOF);
            VkCommands.colorLayers(r, VkImageCopy.srcSubresource);
            VkCommands.xyz(r, VkImageCopy.srcOffset, region[0], region[1], 0);
            VkCommands.colorLayers(r, VkImageCopy.dstSubresource);
            VkCommands.xyz(r, VkImageCopy.dstOffset, region[0], region[1], 0);
            VkCommands.xyz(r, VkImageCopy.extent, region[2], region[3], 1);
            if (s.samples > 1 && d.samples == 1) {
                vk.vkCmdResolveImage(cmd, s.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, d.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, r.address());
            } else {
                vk.vkCmdCopyImage(cmd, s.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, d.image, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, 1, r.address());
            }
        }
        if (s.samples > 1) {
            cmds.barrier(cmd, s.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_COLOR_ATTACHMENT_OUTPUT_BIT,
                    VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_COLOR_ATTACHMENT_WRITE_BIT);
            s.layout(VK_IMAGE_LAYOUT_COLOR_ATTACHMENT_OPTIMAL);
        } else {
            cmds.barrier(cmd, s.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                    VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_SHADER_READ_BIT);
            s.layout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
        }
        cmds.barrier(cmd, d.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_DST_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT | VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_TRANSFER_WRITE_BIT, VK_ACCESS_SHADER_READ_BIT | VK_ACCESS_TRANSFER_READ_BIT);
        d.layout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
    }

    @Override
    public void readback(GpuTexture src, int[] region, ByteBuffer dst) {
        live();
        dev.flushPendingInits(cmd);
        VkTexture s = (VkTexture) src;
        GpuTexture.checkContent(s, s.samples);
        GpuTexture.checkRegion(s, region[0], region[1], region[2], region[3]);
        int bytes = region[2] * region[3] * s.format.bytesPerPixel;
        if (dst.remaining() < bytes) throw new IllegalArgumentException("読み出し先の容量不足: " + dst.remaining() + " < " + bytes);
        if (bytes == 0) return;

        VkMappedBuffer rb = dev.ensureReadbackCapacity(bytes);
        cmds.barrier(cmd, s.image, VK_IMAGE_ASPECT_COLOR_BIT, s.layout(), VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL,
                VK_PIPELINE_STAGE_ALL_COMMANDS_BIT, VK_PIPELINE_STAGE_TRANSFER_BIT,
                VK_ACCESS_MEMORY_WRITE_BIT | VK_ACCESS_SHADER_READ_BIT, VK_ACCESS_TRANSFER_READ_BIT);
        try (VkStack st = dev.stack().push()) {
            MemorySegment cp = bufferImageCopy(st, 0, region[0], region[1], region[2], region[3]);
            vk.vkCmdCopyImageToBuffer(cmd, s.image, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, rb.buffer, 1, cp.address());
        }
        cmds.barrier(cmd, s.image, VK_IMAGE_ASPECT_COLOR_BIT, VK_IMAGE_LAYOUT_TRANSFER_SRC_OPTIMAL, VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL,
                VK_PIPELINE_STAGE_TRANSFER_BIT, VK_PIPELINE_STAGE_FRAGMENT_SHADER_BIT, VK_ACCESS_TRANSFER_READ_BIT, VK_ACCESS_SHADER_READ_BIT);
        s.layout(VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);

        // ここまでのコマンドを提出して完了を待ち、同フレームで後続命令を続けられるよう再開する
        recording = false;
        dev.submitAndWait(seg, cmd);
        int dstPos = dst.position();
        dst.put(dstPos, rb.map, 0, bytes);
        dst.position(dstPos + bytes);
        dev.restartSegment(seg, cmd);
        recording = true;
    }

    public static MemorySegment bufferImageCopy(VkStack s, long bufferOffset, int x, int y, int w, int h) {
        MemorySegment r = s.calloc(VkBufferImageCopy.SIZEOF);
        putLong(r, VkBufferImageCopy.bufferOffset, bufferOffset);
        VkCommands.colorLayers(r, VkBufferImageCopy.imageSubresource);
        VkCommands.xyz(r, VkBufferImageCopy.imageOffset, x, y, 0);
        VkCommands.xyz(r, VkBufferImageCopy.imageExtent, w, h, 1);
        return r;
    }

    @Override
    public void end() {
        if (ended) throw new IllegalStateException("提出済みのフレーム");
        ended = true;
        if (open == null) {
            dev.endFrame(this);
            return;
        }
        OwnedResources ending = new OwnedResources();
        ending.own(() -> dev.endFrame(this));
        ending.own(open::end);
        ending.close();
        throw new IllegalStateException("パスが開いたまま"); // 終えてから知らせる
    }
}
