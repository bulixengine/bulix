package io.github.bulixengine.vulkan;

import static io.github.bulixengine.vulkan.VkConst.*;
import static io.github.bulixengine.vulkan.VkStack.getInt;
import static io.github.bulixengine.vulkan.VkStack.getLong;
import static io.github.bulixengine.vulkan.VkStack.putInt;
import static io.github.bulixengine.vulkan.VkStack.putLong;
import static io.github.bulixengine.vulkan.VkStack.putPtr;

import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.TextureFormat;
import io.github.bulixengine.vulkan.VkStructs.*;
import java.lang.foreign.MemorySegment;
import java.util.function.Supplier;

/**
 * {@link VkDevice} のテクスチャ（{@code VkImage}・メモリ・ビューと、描画先にしたときのフレームバッファ）。計画書 §3.8 M6c ⑤ で
 * {@link VkDevice} の内側の型から分けた。配置（{@link #layout}）はデバイスがコマンドを書くたびに追う。
 */
final class VkTexture implements GpuTexture {
    private final OwnedResources names = new OwnedResources();
    final long uid;
    final int w;
    final int h;
    final TextureFormat format;
    final int vkFormat;
    final int samples;
    private final int levels;
    final boolean renderTarget;
    final FilterMode filter;
    final long image;
    final long imageView;
    int layout = VK_IMAGE_LAYOUT_UNDEFINED;
    /** 分け合う画像を読む物なら、その画像（M9-7）。 */
    private final VkSharedImage shared;
    /** 読むだけの物か（分け合う画像とホストの画像。配置は {@code SHADER_READ_ONLY_OPTIMAL} のまま）。 */
    private final boolean fixed;
    /** 使う範囲（M9-2H。{@link GpuTexture#use}。上端の原点の側に置く）。 */
    int uw, uh;
    private long fboNoDepth;
    private long fboWithDepth;
    private long attachedDepthView;
    private AutoCloseable depthFramebuffer;
    boolean closed;
    private final VkDevice dev;

    VkTexture(VkDevice dev, long uid, int w, int h, TextureFormat format, int samples, boolean renderTarget, FilterMode filter, int levels) {
        VkContext ctx = dev.context();
        this.dev = dev;
        this.uid = uid;
        this.w = this.uw = w;
        this.h = this.uh = h;
        this.format = format;
        this.vkFormat = VkPipelines.vkFormat(format, ctx.depthFormat);
        this.samples = samples;
        this.levels = levels;
        this.renderTarget = renderTarget;
        this.filter = filter;
        this.shared = null;
        this.fixed = false;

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

        try {
            this.image = image(ctx, dev.stack(), names, () -> ctx, w, h, vkFormat, samples, usage, levels);
            this.imageView = view(ctx, dev.stack(), names, () -> ctx, image, vkFormat, aspect, levels);
        } catch (RuntimeException | Error e) {
            names.closeAfter(e);
            throw e;
        }
        dev.made(this, names);
    }

    /** 分け合う画像 {@code of} を読む物（閉じると、GPU が読み終えた後に使い終えたと知らせる。M9-7）。 */
    VkTexture(VkDevice dev, long uid, VkSharedImage of) {
        this(dev, uid, of.w, of.h, of.format, of.vkFormat, of.filter, of, of.image);
    }

    /** ホストの {@code VkImage}（{@link io.github.bulixengine.platform.gpu.GpuDevice#wrapExternal} の約束）を読む物。壊すのは自分の見方だけ。 */
    VkTexture(VkDevice dev, long uid, long image, int w, int h) {
        this(dev, uid, w, h, TextureFormat.RGBA8, VkPipelines.vkFormat(TextureFormat.RGBA8, 0), FilterMode.LINEAR, null, image);
    }

    private VkTexture(VkDevice dev, long uid, int w, int h, TextureFormat format, int vkFormat, FilterMode filter, VkSharedImage shared, long image) {
        this.dev = dev;
        this.uid = uid;
        this.w = this.uw = w;
        this.h = this.uh = h;
        this.format = format;
        this.vkFormat = vkFormat;
        this.samples = 1;
        this.levels = 1;
        this.renderTarget = false;
        this.filter = filter;
        this.shared = shared;
        this.fixed = true;
        this.image = image;
        this.layout = VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL;
        VkContext ctx = dev.context();
        if (shared != null) {
            this.imageView = shared.view;
            names.own(() -> shared.release(ctx));
        } else {
            this.imageView = view(ctx, dev.stack(), names, () -> ctx, image, vkFormat, VK_IMAGE_ASPECT_COLOR_BIT, 1);
        }
        dev.made(names); // 配置を移さないので、作ったばかりのテクスチャの列には入れない
    }

    /** 描画先・送り先にするテクスチャか確かめる（画像とホストの物は読むだけ）。 */
    VkTexture writable() {
        if (fixed) throw new IllegalArgumentException("書き換えない画像・ホストのテクスチャへは描けない");
        return this;
    }

    /** 分け合う画像（{@link VkDevice#createImage}。そうでなければ投げる）。 */
    VkSharedImage shared() {
        if (shared == null) throw new IllegalArgumentException("createImage で作った画像でない");
        return shared;
    }

