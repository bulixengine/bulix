package com.nishiyu.enderframelib.core.paint.vulkan;

import static com.nishiyu.enderframelib.core.paint.vulkan.VkConst.*;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.getInt;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.getLong;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putInt;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putLong;
import static com.nishiyu.enderframelib.core.paint.vulkan.VkStack.putPtr;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.FilterMode;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuTexture;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.LoadOp;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.TextureFormat;
import com.nishiyu.enderframelib.core.paint.vulkan.VkStructs.*;
import java.lang.foreign.MemorySegment;

/**
 * {@link VkDevice} のテクスチャ（{@code VkImage}・メモリ・ビューと、描画先にしたときのフレームバッファ）。計画書 §3.8 M6c ⑤ で
 * {@link VkDevice} の内側の型から分けた。配置（{@link #layout}）はデバイスがコマンドを書くたびに追う。
 */
final class VkTexture implements GpuTexture {
    final long uid;
    final int w;
    final int h;
    final TextureFormat format;
    final int vkFormat;
    final int samples;
    final boolean renderTarget;
    final FilterMode filter;
    final long image;
    final long memory;
    final long imageView;
    int layout = VK_IMAGE_LAYOUT_UNDEFINED;
    /** 使う範囲（M9-2H。{@link GpuTexture#use}。上端の原点の側に置く）。 */
    int uw, uh;
    private long fboNoDepth;
    private long fboWithDepth;
    private long attachedDepthView;
    boolean closed;
    private final VkDevice dev;

    VkTexture(VkDevice dev, long uid, int w, int h, TextureFormat format, int samples, boolean renderTarget, FilterMode filter) {
        VkContext ctx = dev.context();
        VkFunctions vk = ctx.vk;
        this.dev = dev;
        this.uid = uid;
        this.w = this.uw = w;
        this.h = this.uh = h;
        this.format = format;
        this.vkFormat = VkPipelines.vkFormat(format, ctx.depthFormat);
        this.samples = samples;
        this.renderTarget = renderTarget;
        this.filter = filter;

        int usage;
        int aspect;
        if (format == TextureFormat.DEPTH24) {
            usage = VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT;
            aspect = VK_IMAGE_ASPECT_DEPTH_BIT;
        } else if (samples > 1) {
            usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
            aspect = VK_IMAGE_ASPECT_COLOR_BIT;
        } else {
            usage = VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT;
            if (renderTarget) usage |= VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
            aspect = VK_IMAGE_ASPECT_COLOR_BIT;
        }

        try (VkStack s = dev.stack().push()) {
            MemorySegment iCi = s.calloc(VkImageCreateInfo.SIZEOF);
            putInt(iCi, VkImageCreateInfo.sType, VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO);
            putInt(iCi, VkImageCreateInfo.imageType, VK_IMAGE_TYPE_2D);
            putInt(iCi, VkImageCreateInfo.format, vkFormat);
            VkCommands.xyz(iCi, VkImageCreateInfo.extent, w, h, 1);
            putInt(iCi, VkImageCreateInfo.mipLevels, 1);
            putInt(iCi, VkImageCreateInfo.arrayLayers, 1);
            putInt(iCi, VkImageCreateInfo.samples, VkPipelines.sampleCountFlag(samples));
            putInt(iCi, VkImageCreateInfo.tiling, VK_IMAGE_TILING_OPTIMAL);
            putInt(iCi, VkImageCreateInfo.usage, usage);
            putInt(iCi, VkImageCreateInfo.sharingMode, VK_SHARING_MODE_EXCLUSIVE);
            putInt(iCi, VkImageCreateInfo.initialLayout, VK_IMAGE_LAYOUT_UNDEFINED);
            MemorySegment p = s.calloc(8);
            VkContext.vkCheck(vk.vkCreateImage(ctx.device, iCi.address(), 0L, p.address()), "vkCreateImage");
            this.image = p.get(JAVA_LONG, 0);

            MemorySegment req = s.calloc(VkMemoryRequirements.SIZEOF);
            vk.vkGetImageMemoryRequirements(ctx.device, image, req.address());
            int memType = ctx.findMemoryType(getInt(req, VkMemoryRequirements.memoryTypeBits), VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, 0);
            MemorySegment ma = s.calloc(VkMemoryAllocateInfo.SIZEOF);
            putInt(ma, VkMemoryAllocateInfo.sType, VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO);
            putLong(ma, VkMemoryAllocateInfo.allocationSize, getLong(req, VkMemoryRequirements.size));
            putInt(ma, VkMemoryAllocateInfo.memoryTypeIndex, memType);
            VkContext.vkCheck(vk.vkAllocateMemory(ctx.device, ma.address(), 0L, p.address()), "vkAllocateMemory(image)");
            this.memory = p.get(JAVA_LONG, 0);
            VkContext.vkCheck(vk.vkBindImageMemory(ctx.device, image, memory, 0L), "vkBindImageMemory");

            MemorySegment ivCi = s.calloc(VkImageViewCreateInfo.SIZEOF);
            putInt(ivCi, VkImageViewCreateInfo.sType, VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO);
            putLong(ivCi, VkImageViewCreateInfo.image, image);
            putInt(ivCi, VkImageViewCreateInfo.viewType, VK_IMAGE_VIEW_TYPE_2D);
            putInt(ivCi, VkImageViewCreateInfo.format, vkFormat);
            VkCommands.subresourceRange(ivCi, VkImageViewCreateInfo.subresourceRange, aspect);
            VkContext.vkCheck(vk.vkCreateImageView(ctx.device, ivCi.address(), 0L, p.address()), "vkCreateImageView");
            this.imageView = p.get(JAVA_LONG, 0);
        }
    }

