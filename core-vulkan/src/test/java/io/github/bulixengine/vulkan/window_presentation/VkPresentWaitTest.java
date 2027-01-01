package io.github.bulixengine.vulkan.window_presentation;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.spi.gpu.GpuFrame;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.LoadOp;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.vulkan.VkSurfaceHost;
import io.github.bulixengine.vulkan.gpu_device.FaultyVk;
import io.github.bulixengine.vulkan.gpu_device.VkContext;
import org.junit.jupiter.api.Test;

/**
 * 窓への提示が、今のフレームの描画も直前の提示も待たないこと（BX-371 ②。{@link VkPresentRing}）。GPU の代わりの {@link FaultyVk} は、CPU が
 * フェンスを待ったときだけ仕事を終えるので、終わっていない仕事の数で、待った相手が分かる。
 *
 * <p>何が壊れていたか: 提示のたびに写し終わりを待ったので、CPU は毎フレーム GPU の描画が全て終わるまで止まり、終わっていない仕事は
 * いつも 0 だった。</p>
 */
class VkPresentWaitTest {
    private final Faults faults = new Faults();
    private final FaultyVk vk = new FaultyVk(faults);

    private VkSurfaceHost window() {
        VkContext ctx = new VkContext(vk, false, VkContext.win32SurfaceExtensions(), true);
        return new VkSurfaceHost(ctx, true, ctx.createWin32Surface(1, 2), 64, 48);
    }

    private static void show(VkSurfaceHost host, GpuTexture shown) {
        GpuFrame f = host.device().beginFrame();
        f.beginPass(shown, LoadOp.CLEAR, 0xFF336699, null).end();
        f.end();
        host.present(shown, 64, 48);
    }

    @Test
    void aPresentOnlyWaitsForTheOneBeforeThePreviousOne() {
        try (VkSurfaceHost host = window()) {
            GpuTexture shown = host.device().createTexture(TextureDesc.rgba8(64, 48, true));
            for (int i = 1; i <= 12; i++) {
                show(host, shown);
                // 直前のフレームの描画と提示・今のフレームの描画と提示
                assertEquals(Math.min(2 * i, 2 * VkPresentRing.SLOTS), vk.unfinished(), i + " 枚目");
            }
        }
        faults.assertNothingLeft("閉じた後");
    }

    /** 帯を毎フレーム替えても待たない（写している途中のバッファを書き換えないように、枠ごとに持つ）。 */
    @Test
    void changingTheBandDoesNotWaitEither() {
        try (VkSurfaceHost host = window()) {
            GpuTexture shown = host.device().createTexture(TextureDesc.rgba8(64, 48, true));
            for (int i = 1; i <= 12; i++) {
                int h = 4 + i % 5;
                host.swapchain().topBand(new int[64 * h], 64, h);
                show(host, shown);
                assertEquals(Math.min(2 * i, 2 * VkPresentRing.SLOTS), vk.unfinished(), i + " 枚目");
            }
        }
        faults.assertNothingLeft("閉じた後");
    }
}