    /** GPU のメモリつきの {@code VkImage} を作り、{@code names} に持たせる（壊すときは {@code by} の文脈の関数で）。 */
    static long image(VkContext ctx, VkStack stack, OwnedResources names, Supplier<VkContext> by, int w, int h, int vkFormat, int samples, int usage,
                      int levels) {
        VkFunctions vk = ctx.vk;
        try (VkStack s = stack.push()) {
            MemorySegment iCi = s.calloc(VkImageCreateInfo.SIZEOF);
            putInt(iCi, VkImageCreateInfo.sType, VK_STRUCTURE_TYPE_IMAGE_CREATE_INFO);
            putInt(iCi, VkImageCreateInfo.imageType, VK_IMAGE_TYPE_2D);
            putInt(iCi, VkImageCreateInfo.format, vkFormat);
            VkCommands.xyz(iCi, VkImageCreateInfo.extent, w, h, 1);
            putInt(iCi, VkImageCreateInfo.mipLevels, levels);
            putInt(iCi, VkImageCreateInfo.arrayLayers, 1);
            putInt(iCi, VkImageCreateInfo.samples, VkPipelines.sampleCountFlag(samples));
            putInt(iCi, VkImageCreateInfo.tiling, VK_IMAGE_TILING_OPTIMAL);
            putInt(iCi, VkImageCreateInfo.usage, usage);
            putInt(iCi, VkImageCreateInfo.sharingMode, VK_SHARING_MODE_EXCLUSIVE);
            putInt(iCi, VkImageCreateInfo.initialLayout, VK_IMAGE_LAYOUT_UNDEFINED);
            long image = VkNames.create(stack, names, "vkCreateImage", p -> vk.vkCreateImage(ctx.device, iCi.address(), 0L, p),
                    i -> by.get().vk.vkDestroyImage(ctx.device, i, 0L));

            MemorySegment req = s.calloc(VkMemoryRequirements.SIZEOF);
            vk.vkGetImageMemoryRequirements(ctx.device, image, req.address());
            int memType = ctx.findMemoryType(getInt(req, VkMemoryRequirements.memoryTypeBits), VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT, 0);
            MemorySegment ma = s.calloc(VkMemoryAllocateInfo.SIZEOF);
            putInt(ma, VkMemoryAllocateInfo.sType, VK_STRUCTURE_TYPE_MEMORY_ALLOCATE_INFO);
            putLong(ma, VkMemoryAllocateInfo.allocationSize, getLong(req, VkMemoryRequirements.size));
            putInt(ma, VkMemoryAllocateInfo.memoryTypeIndex, memType);
            long memory = VkNames.create(stack, names, "vkAllocateMemory(image)", p -> vk.vkAllocateMemory(ctx.device, ma.address(), 0L, p),
                    m -> by.get().vk.vkFreeMemory(ctx.device, m, 0L));
            VkContext.vkCheck(vk.vkBindImageMemory(ctx.device, image, memory, 0L), "vkBindImageMemory");
            return image;
        }
    }

    /** {@code image} の先頭の {@code levels} 段の見方（{@code VkImageView}）を作り、{@code names} に持たせる。 */
    static long view(VkContext ctx, VkStack stack, OwnedResources names, Supplier<VkContext> by, long image, int vkFormat, int aspect, int levels) {
        try (VkStack s = stack.push()) {
            MemorySegment ivCi = s.calloc(VkImageViewCreateInfo.SIZEOF);
            putInt(ivCi, VkImageViewCreateInfo.sType, VK_STRUCTURE_TYPE_IMAGE_VIEW_CREATE_INFO);
            putLong(ivCi, VkImageViewCreateInfo.image, image);
            putInt(ivCi, VkImageViewCreateInfo.viewType, VK_IMAGE_VIEW_TYPE_2D);
            putInt(ivCi, VkImageViewCreateInfo.format, vkFormat);
            VkCommands.subresourceRange(ivCi, VkImageViewCreateInfo.subresourceRange, aspect);
            putInt(ivCi, VkImageViewCreateInfo.subresourceRange + VkImageSubresourceRange.levelCount, levels);
            return VkNames.create(stack, names, "vkCreateImageView", p -> ctx.vk.vkCreateImageView(ctx.device, ivCi.address(), 0L, p),
                    v -> by.get().vk.vkDestroyImageView(ctx.device, v, 0L));
        }
    }

    /** このテクスチャ（と {@code depth}）へ描くフレームバッファ（作ったら持ち続け、深度が替われば作り直す）。 */
    long framebuffer(VkTexture depth) {
        if (depth == null) {
            if (fboNoDepth == 0L) fboNoDepth = createFramebuffer(names, 0L, 0);
            return fboNoDepth;
        }
        if (fboWithDepth == 0L || attachedDepthView != depth.imageView) {
            AutoCloseable old = depthFramebuffer;
            fboWithDepth = 0L;
            depthFramebuffer = null;
            if (old != null) dev.retire(() -> names.release(old));
            OwnedResources next = names.own(new OwnedResources());
            depthFramebuffer = next;
            fboWithDepth = createFramebuffer(next, depth.imageView, depth.vkFormat);
            attachedDepthView = depth.imageView;
        }
        return fboWithDepth;
    }

    private long createFramebuffer(OwnedResources owner, long depthView, int depthFmt) {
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
            return VkNames.create(dev.stack(), owner, "vkCreateFramebuffer", p -> ctx.vk.vkCreateFramebuffer(ctx.device, fbCi.address(), 0L, p),
                    f -> ctx.vk.vkDestroyFramebuffer(ctx.device, f, 0L));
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
    @Override public int mipLevels() { return levels; }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        dev.closed(this, names);
    }
}
