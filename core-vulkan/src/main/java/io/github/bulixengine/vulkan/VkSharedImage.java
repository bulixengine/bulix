package io.github.bulixengine.vulkan;

import static io.github.bulixengine.vulkan.VkConst.*;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.FilterMode;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.TextureFormat;

/**
 * 中身の決まった {@code VkImage} 1 枚（M9-7）。同じ {@code VkDevice} とキューの上の装置が、それぞれの {@link VkTexture} で一緒に読む。使う物を数え、
 * 最後の 1 つを（自分の提出が終わった後に）閉じた装置が、自分の関数の表で壊す（作った装置とその文脈は先に閉じていてよい）。
 */
final class VkSharedImage {
    final int w, h, vkFormat;
    final TextureFormat format;
    final FilterMode filter;
    final long image, view;
    private final OwnedResources names = new OwnedResources();
    /** 壊すのに使う文脈（作る間は作った文脈、その後は最後に閉じた装置の文脈）。 */
    private VkContext by;
    private int users = 1;

    /** 中身の無い画像を作る（中身は {@link VkImageUploads} が送る）。 */
    VkSharedImage(VkContext ctx, VkStack stack, TextureDesc desc) {
        this.w = desc.width();
        this.h = desc.height();
        this.format = desc.format();
        this.filter = desc.filter();
        this.vkFormat = VkPipelines.vkFormat(format, ctx.depthFormat);
        this.by = ctx;
        try {
            this.image = VkTexture.image(ctx, stack, names, () -> by, w, h, vkFormat, 1,
                    VK_IMAGE_USAGE_SAMPLED_BIT | VK_IMAGE_USAGE_TRANSFER_SRC_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT, 1);
            this.view = VkTexture.view(ctx, stack, names, () -> by, image, vkFormat, VK_IMAGE_ASPECT_COLOR_BIT, 1);
        } catch (RuntimeException | Error e) {
            names.closeAfter(e);
            throw e;
        }
    }

    /** 使う物を 1 つ増やす。 */
    synchronized void share() {
        if (users == 0) throw new IllegalStateException("閉じた画像");
        users++;
    }

    /** 使い終えた（文脈 {@code ctx} の装置の提出は、もう読み終えている）。最後の 1 つなら壊す。 */
    synchronized void release(VkContext ctx) {
        if (--users > 0) return;
        by = ctx;
        names.close();
    }

    /** 中身を送れなかった: 壊す。 */
    synchronized void abandon(Throwable cause) {
        users = 0;
        names.closeAfter(cause);
    }
}
