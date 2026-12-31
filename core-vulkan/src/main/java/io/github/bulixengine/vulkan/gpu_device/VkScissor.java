package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putFloat;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;

import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.lang.foreign.MemorySegment;

/**
 * Vulkan のパスの鋏（BX-276。計画書 §3.5b）: 鋏は互いに重ならない矩形の列（{@link GpuFrame#beginPass}）で、消すパスは矩形ごとに消し
 * （{@code vkCmdClearAttachments} に矩形を並べる）、描く命令は矩形ごとに鋏を替えて繰り返す（{@link #repeats}・{@link #apply}。複数の鋏を 1 度に
 * 渡す口は multiViewport の機能が要るので使わない）。矩形が 1 つなら開いたときの鋏のまま 1 回描く。1 つのパスの間だけ使う。
 */
final class VkScissor {
    private final VkFunctions vk;
    private final VkStack stack;
    private final int[] rects;
    private final int count;

    /** 描画先 {@code w}×{@code h} へのパスの鋏 {@code scissor}（null = 全面）を確かめて写す（{@link GpuFrame#scissorRects}）。 */
    VkScissor(VkFunctions vk, VkStack stack, int[] scissor, int w, int h) {
        this.vk = vk;
        this.stack = stack;
        rects = scissor == null ? new int[]{0, 0, w, h} : scissor.clone();
        count = GpuFrame.scissorRects(rects, w, h);
    }

    /** 鋏が描画先の全面か（描画パスの読み込みで消せる）。 */
    boolean coversAll(int w, int h) {
        return count == 1 && rects[0] == 0 && rects[1] == 0 && rects[2] == w && rects[3] == h;
    }

    /** {@code VkClearColorValue} の float32[4] を {@code at} に書く。 */
    static void clearColor(MemorySegment s, long at, float r, float g, float b, float a) {
        putFloat(s, at, r);
        putFloat(s, at + 4, g);
        putFloat(s, at + 8, b);
        putFloat(s, at + 12, a);
    }

    /** 開いた描画パスの中で、鋏の矩形ごとに色（{@code depth} なら深度も）を消す（大きさ 0 の矩形は渡さない）。 */
    void clear(long cmd, float r, float g, float b, float a, boolean depth, float clearDepth) {
        int nonEmpty = 0;
        for (int o = 0; o < 4 * count; o += 4) if (rects[o + 2] > 0 && rects[o + 3] > 0) nonEmpty++;
        if (nonEmpty == 0) return;
        try (VkStack s = stack.push()) {
            MemorySegment atts = s.calloc(VkClearAttachment.SIZEOF, depth ? 2 : 1);
            putInt(atts, VkClearAttachment.aspectMask, VK_IMAGE_ASPECT_COLOR_BIT);
            clearColor(atts, VkClearAttachment.clearValue + VkClearValue.color, r, g, b, a);
            if (depth) {
                putInt(atts, VkClearAttachment.SIZEOF + VkClearAttachment.aspectMask, VK_IMAGE_ASPECT_DEPTH_BIT);
                putFloat(atts, VkClearAttachment.SIZEOF + VkClearAttachment.clearValue + VkClearValue.depthStencil
                        + VkClearDepthStencilValue.depth, clearDepth);
            }
            MemorySegment cr = s.calloc(VkClearRect.SIZEOF, nonEmpty);
            for (int o = 0, i = 0; o < 4 * count; o += 4) {
                if (rects[o + 2] <= 0 || rects[o + 3] <= 0) continue;
                long at = i++ * VkClearRect.SIZEOF;
                rect(cr, at + VkClearRect.rect, o);
                putInt(cr, at + VkClearRect.layerCount, 1);
            }
            vk.vkCmdClearAttachments(cmd, depth ? 2 : 1, atts.address(), nonEmpty, cr.address());
        }
    }

    /** 描く命令を繰り返す回数（矩形の数）。 */
    int repeats() { return count; }

    /** パスを開くときの鋏（最初の矩形）。 */
    void open(long cmd) { scissor(cmd, 0); }

    /** {@code k} 回目の描く命令の前に鋏を {@code k} 番目の矩形にする（矩形が 1 つなら開いたときのままで何もしない）。 */
    void apply(long cmd, int k) {
        if (count > 1) scissor(cmd, k);
    }

    private void scissor(long cmd, int k) {
        try (VkStack s = stack.push()) {
            MemorySegment r = s.calloc(VkRect2D.SIZEOF);
            rect(r, 0, 4 * k);
            vk.vkCmdSetScissor(cmd, 0, 1, r.address());
        }
    }

    /** {@code VkRect2D}（位置・大きさ）を {@code at} に書く。 */
    private void rect(MemorySegment s, long at, int o) {
        putInt(s, at + VkRect2D.offset + VkOffset2D.x, rects[o]);
        putInt(s, at + VkRect2D.offset + VkOffset2D.y, rects[o + 1]);
        putInt(s, at + VkRect2D.extent + VkExtent2D.width, rects[o + 2]);
        putInt(s, at + VkRect2D.extent + VkExtent2D.height, rects[o + 3]);
    }
}
