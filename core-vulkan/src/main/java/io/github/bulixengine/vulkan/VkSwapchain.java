package io.github.bulixengine.vulkan;

import static io.github.bulixengine.vulkan.VkConst.*;
import static io.github.bulixengine.vulkan.VkStack.getInt;
import static io.github.bulixengine.vulkan.VkStack.putInt;
import static io.github.bulixengine.vulkan.VkStack.putLong;
import static io.github.bulixengine.vulkan.VkStack.putPtr;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.vulkan.VkStructs.*;
import java.lang.foreign.MemorySegment;

/**
 * {@code VK_KHR_swapchain} を用いたオンスクリーン提示（G3）。窓の系へ直接依存しないよう {@code VkSurfaceKHR} ハンドルを受け取り
 * （Win32 の窓は {@link VkContext#createWin32Surface}）、スワップチェーン画像のフォーマットと現在サイズに応じて
 * オフスクリーン描画結果テクスチャを {@code vkCmdBlitImage} で転送・提示する。
 *
 * <p>面の大きさをクライアントが決める窓の系（Wayland。{@code currentExtent} が決まっていない）では、出す絵の大きさが変われば
 * スワップチェーンをその大きさで作り直す。中身の上に帯（{@link #topBand}。Wayland の自前の枠の題の棒。計画書 §3.8 M6j ③）を置けば、
 * 画像の大きさは中身＋帯で、帯の画素はそのまま上へ写し、中身はその下へ置く。</p>
 */
public final class VkSwapchain implements AutoCloseable {
    private static final long ACQUIRE_TIMEOUT_NS = 5_000_000_000L;

    private final VkDevice device;
    private final VkContext ctx;
    private final VkFunctions vk;
    private final VkStack stack;
    private final long surface;

    private final OwnedResources mine = new OwnedResources();
    /** 今のスワップチェーンと、その画像の受け渡しのセマフォ（{@link #dropChain} で 1 度に捨てる。無ければ null）。 */
    private OwnedResources chain;
    private long swapchain;
    private long[] images = new long[0];
    private long[] renderFinishedSems = new long[0];
    private long imageAvailableSem;

    private int extentW;
    private int extentH;
    private int imageFormat;
    private int colorSpace;
    /** 面の大きさをクライアントが決めるか（{@code currentExtent} が {@code 0xFFFFFFFF}。Wayland）。 */
    private boolean clientSized;
    /** 中身の上の帯（無ければ null）。 */
    private Band band;
    /** 試験: 次に出す画像を読むか・読む先・読んだ画素（ARGB・行は上から）。 */
    private boolean capture;
    private VkMappedBuffer captureBuffer;
    private int[] captured;

    /** 上の帯の画素（スワップチェーンの画像と同じ並びの 4 バイトの画素・{@code width × height}・行は上から）を持つバッファ。 */
    record Band(VkMappedBuffer pixels, int width, int height) {
        long buffer() {
            return pixels.buffer;
        }
    }

