package io.github.bulixengine.vulkan;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.GpuSurface;
import java.util.function.BooleanSupplier;

/**
 * {@link VkDevice}（および任意で {@link VkSwapchain}）を {@link GpuSurface} へ適合させるホスト実装。
 * ヘッドレス時はスワップチェーンを作らずオフスクリーン描画・GPU タイムスタンプ計測のみを行い、
 * {@code VkSurfaceKHR} が渡された場合は {@link #present} でウィンドウへ転送する。
 */
public final class VkSurfaceHost implements GpuSurface {
    /** 任意の窓の系との連携（窓の系への依存を持ち込まないためのコールバック）。 */
    public record WindowCallbacks(
            BooleanSupplier shouldClose,
            Runnable pollEvents,
            long windowHandle,
            Runnable onClose) {
        public static final WindowCallbacks NONE = new WindowCallbacks(() -> false, () -> {}, 0L, () -> {});
    }

    private final OwnedResources mine = new OwnedResources();
    private final VkDevice device;
    private final VkSwapchain swapchain;
    private final WindowCallbacks callbacks;
    private boolean timingEnabled;

    /** ヘッドレス用ホストを構築する。 */
    public VkSurfaceHost(boolean validation) {
        this(VkContext.createHeadless(validation), true, 0L, 0, 0, null);
    }

    /**
     * 既存 {@link VkContext} 上でヘッドレスまたはスワップチェーン付きホストを構築する。{@code ownsContext} なら {@code ctx} の持ち主になる
     * （作れなかったときも閉じる）。{@code callbacks} の {@code onClose} は、作れた面を閉じるときだけ最後に呼ぶ。
     */
    public VkSurfaceHost(VkContext ctx, boolean ownsContext, long surface, int widthPx, int heightPx,
                         WindowCallbacks callbacks) {
        this.callbacks = callbacks != null ? callbacks : WindowCallbacks.NONE;
        this.device = mine.own(new VkDevice(ctx, ownsContext));
        try {
            this.swapchain = surface != 0L ? mine.own(new VkSwapchain(device, surface, widthPx, heightPx)) : null;
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    public VkDevice vkDevice() {
        return device;
    }

    public VkSwapchain swapchain() {
        return swapchain;
    }

    public int validationErrorCount() {
        return device.validationErrorCount();
    }

    @Override
    public GpuDevice device() {
        return device;
    }

    @Override
    public boolean enableGpuTiming() {
        timingEnabled = true;
        device.setTimingEnabled(true);
        return true;
    }

    @Override
    public double lastGpuMillis() {
        return device.lastGpuMillis();
    }

    @Override
    public void beginTiming() {
        if (timingEnabled) device.setTimingEnabled(true);
    }

    @Override
    public void endTiming() {
        // Vulkan 側タイムスタンプは VkDevice.submitFrame()/flushFrame() で取得・計算される
    }

    @Override
    public void waitForRender() {
        device.waitIdle();
    }

    @Override
    public void finish() {
        device.waitIdle();
    }

    @Override
    public void present(GpuTexture colorTarget, int width, int height) {
        if (swapchain != null && colorTarget != null) {
            swapchain.present(colorTarget, width, height);
        }
    }

    @Override
    public boolean shouldClose() {
        return callbacks.shouldClose().getAsBoolean();
    }

    @Override
    public void pollEvents() {
        callbacks.pollEvents().run();
    }

    @Override
    public long windowHandle() {
        return callbacks.windowHandle();
    }

    @Override
    public void close() {
        if (mine.isClosed()) return;
        OwnedResources all = new OwnedResources();
        all.own(callbacks.onClose()::run);
        all.own(mine);
        all.close();
    }
}