    /** このテクスチャ（と {@code depth}）へ描くフレームバッファ（作ったら持ち続け、深度が替われば作り直す）。 */
    long framebuffer(VkTexture depth) {
        if (depth == null) {
            if (fboNoDepth == 0L) fboNoDepth = createFramebuffer(0L, 0);
            return fboNoDepth;
        }
        if (fboWithDepth == 0L || attachedDepthView != depth.imageView) {
            if (fboWithDepth != 0L) {
                long old = fboWithDepth;
                VkContext ctx = dev.context();
                dev.retireOrDestroy(() -> ctx.vk.vkDestroyFramebuffer(ctx.device, old, 0L));
            }
            fboWithDepth = createFramebuffer(depth.imageView, depth.vkFormat);
            attachedDepthView = depth.imageView;
        }
        return fboWithDepth;
    }

    private long createFramebuffer(long depthView, int depthFmt) {
        long rp = dev.pipelines().renderPass(vkFormat, depthFmt, samples, LoadOp.LOAD);
        VkContext ctx = dev.context();
        try (VkStack s = dev.stack().push()) {
            MemorySegment atts = depthView == 0L ? s.longs(imageView) : s.longs(imageView, depthView);
            MemorySegment fbCi = s.calloc(VkFramebufferCreateInfo.SIZEOF);
            putInt(fbCi, VkFramebufferCreateInfo.sType, VK_STRUCTURE_TYPE_FRAMEBUFFER_CREATE_INFO);
            putLong(fbCi, VkFramebufferCreateInfo.renderPass, rp);
            putInt(fbCi, VkFramebufferCreateInfo.attachmentCount, depthView == 0L ? 1 : 2);
            putPtr(fbCi, VkFramebufferCreateInfo.pAttachments, atts);
            putInt(fbCi, VkFramebufferCreateInfo.width, w);
            putInt(fbCi, VkFramebufferCreateInfo.height, h);
            putInt(fbCi, VkFramebufferCreateInfo.layers, 1);
            MemorySegment p = s.calloc(8);
            VkContext.vkCheck(ctx.vk.vkCreateFramebuffer(ctx.device, fbCi.address(), 0L, p.address()), "vkCreateFramebuffer");
            return p.get(JAVA_LONG, 0);
        }
    }

    void contentOk() {
        if ((format != TextureFormat.RGBA8 && format != TextureFormat.R8) || samples > 1) {
            throw new UnsupportedOperationException("内容を読み書きできない形式: " + format);
        }
    }

    /** コピー・MSAA の解決は形式を問わない画素の移動なので、内容を読み書きできない RGBA16F（Bloom の HDR）も通す。 */
    void copyableOk() {
        if (format != TextureFormat.RGBA8 && format != TextureFormat.R8 && format != TextureFormat.RGBA16F) {
            throw new UnsupportedOperationException("内容を読み書きできない形式: " + format);
        }
    }

    void checkRegion(int x, int y, int rw, int rh) {
        if (x < 0 || y < 0 || rw < 0 || rh < 0 || x + rw > uw || y + rh > uh) {
            throw new IllegalArgumentException("領域がテクスチャの外: " + x + "," + y + " " + rw + "x" + rh + " in " + uw + "x" + uh);
        }
    }

    @Override public int width() { return w; }
    @Override public int height() { return h; }
    @Override public int usedWidth() { return uw; }
    @Override public int usedHeight() { return uh; }

    @Override
    public void use(int w, int h) {
        GpuTexture.checkUse(this, w, h);
        uw = w;
        uh = h;
    }
    @Override public TextureFormat format() { return format; }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        long fb0 = fboNoDepth;
        long fb1 = fboWithDepth;
        fboNoDepth = 0L;
        fboWithDepth = 0L;
        VkContext ctx = dev.context();
        dev.retireOrDestroy(() -> {
            if (fb0 != 0L) ctx.vk.vkDestroyFramebuffer(ctx.device, fb0, 0L);
            if (fb1 != 0L) ctx.vk.vkDestroyFramebuffer(ctx.device, fb1, 0L);
            ctx.vk.vkDestroyImageView(ctx.device, imageView, 0L);
            ctx.vk.vkDestroyImage(ctx.device, image, 0L);
            ctx.vk.vkFreeMemory(ctx.device, memory, 0L);
        });
    }
}