    public VkSwapchain(VkDevice device, long surface, int width, int height) {
        if (device == null) throw new IllegalArgumentException("device is null");
        if (surface == 0L) throw new IllegalArgumentException("surface is null");
        this.device = device;
        this.ctx = device.context();
        this.vk = ctx.vk;
        this.stack = device.stack();
        this.surface = surface;
        if (!ctx.swapchainEnabled) throw new IllegalStateException("VkContext が VK_KHR_swapchain 拡張なしで作成されている");
        if (!ctx.supportsPresent(surface)) throw new IllegalStateException("グラフィックスキューが指定 VkSurfaceKHR の提示に対応していない");
        mine.own(() -> device.retire(captureBuffer));
        mine.own(() -> device.retire(band == null ? null : band.pixels()));
        try {
            recreate(width, height);
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    public int width() { return extentW; }
    public int height() { return extentH; }
    public int imageCount() { return images.length; }
    public int imageFormat() { return imageFormat; }

    /**
     * オフスクリーンカラーターゲットをスワップチェーン画像へ転送し提示する。
     * リサイズや {@code VK_ERROR_OUT_OF_DATE_KHR} 発生時は自動再構築してリトライする。
     *
     * <p>途中で失敗したら、スワップチェーンを捨てて投げる（受け取ったまま出せなかった画像と、合図したまま待たれないセマフォは、続けて使えない）。
     * 次の呼び出しが作り直す。</p>
     */
    public void present(GpuTexture colorTarget, int srcW, int srcH) {
        if (mine.isClosed() || !(colorTarget instanceof VkTexture srcTex)) return;
        int top = band != null ? band.height() : 0, wantW = srcW, wantH = srcH + top;
        if (extentW <= 0 || extentH <= 0 || (clientSized && (extentW != wantW || extentH != wantH))) {
            recreate(wantW, wantH);
            if (extentW <= 0 || extentH <= 0) return;
        }
        int capacity = extentW * extentH * 4;
        if (capture && (captureBuffer == null || captureBuffer.capacity < capacity)) {
            VkMappedBuffer old = captureBuffer;
            captureBuffer = device.mapped(capacity, VK_BUFFER_USAGE_TRANSFER_DST_BIT);
            device.retire(old);
        }
        int pres;
        try {
            int idx = acquire();
            if (idx < 0) {
                recreate(wantW, wantH);
                if (extentW <= 0 || extentH <= 0) return;
                idx = acquire();
                if (idx < 0) VkContext.vkCheck(VK_ERROR_OUT_OF_DATE_KHR, "vkAcquireNextImageKHR");
            }
            int seg = device.blitTextureToSwapchain(srcTex, images[idx], srcW, srcH, Math.min(top, extentH), extentW, extentH, band,
                    capture ? captureBuffer.buffer : 0L, imageAvailableSem, renderFinishedSems[idx]);
            pres = queuePresent(idx);
            device.awaitSegment(seg); // 帯と写しのバッファを次に書く前に、写し終わりを待つ
            if (pres != VK_ERROR_OUT_OF_DATE_KHR && pres != VK_SUBOPTIMAL_KHR) VkContext.vkCheck(pres, "vkQueuePresentKHR");
        } catch (RuntimeException | Error e) {
            OwnedResources undo = new OwnedResources();
            undo.own(this::dropChain);
            undo.closeAfter(e);
            throw e;
        }
        if (capture) {
            captured = readCapture(extentW, extentH);
            capture = false;
        }
        if (pres != VK_SUCCESS) recreate(wantW, wantH);
    }

    /** 次に出す画像の番号（面が変わって作り直しが要るなら -1）。 */
    private int acquire() {
        try (VkStack s = stack.push()) {
            MemorySegment index = s.calloc(4);
            int err = vk.vkAcquireNextImageKHR(ctx.device, swapchain, ACQUIRE_TIMEOUT_NS, imageAvailableSem, 0L, index.address());
            if (err == VK_ERROR_OUT_OF_DATE_KHR) return -1;
            if (err != VK_SUBOPTIMAL_KHR) VkContext.vkCheck(err, "vkAcquireNextImageKHR");
            return index.get(JAVA_INT, 0);
        }
    }

    private int queuePresent(int idx) {
        try (VkStack s = stack.push()) {
            MemorySegment pi = s.calloc(VkPresentInfoKHR.SIZEOF);
            putInt(pi, VkPresentInfoKHR.sType, VK_STRUCTURE_TYPE_PRESENT_INFO_KHR);
            putInt(pi, VkPresentInfoKHR.waitSemaphoreCount, 1);
            putPtr(pi, VkPresentInfoKHR.pWaitSemaphores, s.longs(renderFinishedSems[idx]));
            putInt(pi, VkPresentInfoKHR.swapchainCount, 1);
            putPtr(pi, VkPresentInfoKHR.pSwapchains, s.longs(swapchain));
            putPtr(pi, VkPresentInfoKHR.pImageIndices, s.ints(idx));
            synchronized (ctx.queueLock) {
                return vk.vkQueuePresentKHR(ctx.graphicsQueue, pi.address());
            }
        }
    }

    /**
     * 中身の上に置く帯を渡す（{@code argb} は事前乗算 ARGB・{@code width × height} 画素・行は上から。null で帯を外す）。次の
     * {@link #present} から画像の上 {@code height} 行に写す（窓の面の大きさは中身＋帯）。帯が変わるたびに呼ぶ。画像の並びが BGRA か
     * RGBA の 8 ビットの UNORM でなければ投げる。
     */
    public void topBand(int[] argb, int width, int height) {
        if (mine.isClosed()) return;
        if (argb == null || width <= 0 || height <= 0) {
            band(null);
            return;
        }
        boolean bgra = imageFormat == VK_FORMAT_B8G8R8A8_UNORM; // 中身の写しと同じく変換しない並び（UNORM）だけ
        if (!bgra && imageFormat != VK_FORMAT_R8G8B8A8_UNORM) {
            throw new IllegalStateException("帯を写せない画像の並び: " + imageFormat);
        }
        int bytes = width * height * 4;
        if (band == null || band.pixels().capacity < bytes) {
            band(new Band(device.mapped(bytes, VK_BUFFER_USAGE_TRANSFER_SRC_BIT), width, height));
        } else if (band.width() != width || band.height() != height) {
            band = new Band(band.pixels(), width, height);
        }
        java.nio.ByteBuffer map = band.pixels().map; // 小さな端の並びの int の ARGB は B・G・R・A のバイト
        for (int i = 0, n = width * height; i < n; i++) {
            int p = argb[i];
            map.putInt(i * 4, bgra ? p : (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16));
        }
    }

    /** 試験と診断用: 次に出す画像（中身と帯を写した後）を読む。読んだ画素は {@link #captured()}。 */
    public void captureNextPresent() {
        capture = true;
        captured = null;
    }

    /** 試験と診断用: {@link #captureNextPresent()} の後に出した画像の画素（ARGB・{@link #width()} × {@link #height()}・行は上から）。 */
    public int[] captured() {
        return captured;
    }

    private int[] readCapture(int w, int h) {
        boolean bgra = imageFormat == VK_FORMAT_B8G8R8A8_UNORM;
        int[] out = new int[w * h];
        for (int i = 0; i < out.length; i++) {
            int p = captureBuffer.map.getInt(i * 4);
            out[i] = bgra ? p : (p & 0xFF00FF00) | ((p >>> 16) & 0xFF) | ((p & 0xFF) << 16);
        }
        return out;
    }

    /** 帯を {@code next} に替え、前の画素は前の提示の写しが読み終えてから壊す。 */
    private void band(Band next) {
        Band old = band;
        band = next;
        if (old != null) device.retire(old.pixels());
    }

    /** 今のスワップチェーンを捨てる（次の {@link #present} が作り直す）。 */
    private void dropChain() {
        OwnedResources old = chain;
        chain = null;
        swapchain = 0L;
        extentW = 0;
        extentH = 0;
        images = new long[0];
        renderFinishedSems = new long[0];
        OwnedResources steps = new OwnedResources(); // 待ちに失敗しても捨てる
        steps.own(() -> mine.release(old));
        steps.own(device::waitIdle);
        steps.close();
    }

    /** 指定サイズに合わせてスワップチェーンを再構築する（失敗したら、前の物も途中の物も残さない）。 */
    public void recreate(int reqWidth, int reqHeight) {
        if (mine.isClosed()) return;
        device.waitIdle();
        OwnedResources old = chain, next = mine.own(new OwnedResources());
        try {
            build(next, reqWidth, reqHeight);
            chain = next;
            mine.release(old); // 渡した時点で古い方は使えない
        } catch (RuntimeException | Error e) {
            OwnedResources undo = new OwnedResources();
            undo.own(() -> mine.release(next));
            undo.own(this::dropChain);
            undo.closeAfter(e);
            throw e;
        }
    }

    /** 面の今の大きさのスワップチェーンを {@code owner} の下に作る（面の大きさが 0 なら何も作らない）。 */
    private void build(OwnedResources owner, int reqWidth, int reqHeight) {
        long oldSwapchain = swapchain;
        try (VkStack s = stack.push()) {
            MemorySegment caps = s.calloc(VkSurfaceCapabilitiesKHR.SIZEOF);
            VkContext.vkCheck(vk.vkGetPhysicalDeviceSurfaceCapabilitiesKHR(ctx.physicalDevice, surface, caps.address()),
                    "vkGetPhysicalDeviceSurfaceCapabilitiesKHR");
            long cur = VkSurfaceCapabilitiesKHR.currentExtent;
            int w;
            int h;
            clientSized = getInt(caps, cur + VkExtent2D.width) == 0xFFFFFFFF;
            if (!clientSized) {
                w = getInt(caps, cur + VkExtent2D.width);
                h = getInt(caps, cur + VkExtent2D.height);
            } else {
                w = clamp(reqWidth, getInt(caps, VkSurfaceCapabilitiesKHR.minImageExtent + VkExtent2D.width),
                        getInt(caps, VkSurfaceCapabilitiesKHR.maxImageExtent + VkExtent2D.width));
                h = clamp(reqHeight, getInt(caps, VkSurfaceCapabilitiesKHR.minImageExtent + VkExtent2D.height),
                        getInt(caps, VkSurfaceCapabilitiesKHR.maxImageExtent + VkExtent2D.height));
            }
            if (w <= 0 || h <= 0) {
                swapchain = 0L;
                extentW = 0;
                extentH = 0;
                images = new long[0];
                return;
            }

            pickSurfaceFormat(s);
            int presentMode = pickPresentMode(s);
            int minImages = getInt(caps, VkSurfaceCapabilitiesKHR.minImageCount) + 1;
            int maxImages = getInt(caps, VkSurfaceCapabilitiesKHR.maxImageCount);
            if (maxImages > 0 && minImages > maxImages) minImages = maxImages;
            int supported = getInt(caps, VkSurfaceCapabilitiesKHR.supportedUsageFlags);
            int usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT | VK_IMAGE_USAGE_TRANSFER_DST_BIT
                    | (supported & VK_IMAGE_USAGE_TRANSFER_SRC_BIT); // 読めれば読めるように（試験の写し）
            if ((supported & VK_IMAGE_USAGE_TRANSFER_DST_BIT) == 0) {
                usage = VK_IMAGE_USAGE_COLOR_ATTACHMENT_BIT;
            }

            MemorySegment ci = s.calloc(VkSwapchainCreateInfoKHR.SIZEOF);
            putInt(ci, VkSwapchainCreateInfoKHR.sType, VK_STRUCTURE_TYPE_SWAPCHAIN_CREATE_INFO_KHR);
            putLong(ci, VkSwapchainCreateInfoKHR.surface, surface);
            putInt(ci, VkSwapchainCreateInfoKHR.minImageCount, minImages);
            putInt(ci, VkSwapchainCreateInfoKHR.imageFormat, imageFormat);
            putInt(ci, VkSwapchainCreateInfoKHR.imageColorSpace, colorSpace);
            putInt(ci, VkSwapchainCreateInfoKHR.imageExtent + VkExtent2D.width, w);
            putInt(ci, VkSwapchainCreateInfoKHR.imageExtent + VkExtent2D.height, h);
            putInt(ci, VkSwapchainCreateInfoKHR.imageArrayLayers, 1);
            putInt(ci, VkSwapchainCreateInfoKHR.imageUsage, usage);
            putInt(ci, VkSwapchainCreateInfoKHR.imageSharingMode, VK_SHARING_MODE_EXCLUSIVE);
            putInt(ci, VkSwapchainCreateInfoKHR.preTransform, getInt(caps, VkSurfaceCapabilitiesKHR.currentTransform));
            putInt(ci, VkSwapchainCreateInfoKHR.compositeAlpha, pickCompositeAlpha(getInt(caps, VkSurfaceCapabilitiesKHR.supportedCompositeAlpha)));
            putInt(ci, VkSwapchainCreateInfoKHR.presentMode, presentMode);
            putInt(ci, VkSwapchainCreateInfoKHR.clipped, VK_TRUE);
            putLong(ci, VkSwapchainCreateInfoKHR.oldSwapchain, oldSwapchain);
            swapchain = VkNames.create(stack, owner, "vkCreateSwapchainKHR", p -> vk.vkCreateSwapchainKHR(ctx.device, ci.address(), 0L, p),
                    h1 -> vk.vkDestroySwapchainKHR(ctx.device, h1, 0L));
            extentW = w;
            extentH = h;

            MemorySegment count = s.calloc(4);
            VkContext.vkCheck(vk.vkGetSwapchainImagesKHR(ctx.device, swapchain, count.address(), 0L), "vkGetSwapchainImagesKHR(count)");
            MemorySegment pImgs = s.calloc(8L * count.get(JAVA_INT, 0));
            VkContext.vkCheck(vk.vkGetSwapchainImagesKHR(ctx.device, swapchain, count.address(), pImgs.address()), "vkGetSwapchainImagesKHR");
            int imgCount = count.get(JAVA_INT, 0);
            images = new long[imgCount];
            renderFinishedSems = new long[imgCount];
            imageAvailableSem = createSemaphore(owner);
            for (int i = 0; i < imgCount; i++) {
                images[i] = pImgs.getAtIndex(JAVA_LONG, i);
                renderFinishedSems[i] = createSemaphore(owner);
            }
        }
    }

    private long createSemaphore(OwnedResources owner) {
        try (VkStack s = stack.push()) {
            MemorySegment sci = s.calloc(VkSemaphoreCreateInfo.SIZEOF);
            putInt(sci, VkSemaphoreCreateInfo.sType, VK_STRUCTURE_TYPE_SEMAPHORE_CREATE_INFO);
            return VkNames.create(stack, owner, "vkCreateSemaphore", p -> vk.vkCreateSemaphore(ctx.device, sci.address(), 0L, p),
                    h -> vk.vkDestroySemaphore(ctx.device, h, 0L));
        }
    }

    private void pickSurfaceFormat(VkStack s) {
        MemorySegment count = s.calloc(4);
        VkContext.vkCheck(vk.vkGetPhysicalDeviceSurfaceFormatsKHR(ctx.physicalDevice, surface, count.address(), 0L),
                "vkGetPhysicalDeviceSurfaceFormatsKHR(count)");
        int n = count.get(JAVA_INT, 0);
        if (n == 0) throw new IllegalStateException("サーフェスフォーマットが 0 件");
        MemorySegment fmts = s.calloc(VkSurfaceFormatKHR.SIZEOF, n);
        VkContext.vkCheck(vk.vkGetPhysicalDeviceSurfaceFormatsKHR(ctx.physicalDevice, surface, count.address(), fmts.address()),
                "vkGetPhysicalDeviceSurfaceFormatsKHR");
        // オフスクリーンターゲットは線形 RGBA8_UNORM と同じ無変換提示（UNORM）を優先
        for (int i = 0; i < count.get(JAVA_INT, 0); i++) {
            int f = getInt(fmts, i * VkSurfaceFormatKHR.SIZEOF + VkSurfaceFormatKHR.format);
            int cs = getInt(fmts, i * VkSurfaceFormatKHR.SIZEOF + VkSurfaceFormatKHR.colorSpace);
            if ((f == VK_FORMAT_B8G8R8A8_UNORM || f == VK_FORMAT_R8G8B8A8_UNORM) && cs == VK_COLOR_SPACE_SRGB_NONLINEAR_KHR) {
                imageFormat = f;
                colorSpace = cs;
                return;
            }
        }
        imageFormat = getInt(fmts, VkSurfaceFormatKHR.format);
        colorSpace = getInt(fmts, VkSurfaceFormatKHR.colorSpace);
    }

    private int pickPresentMode(VkStack s) {
        MemorySegment count = s.calloc(4);
        VkContext.vkCheck(vk.vkGetPhysicalDeviceSurfacePresentModesKHR(ctx.physicalDevice, surface, count.address(), 0L),
                "vkGetPhysicalDeviceSurfacePresentModesKHR(count)");
        int n = count.get(JAVA_INT, 0);
        if (n == 0) return VK_PRESENT_MODE_FIFO_KHR;
        MemorySegment modes = s.calloc(4L * n);
        VkContext.vkCheck(vk.vkGetPhysicalDeviceSurfacePresentModesKHR(ctx.physicalDevice, surface, count.address(), modes.address()),
                "vkGetPhysicalDeviceSurfacePresentModesKHR");
        for (int i = 0; i < count.get(JAVA_INT, 0); i++) {
            if (modes.getAtIndex(JAVA_INT, i) == VK_PRESENT_MODE_MAILBOX_KHR) return VK_PRESENT_MODE_MAILBOX_KHR;
        }
        return VK_PRESENT_MODE_FIFO_KHR;
    }

    private static int pickCompositeAlpha(int mask) {
        for (int bit : new int[]{VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR, VK_COMPOSITE_ALPHA_INHERIT_BIT_KHR,
                VK_COMPOSITE_ALPHA_PRE_MULTIPLIED_BIT_KHR, VK_COMPOSITE_ALPHA_POST_MULTIPLIED_BIT_KHR}) {
            if ((mask & bit) != 0) return bit;
        }
        return VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR;
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    @Override
    public void close() {
        if (!mine.isClosed()) mine.own(device::waitIdle);
        mine.close();
    }
}
