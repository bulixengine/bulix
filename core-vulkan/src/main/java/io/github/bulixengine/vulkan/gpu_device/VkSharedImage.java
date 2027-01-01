package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;

import io.github.bulixengine.spi.gpu.description.FilterMode;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.spi.gpu.description.TextureFormat;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.vulkan.native_calls.VkStack;

/**
 * {@code VkImage} の実体 1 枚（BX-396・BX-403）。同じ {@code VkDevice} とキューの上の装置が、中身の決まった画像と描画先を、それぞれの {@link VkTexture} で
 * 一緒に使う。使う物を数え、最後の 1 つを（自分の提出が終わった後に）閉じた装置が、自分の関数の表で壊す（作った装置とその文脈は先に閉じていてよい）。
 */
final class VkSharedImage {
    final int w, h, vkFormat, samples, levels;
    final TextureFormat format;
    final FilterMode filter;
    final long image, view;
    private final OwnedResources names = new OwnedResources();
    /** 壊すのに使う文脈（作る間は作った文脈、その後は最後に閉じた装置の文脈）。 */
    private VkContext by;
    private int users = 1;
    /** 書き換えない画像か（配置は、送り終えた後の {@code SHADER_READ_ONLY_OPTIMAL} のまま）・描画先か。 */
    final boolean fixed, renderTarget;
    /** 今の配置。命令を書くたびに追う（描画先を分け合う装置の命令は 1 本の列に並ぶので、どの装置が書いても続きになる）。 */
    int layout;

    /** 中身の無い画像を作る（中身は {@link VkImageUploads} が送る）。 */
    static VkSharedImage image(VkContext ctx, VkStack stack, TextureDesc desc) {
        return new VkSharedImage(ctx, stack, desc, 1, true);
    }

    /** {@code desc} の、中身の決まらない画像を作る（{@code samples} は装置の上限に丸めた数。{@code fixed} なら書き換えない画像）。 */
    VkSharedImage(VkContext ctx, VkStack stack, TextureDesc desc, int samples, boolean fixed) {
        this.w = desc.width();
        this.h = desc.height();
        this.format = desc.format();
        this.filter = desc.filter();
        this.samples = samples;
        this.levels = desc.mipLevels();
        this.fixed = fixed;
        this.renderTarget = desc.renderTarget();
        this.layout = fixed ? VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL : VK_IMAGE_LAYOUT_UNDEFINED;
        this.vkFormat = VkPipelines.vkFormat(format, ctx.depthFormat);
        this.by = ctx;
        try {
            this.image = VkTexture.image(ctx, stack, names, () -> by, w, h, vkFormat, samples, usage(), levels);
            this.view = VkTexture.view(ctx, stack, names, () -> by, image, vkFormat,
                    format == TextureFormat.DEPTH24 ? VK_IMAGE_ASPECT_DEPTH_BIT : VK_IMAGE_ASPECT_COLOR_BIT, levels);
        } catch (RuntimeException | Error e) {
            names.closeAfter(e);
            throw e;
        }
    }

    private int usage() {
        if (format == TextureFormat.DEPTH24) return VK_IMAGE_USAGE_DEPTH_STENCIL_ATTACHMENT_BIT;
        if (samples > 1) return VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT;
        return VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT
                | (renderTarget ? VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT : 0);
    }

    /** ほかの装置と分け合えるか（画像と、1 サンプルの色の描画先）。 */
    boolean sharable() { return fixed || renderTarget && samples == 1 && format != TextureFormat.DEPTH24; }

    /** 使う物を 1 つ増やす。 */
    synchronized void share() {
        if (users == 0) throw new IllegalStateException("閉じたテクスチャ");
        users++;
    }

    /** 使い終えた（文脈 {@code ctx} の装置の提出は、もう読み終えている）。最後の 1 つなら壊す。 */
    synchronized void release(VkContext ctx) {
        if (--users > 0) return;
        by = ctx;
        names.close();
    }

    /** 使う物を作れなかった・中身を送れなかった: 壊す。 */
    synchronized void abandon(Throwable cause) {
        users = 0;
        names.closeAfter(cause);
    }
}
