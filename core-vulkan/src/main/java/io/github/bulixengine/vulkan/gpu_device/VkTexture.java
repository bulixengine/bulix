package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.getInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.getLong;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putLong;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putPtr;

import io.github.bulixengine.spi.gpu.description.FilterMode;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.lang.foreign.MemorySegment;
import java.util.function.Supplier;

/**
 * {@link VkDevice} のテクスチャ（{@code VkImage}・メモリ・ビューと、描画先にしたときのフレームバッファ）。計画書 §3.8 BX-259 ⑤ で
 * {@link VkDevice} の内側の型から分けた。画像の実体と今の配置は {@link VkSharedImage} が
 * 持ち、ほかの装置と分け合うことがある（BX-403）。
 */
public final class VkTexture implements GpuTexture {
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
    public final long image;
    final long imageView;
    /** 画像の実体（ホストの画像なら null）。 */
    private final VkSharedImage shared;
    /** 配置を最後に移した記録の番号（{@link VkDevice#recording}。まだなら -1）。 */
    private long movedIn = -1L;
    /** 使う範囲（BX-313H。{@link GpuTexture#use}。上端の原点の側に置く）。 */
    int uw, uh;
    private long fboNoDepth;
    private long fboWithDepth;
    private long attachedDepthView;
    private AutoCloseable depthFramebuffer;
    boolean closed;
    private final VkDevice dev;

    /** 実体 {@code of} を使う物（閉じると、GPU が使い終えた後に、使い終えたと知らせる。BX-396）。 */
    VkTexture(VkDevice dev, long uid, VkSharedImage of) {
        this(dev, uid, of.w, of.h, of.format, of.vkFormat, of.samples, of.levels, of.renderTarget, of.filter, of, of.image);
    }

    /** ホストの {@code VkImage}（{@link io.github.bulixengine.spi.gpu.GpuDevice#wrapExternal} の約束）を読む物。壊すのは自分の見方だけ。 */
    VkTexture(VkDevice dev, long uid, long image, int w, int h) {
        this(dev, uid, w, h, TextureFormat.RGBA8, VkPipelines.vkFormat(TextureFormat.RGBA8, 0), 1, 1, false, FilterMode.LINEAR, null, image);
    }

    private VkTexture(VkDevice dev, long uid, int w, int h, TextureFormat format, int vkFormat, int samples, int levels, boolean renderTarget,
                      FilterMode filter, VkSharedImage shared, long image) {
        this.dev = dev;
        this.uid = uid;
        this.w = this.uw = w;
        this.h = this.uh = h;
        this.format = format;
        this.vkFormat = vkFormat;
        this.samples = samples;
        this.levels = levels;
        this.renderTarget = renderTarget;
        this.filter = filter;
        this.shared = shared;
        this.image = image;
        VkContext ctx = dev.context();
        if (shared != null) {
            this.imageView = shared.view;
            names.own(() -> shared.release(ctx));
        } else {
            this.imageView = view(ctx, dev.stack(), names, () -> ctx, image, vkFormat, VK_IMAGE_ASPECT_COLOR_BIT, 1);
        }
        if (fixed()) dev.made(names); // 配置を移さないので、作ったばかりのテクスチャの列には入れない
        else dev.made(this, names);
    }

    /** 読むだけの物か（画像とホストの物。配置は {@code SHADER_READ_ONLY_OPTIMAL} のまま）。 */
    private boolean fixed() { return shared == null || shared.fixed; }

    public int layout() { return fixed() ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : shared.layout; }

    /** 記録中の命令が、配置を {@code layout} へ移した。 */
    public void layout(int layout) {
        if (fixed()) return;
        shared.layout = layout;
        movedIn = dev.recording();
    }

    /** 配置を記録 {@code recording} の中で移したか。 */
    boolean movedIn(long recording) { return movedIn == recording; }

    /** 描画先・送り先にするテクスチャか確かめる（画像とホストの物は読むだけ）。 */
    VkTexture writable() {
        if (fixed()) throw new IllegalArgumentException("書き換えない画像・ホストのテクスチャへは描けない");
        return this;
    }

    /** ほかの装置と分け合う実体（{@link VkDevice#shareTexture}。分け合えない物なら投げる）。 */
    VkSharedImage sharable() {
        if (shared == null || !shared.sharable()) throw new IllegalArgumentException("分け合えないテクスチャ（createImage の画像か、1 サンプルの色の描画先だけ）");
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
