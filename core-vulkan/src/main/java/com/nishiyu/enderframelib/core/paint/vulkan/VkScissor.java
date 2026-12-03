package com.nishiyu.enderframelib.core.paint.vulkan;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuFrame;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.vulkan.VK10;
import org.lwjgl.vulkan.VkClearAttachment;
import org.lwjgl.vulkan.VkClearRect;
import org.lwjgl.vulkan.VkCommandBuffer;
import org.lwjgl.vulkan.VkRect2D;

/**
 * Vulkan のパスの鋏（M3e-8。計画書 §3.5b）: 鋏は互いに重ならない矩形の列（{@link GpuFrame#beginPass}）で、消すパスは矩形ごとに消し
 * （{@code vkCmdClearAttachments} に矩形を並べる）、描く命令は矩形ごとに鋏を替えて繰り返す（{@link #repeats}・{@link #apply}。複数の鋏を 1 度に
 * 渡す口は multiViewport の機能が要るので使わない）。矩形が 1 つなら開いたときの鋏のまま 1 回描く。1 つのパスの間だけ使う。
 */
final class VkScissor {
    private final int[] rects;
    private final int count;

    /** 描画先 {@code w}×{@code h} へのパスの鋏 {@code scissor}（null = 全面）を確かめて写す（{@link GpuFrame#scissorRects}）。 */
    VkScissor(int[] scissor, int w, int h) {
        rects = scissor == null ? new int[]{0, 0, w, h} : scissor.clone();
        count = GpuFrame.scissorRects(rects, w, h);
    }

    /** 鋏が描画先の全面か（描画パスの読み込みで消せる）。 */
    boolean coversAll(int w, int h) {
        return count == 1 && rects[0] == 0 && rects[1] == 0 && rects[2] == w && rects[3] == h;
    }

    /** 開いた描画パスの中で、鋏の矩形ごとに色（{@code depth} なら深度も）を消す（大きさ 0 の矩形は渡さない）。 */
    void clear(VkCommandBuffer cmd, float r, float g, float b, float a, boolean depth, float clearDepth) {
        int nonEmpty = 0;
        for (int o = 0; o < 4 * count; o += 4) if (rects[o + 2] > 0 && rects[o + 3] > 0) nonEmpty++;
        if (nonEmpty == 0) return;
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkClearAttachment.Buffer atts = VkClearAttachment.calloc(depth ? 2 : 1, stack);
            atts.get(0).aspectMask(VK10.VK_IMAGE_ASPECT_COLOR_BIT).colorAttachment(0);
            atts.get(0).clearValue().color().float32(0, r).float32(1, g).float32(2, b).float32(3, a);
            if (depth) {
                atts.get(1).aspectMask(VK10.VK_IMAGE_ASPECT_DEPTH_BIT);
                atts.get(1).clearValue().depthStencil().set(clearDepth, 0);
            }
            VkClearRect.Buffer cr = VkClearRect.calloc(nonEmpty, stack);
            for (int o = 0, i = 0; o < 4 * count; o += 4) {
                if (rects[o + 2] <= 0 || rects[o + 3] <= 0) continue;
                cr.get(i).rect().offset().set(rects[o], rects[o + 1]);
                cr.get(i).rect().extent().set(rects[o + 2], rects[o + 3]);
                cr.get(i++).baseArrayLayer(0).layerCount(1);
            }
            VK10.vkCmdClearAttachments(cmd, atts, cr);
        }
    }

    /** 描く命令を繰り返す回数（矩形の数）。 */
    int repeats() { return count; }

    /** パスを開くときの鋏（最初の矩形）。 */
    void open(VkCommandBuffer cmd) { scissor(cmd, 0); }

    /** {@code k} 回目の描く命令の前に鋏を {@code k} 番目の矩形にする（矩形が 1 つなら開いたときのままで何もしない）。 */
    void apply(VkCommandBuffer cmd, int k) {
        if (count > 1) scissor(cmd, k);
    }

    private void scissor(VkCommandBuffer cmd, int k) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            VkRect2D.Buffer r = VkRect2D.calloc(1, stack);
            r.get(0).offset().set(rects[4 * k], rects[4 * k + 1]);
            r.get(0).extent().set(rects[4 * k + 2], rects[4 * k + 3]);
            VK10.vkCmdSetScissor(cmd, 0, r);
        }
    }
}
