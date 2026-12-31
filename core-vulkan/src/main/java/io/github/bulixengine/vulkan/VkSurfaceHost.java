package io.github.bulixengine.vulkan;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.vulkan.gpu_device.VkContext;
import io.github.bulixengine.vulkan.gpu_device.VkDevice;
import io.github.bulixengine.vulkan.window_presentation.VkSwapchain;
import java.util.List;
import java.util.function.ToLongFunction;

/**
 * {@link VkDevice}（および任意で {@link VkSwapchain}）を {@link GpuSurface} へ適合させるホスト実装。
 * ヘッドレス時はスワップチェーンを作らずオフスクリーン描画・GPU タイムスタンプ計測のみを行い、
 * {@code VkSurfaceKHR} が渡された場合は {@link #present} でウィンドウへ転送する。
 */
public final class VkSurfaceHost implements GpuSurface {
    private final OwnedResources mine = new OwnedResources();
    private final VkDevice device;
    private final VkSwapchain swapchain;
    private boolean timingEnabled;

    /** ヘッドレス用ホストを構築する。 */
    public VkSurfaceHost(boolean validation) {
        this(VkContext.createHeadless(validation), true, 0L, 0, 0);
    }

    /**
     * 既存 {@link VkContext} 上でヘッドレスまたはスワップチェーン付きホストを構築する。{@code ownsContext} なら {@code ctx} の持ち主になる
     * （作れなかったときも閉じる）。
     */
    public VkSurfaceHost(VkContext ctx, boolean ownsContext, long surface, int widthPx, int heightPx) {
        this.device = mine.own(new VkDevice(ctx, ownsContext));
        try {
            this.swapchain = surface != 0L ? mine.own(new VkSwapchain(device, surface, widthPx, heightPx)) : null;
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** Win32 の窓 {@code hwnd}（モジュール {@code hinstance}）へ出す面。 */
    public static VkSurfaceHost ofWin32Window(long hinstance, long hwnd, int widthPx, int heightPx) {
        return ofWindow(VkContext.win32SurfaceExtensions(), ctx -> ctx.createWin32Surface(hinstance, hwnd), widthPx, heightPx);
    }

    /** Wayland の面 {@code wl_surface}（接続 {@code wl_display}）へ出す面。 */
    public static VkSurfaceHost ofWaylandWindow(long display, long surface, int widthPx, int heightPx) {
        return ofWindow(VkContext.waylandSurfaceExtensions(), ctx -> ctx.createWaylandSurface(display, surface), widthPx, heightPx);
    }

    /** 窓ごとの文脈を作り、その上に窓の面を作る（面は文脈が持ち、閉じるときに消す）。 */
    private static VkSurfaceHost ofWindow(List<String> extensions, ToLongFunction<VkContext> createSurface, int widthPx, int heightPx) {
        VkContext ctx = VkContext.createForSurface(false, extensions);
        long surface;
        try {
            surface = createSurface.applyAsLong(ctx);
        } catch (RuntimeException | Error e) {
            OwnedResources made = new OwnedResources();
            made.own(ctx);
            made.closeAfter(e);
            throw e;
        }
        return new VkSurfaceHost(ctx, true, surface, widthPx, heightPx); // ctx の持ち主になる
    }

    public VkDevice vkDevice() {
        return device;
    }

    public VkSwapchain swapchain() {
        return swapchain;
    }

    /** 次に出す絵の上へ重ねる帯（窓の題の棒。{@code pixels} が null なら外す）。窓へ出す面だけ。 */
    public void topBand(int[] pixels, int width, int height) {
        swapchain.topBand(pixels, width, height);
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
    public void close() {
        mine.close();
    }
}
