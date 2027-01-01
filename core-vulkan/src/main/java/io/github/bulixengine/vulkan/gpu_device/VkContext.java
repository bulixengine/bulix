package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static io.github.bulixengine.vulkan.native_calls.VkStack.getInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.getLong;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putInt;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putLong;
import static io.github.bulixengine.vulkan.native_calls.VkStack.putPtr;
import static java.lang.foreign.ValueLayout.ADDRESS;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkLoader;
import io.github.bulixengine.vulkan.native_calls.VkProcs;
import io.github.bulixengine.vulkan.native_calls.VkStack;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Vulkan 1.1 インスタンス・物理/論理デバイス・グラフィックスキューの管理（BX-077。計画書 §3.8 BX-259 ⑤ で LWJGL から FFM へ移した）。
 *
 * <p>必須拡張なしでヘッドレス（窓なし）に初期化でき、検証レイヤ（{@code VK_LAYER_KHRONOS_validation}）が利用可能かつ有効化された場合は
 * {@code VK_EXT_debug_utils} でエラー／警告件数を捕捉する。関数は {@link VkLoader} がローダから引いた {@link VkFunctions} で呼ぶ。
 * 窓へ出すときは面の拡張（{@link #win32SurfaceExtensions()}）付きで作り、{@link #createWin32Surface} で窓の面を作る。</p>
 */
public final class VkContext implements io.github.bulixengine.spi.gpu.GpuContext {
    private static final String VALIDATION_LAYER = "VK_LAYER_KHRONOS_validation";
    private static final String PORTABILITY_SUBSET = "VK_KHR_portability_subset";
    /** {@code VK_MAKE_API_VERSION(0, 1, 1, 0)}。 */
    static final int VK_API_VERSION_1_1 = (1 << 22) | (1 << 12);
    private static final int ENGINE_VERSION_1_0_0 = 1 << 22;

    /** 自分が開いた物（関数の引き元・インスタンス・検証の知らせの受け口・面・装置）。借りた物は入れない。 */
    private final OwnedResources mine = new OwnedResources();
    /** 窓の面。装置（スワップチェーン）より後に壊す。 */
    private final OwnedResources surfaces = new OwnedResources();
    public final VkFunctions vk;
    final long instance;
    public final long physicalDevice;
    public final long device;
    public final long graphicsQueue;
    final int graphicsQueueFamily;
    public final boolean swapchainEnabled;
    public final boolean validationActive;
    final int depthFormat;

    // 選んだ物理デバイスの性質と限界（作るときに 1 度だけ読む）
    final int apiVersion;
    final int deviceType;
    final int maxImageDimension2D;
    final int maxTexelBufferElements;
    final long minUniformBufferOffsetAlignment;
    final int framebufferColorSampleCounts;
    final int framebufferDepthSampleCounts;
    final boolean timestampComputeAndGraphics;
    final float timestampPeriod;
    private final int[] memoryTypeFlags;

    private final AtomicInteger validationErrorCount = new AtomicInteger();
    private final List<String> validationMessages = new CopyOnWriteArrayList<>();
    private volatile boolean closed;
    /**
     * キューへの送出・提示・装置の待ちを直列にする鍵（Vulkan はキューと {@code vkDeviceWaitIdle} に外からの同期を求める。エンジンの
     * 1 つの装置を複数のビューが別々のスレッドから使う。BX-362C）。
     */
    public final Object queueLock = new Object();

    /** ホストが作った Vulkan のハンドルを借りる（BX-108）。インスタンス・デバイスはホストのもので、{@link #close} は破棄しない。 */
    VkContext(VkProcs loader, long instanceHandle, long physicalDeviceHandle, long deviceHandle, int queueFamily, long queueHandle) {
        mine.own(loader);
        mine.own(surfaces);
        try (Arena tmp = Arena.ofConfined()) {
            this.vk = loader.functions(instanceHandle, deviceHandle);
            this.instance = instanceHandle;
            this.physicalDevice = physicalDeviceHandle;
            this.device = deviceHandle;
            MemorySegment props = tmp.allocate(VkPhysicalDeviceProperties.SIZEOF, 8);
            vk.vkGetPhysicalDeviceProperties(physicalDevice, props.address());
            this.apiVersion = getInt(props, VkPhysicalDeviceProperties.apiVersion);
            if (Integer.compareUnsigned(apiVersion, VK_API_VERSION_1_1) < 0) {
                throw new IllegalArgumentException("ホストの Vulkan デバイスは 1.1 以上が必要（apiVersion=0x" + Integer.toHexString(apiVersion) + "）");
            }
            int[] flags = queueFamilyFlags(tmp, physicalDevice);
            if (queueFamily < 0 || queueFamily >= flags.length) {
                throw new IllegalArgumentException("queueFamily=" + queueFamily + " は存在しない（" + flags.length + " 個）");
            }
            if ((flags[queueFamily] & VK_QUEUE_GRAPHICS_BIT) == 0) {
                throw new IllegalArgumentException("queueFamily=" + queueFamily + " はグラフィックス非対応");
            }
            this.graphicsQueue = queueHandle;
            this.graphicsQueueFamily = queueFamily;
            this.swapchainEnabled = false;
            this.validationActive = false;
            this.deviceType = getInt(props, VkPhysicalDeviceProperties.deviceType);
            long lim = VkPhysicalDeviceProperties.limits;
            this.maxImageDimension2D = getInt(props, lim + VkPhysicalDeviceLimits.maxImageDimension2D);
            this.maxTexelBufferElements = getInt(props, lim + VkPhysicalDeviceLimits.maxTexelBufferElements);
            this.minUniformBufferOffsetAlignment = getLong(props, lim + VkPhysicalDeviceLimits.minUniformBufferOffsetAlignment);
            this.framebufferColorSampleCounts = getInt(props, lim + VkPhysicalDeviceLimits.framebufferColorSampleCounts);
            this.framebufferDepthSampleCounts = getInt(props, lim + VkPhysicalDeviceLimits.framebufferDepthSampleCounts);
            this.timestampComputeAndGraphics = getInt(props, lim + VkPhysicalDeviceLimits.timestampComputeAndGraphics) != 0;
            this.timestampPeriod = props.get(JAVA_FLOAT, lim + VkPhysicalDeviceLimits.timestampPeriod);
            this.memoryTypeFlags = memoryTypeFlags(tmp);
            this.depthFormat = pickDepthFormat(tmp);
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /**
     * ホストが作った {@code VkInstance}・{@code VkPhysicalDevice}・{@code VkDevice}・グラフィックスキューの上にコンテキストを作る。
     * ハンドルはホストの所有で、{@link #close} は破棄しない。Vulkan 1.1 以上・グラフィックス対応のキューファミリが必要。
     *
     * @throws java.lang.IllegalArgumentException 1.1 未満・キューファミリがグラフィックス非対応のとき
     */
    public static VkContext adopt(long instance, long physicalDevice, long device, int queueFamily, long queue) {
        return new VkContext(new VkLoader(), instance, physicalDevice, device, queueFamily, queue);
    }

    /** 装置の全ての仕事を待つ（キューを使う他のスレッドと直列に）。 */
    void deviceWaitIdle() {
        synchronized (queueLock) {
            vkCheck(vk.vkDeviceWaitIdle(device), "vkDeviceWaitIdle");
        }
    }

    /** ホストへ渡す・テストが比べるためのネイティブハンドル。 */
    public long instanceHandle() { return instance; }
    public long physicalDeviceHandle() { return physicalDevice; }
    public long deviceHandle() { return device; }
    public long queueHandle() { return graphicsQueue; }
    public int queueFamily() { return graphicsQueueFamily; }

    /** 関数の引き元 {@code loader} の持ち主になり、自前のインスタンスと装置を作る（作れなければ、作った物と {@code loader} を閉じて投げる）。 */
    public VkContext(VkProcs loader, boolean requestValidation, Collection<String> instanceExtensions, boolean enableSwapchain) {
        mine.own(loader);
        try (Arena tmp = Arena.ofConfined()) {
            VkFunctions global = loader.functions(0L, 0L);
            Set<String> availLayers = names(tmp, global, true, 0L);
            Set<String> availExts = names(tmp, global, false, 0L);

            List<String> enabledLayers = new ArrayList<>();
            boolean hasValidationLayer = requestValidation && availLayers.contains(VALIDATION_LAYER);
            if (hasValidationLayer) enabledLayers.add(VALIDATION_LAYER);
            List<String> enabledExts = new ArrayList<>();
            if (instanceExtensions != null) {
                for (String ext : instanceExtensions) if (!enabledExts.contains(ext)) enabledExts.add(ext);
            }
            boolean hasDebugUtils = hasValidationLayer && availExts.contains(VK_EXT_DEBUG_UTILS_EXTENSION_NAME);
            if (hasDebugUtils && !enabledExts.contains(VK_EXT_DEBUG_UTILS_EXTENSION_NAME)) enabledExts.add(VK_EXT_DEBUG_UTILS_EXTENSION_NAME);
            boolean hasPortabilityEnum = availExts.contains(VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME);
            if (hasPortabilityEnum && !enabledExts.contains(VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME)) {
                enabledExts.add(VK_KHR_PORTABILITY_ENUMERATION_EXTENSION_NAME);
            }

            MemorySegment app = tmp.allocate(VkApplicationInfo.SIZEOF, 8);
            putInt(app, VkApplicationInfo.sType, VK_STRUCTURE_TYPE_APPLICATION_INFO);
            putPtr(app, VkApplicationInfo.pApplicationName, tmp.allocateFrom("Bulix"));
            putInt(app, VkApplicationInfo.applicationVersion, ENGINE_VERSION_1_0_0);
            putPtr(app, VkApplicationInfo.pEngineName, tmp.allocateFrom("Bulix"));
            putInt(app, VkApplicationInfo.engineVersion, ENGINE_VERSION_1_0_0);
            putInt(app, VkApplicationInfo.apiVersion, VK_API_VERSION_1_1);

            MemorySegment ci = tmp.allocate(VkInstanceCreateInfo.SIZEOF, 8);
            putInt(ci, VkInstanceCreateInfo.sType, VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO);
            putPtr(ci, VkInstanceCreateInfo.pApplicationInfo, app);
            putInt(ci, VkInstanceCreateInfo.enabledLayerCount, enabledLayers.size());
            putLong(ci, VkInstanceCreateInfo.ppEnabledLayerNames, stringArray(tmp, enabledLayers));
            putInt(ci, VkInstanceCreateInfo.enabledExtensionCount, enabledExts.size());
            putLong(ci, VkInstanceCreateInfo.ppEnabledExtensionNames, stringArray(tmp, enabledExts));
            if (hasPortabilityEnum) putInt(ci, VkInstanceCreateInfo.flags, VK_INSTANCE_CREATE_ENUMERATE_PORTABILITY_BIT_KHR);

            MemorySegment dbgCi = null;
            if (hasDebugUtils) {
                Arena upcallArena = mine.own(Arena.ofShared()); // インスタンスを壊す間も呼ばれる
                MemorySegment callback = Linker.nativeLinker().upcallStub(
                        debugCallbackHandle(),
                        FunctionDescriptor.of(JAVA_INT, JAVA_INT, JAVA_INT, ADDRESS, ADDRESS), upcallArena);
                dbgCi = tmp.allocate(VkDebugUtilsMessengerCreateInfoEXT.SIZEOF, 8);
                putInt(dbgCi, VkDebugUtilsMessengerCreateInfoEXT.sType, VK_STRUCTURE_TYPE_DEBUG_UTILS_MESSENGER_CREATE_INFO_EXT);
                putInt(dbgCi, VkDebugUtilsMessengerCreateInfoEXT.messageSeverity,
                        VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_SEVERITY_WARNING_BIT_EXT);
                putInt(dbgCi, VkDebugUtilsMessengerCreateInfoEXT.messageType,
                        VK_DEBUG_UTILS_MESSAGE_TYPE_VALIDATION_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_TYPE_PERFORMANCE_BIT_EXT);
                putPtr(dbgCi, VkDebugUtilsMessengerCreateInfoEXT.pfnUserCallback, callback);
                putPtr(ci, VkInstanceCreateInfo.pNext, dbgCi); // 作る・壊すときの検証も拾う
            }

            MemorySegment p = tmp.allocate(JAVA_LONG);
            vkCheck(global.vkCreateInstance(ci.address(), 0L, p.address()), "vkCreateInstance");
            long inst = p.get(JAVA_LONG, 0);
            VkFunctions[] table = new VkFunctions[1];
            mine.own(() -> (table[0] != null ? table[0] : loader.functions(inst, 0L)).vkDestroyInstance(inst, 0L)); // 次の行が投げても壊せる
            VkFunctions fns = table[0] = loader.functions(inst, 0L);
            if (hasDebugUtils) {
                vkCheck(fns.vkCreateDebugUtilsMessengerEXT(inst, dbgCi.address(), 0L, p.address()), "vkCreateDebugUtilsMessengerEXT");
                long messenger = p.get(JAVA_LONG, 0);
                mine.own(() -> fns.vkDestroyDebugUtilsMessengerEXT(inst, messenger, 0L));
            }
            mine.own(surfaces);

            long[] pick = pickPhysicalDevice(tmp, fns, inst, enableSwapchain);
            long phys = pick[0];
            int family = (int) pick[1];

            MemorySegment qci = tmp.allocate(VkDeviceQueueCreateInfo.SIZEOF, 8);
            putInt(qci, VkDeviceQueueCreateInfo.sType, VK_STRUCTURE_TYPE_DEVICE_QUEUE_CREATE_INFO);
            putInt(qci, VkDeviceQueueCreateInfo.queueFamilyIndex, family);
            putInt(qci, VkDeviceQueueCreateInfo.queueCount, 1);
            putPtr(qci, VkDeviceQueueCreateInfo.pQueuePriorities, tmp.allocateFrom(JAVA_FLOAT, 1.0f));
            List<String> devExts = new ArrayList<>();
            if (enableSwapchain) devExts.add(VK_KHR_SWAPCHAIN_EXTENSION_NAME);
            if (names(tmp, fns, false, phys).contains(PORTABILITY_SUBSET)) devExts.add(PORTABILITY_SUBSET);
            MemorySegment dci = tmp.allocate(VkDeviceCreateInfo.SIZEOF, 8);
            putInt(dci, VkDeviceCreateInfo.sType, VK_STRUCTURE_TYPE_DEVICE_CREATE_INFO);
            putInt(dci, VkDeviceCreateInfo.queueCreateInfoCount, 1);
            putPtr(dci, VkDeviceCreateInfo.pQueueCreateInfos, qci);
            putInt(dci, VkDeviceCreateInfo.enabledExtensionCount, devExts.size());
            putLong(dci, VkDeviceCreateInfo.ppEnabledExtensionNames, stringArray(tmp, devExts));
            vkCheck(fns.vkCreateDevice(phys, dci.address(), 0L, p.address()), "vkCreateDevice");
            long logDev = p.get(JAVA_LONG, 0);
            mine.own(() -> fns.vkDestroyDevice(logDev, 0L));
            VkFunctions devFns = loader.functions(inst, logDev);
            devFns.vkGetDeviceQueue(logDev, family, 0, p.address());

            this.vk = devFns;
            this.instance = inst;
            this.physicalDevice = phys;
            this.device = logDev;
            this.graphicsQueue = p.get(JAVA_LONG, 0);
            this.graphicsQueueFamily = family;
            this.swapchainEnabled = enableSwapchain;
            this.validationActive = hasValidationLayer;
            MemorySegment props = tmp.allocate(VkPhysicalDeviceProperties.SIZEOF, 8);
            vk.vkGetPhysicalDeviceProperties(phys, props.address());
            this.apiVersion = getInt(props, VkPhysicalDeviceProperties.apiVersion);
            this.deviceType = getInt(props, VkPhysicalDeviceProperties.deviceType);
            long lim = VkPhysicalDeviceProperties.limits;
            this.maxImageDimension2D = getInt(props, lim + VkPhysicalDeviceLimits.maxImageDimension2D);
            this.maxTexelBufferElements = getInt(props, lim + VkPhysicalDeviceLimits.maxTexelBufferElements);
            this.minUniformBufferOffsetAlignment = getLong(props, lim + VkPhysicalDeviceLimits.minUniformBufferOffsetAlignment);
            this.framebufferColorSampleCounts = getInt(props, lim + VkPhysicalDeviceLimits.framebufferColorSampleCounts);
            this.framebufferDepthSampleCounts = getInt(props, lim + VkPhysicalDeviceLimits.framebufferDepthSampleCounts);
            this.timestampComputeAndGraphics = getInt(props, lim + VkPhysicalDeviceLimits.timestampComputeAndGraphics) != 0;
            this.timestampPeriod = props.get(JAVA_FLOAT, lim + VkPhysicalDeviceLimits.timestampPeriod);
            this.memoryTypeFlags = memoryTypeFlags(tmp);
            this.depthFormat = pickDepthFormat(tmp);
            mine.own(this::deviceWaitIdle);
        } catch (RuntimeException | Error e) {
            mine.closeAfter(e);
            throw e;
        }
    }

    /** 窓・面なしのヘッドレス Vulkan 1.1 コンテキストを作る。 */
    public static VkContext createHeadless(boolean validation) {
        return new VkContext(new VkLoader(), validation, List.of(), false);
    }

    /** スワップチェーン拡張（{@code VK_KHR_swapchain}）と指定インスタンス拡張付きで作る。 */
    public static VkContext createForSurface(boolean validation, Collection<String> instanceExtensions) {
        return new VkContext(new VkLoader(), validation, instanceExtensions, true);
    }

    /** Win32 の窓の面を作るのに要るインスタンスの拡張（{@code VK_KHR_surface}・{@code VK_KHR_win32_surface}）。 */
    public static List<String> win32SurfaceExtensions() {
        return List.of(VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_WIN32_SURFACE_EXTENSION_NAME);
    }

    /** Wayland の面を作るのに要るインスタンスの拡張（{@code VK_KHR_surface}・{@code VK_KHR_wayland_surface}。計画書 §3.8 BX-258 ③）。 */
    public static List<String> waylandSurfaceExtensions() {
        return List.of(VK_KHR_SURFACE_EXTENSION_NAME, VK_KHR_WAYLAND_SURFACE_EXTENSION_NAME);
    }

    /** Vulkan のローダを開けるか（Vulkan の初期化はしない）。 */
    public static boolean loaderAvailable() {
        return VkLoader.available();
    }

    /**
     * Win32 の窓 {@code hwnd}（モジュール {@code hinstance}）の {@code VkSurfaceKHR} を作る（{@link #win32SurfaceExtensions()} 付きで作った
     * コンテキストだけ）。面はこのコンテキストが持ち、{@link #close} で壊す。
     */
    public long createWin32Surface(long hinstance, long hwnd) {
        if (!vk.has("vkCreateWin32SurfaceKHR")) throw new IllegalStateException("VK_KHR_win32_surface を有効にしていない");
        try (Arena tmp = Arena.ofConfined()) {
            MemorySegment ci = tmp.allocate(VkWin32SurfaceCreateInfoKHR.SIZEOF, 8);
            putInt(ci, VkWin32SurfaceCreateInfoKHR.sType, VK_STRUCTURE_TYPE_WIN32_SURFACE_CREATE_INFO_KHR);
            putLong(ci, VkWin32SurfaceCreateInfoKHR.hinstance, hinstance);
            putLong(ci, VkWin32SurfaceCreateInfoKHR.hwnd, hwnd);
            MemorySegment p = tmp.allocate(JAVA_LONG);
            vkCheck(vk.vkCreateWin32SurfaceKHR(instance, ci.address(), 0L, p.address()), "vkCreateWin32SurfaceKHR");
            return own(p.get(JAVA_LONG, 0));
        }
    }

    /**
     * Wayland の面 {@code wl_surface}（接続 {@code wl_display}）の {@code VkSurfaceKHR} を作る（{@link #waylandSurfaceExtensions()} 付きで
     * 作ったコンテキストだけ。計画書 §3.8 BX-258 ③）。面の大きさはクライアントが決める（スワップチェーンの大きさが窓の面の大きさになる）。
     * 面はこのコンテキストが持ち、{@link #close} で壊す。
     */
    public long createWaylandSurface(long display, long surface) {
        if (!vk.has("vkCreateWaylandSurfaceKHR")) throw new IllegalStateException("VK_KHR_wayland_surface を有効にしていない");
        try (Arena tmp = Arena.ofConfined()) {
            MemorySegment ci = tmp.allocate(VkWaylandSurfaceCreateInfoKHR.SIZEOF, 8);
            putInt(ci, VkWaylandSurfaceCreateInfoKHR.sType, VK_STRUCTURE_TYPE_WAYLAND_SURFACE_CREATE_INFO_KHR);
            putLong(ci, VkWaylandSurfaceCreateInfoKHR.display, display);
            putLong(ci, VkWaylandSurfaceCreateInfoKHR.surface, surface);
            MemorySegment p = tmp.allocate(JAVA_LONG);
            vkCheck(vk.vkCreateWaylandSurfaceKHR(instance, ci.address(), 0L, p.address()), "vkCreateWaylandSurfaceKHR");
            return own(p.get(JAVA_LONG, 0));
        }
    }

    private long own(long surface) {
        surfaces.own(() -> vk.vkDestroySurfaceKHR(instance, surface, 0L));
        return surface;
    }

    public int validationErrorCount() {
        return validationErrorCount.get();
    }

    /**
     * 選んだデバイスが CPU 上のソフトウェア実装（Mesa の lavapipe など）か。GPU が無い環境では、これしか選べないことがある。
     * 試験の側が、ソフトウェア実装を GPU の比較から外すのに使う（WSL の lavapipe は backdrop-filter のぼかしのパイプラインを作るところで落ちる。BX-133A）。
     */
    public boolean isCpuDevice() {
        return deviceType == VK_PHYSICAL_DEVICE_TYPE_CPU;
    }

    public List<String> validationMessages() {
        return List.copyOf(validationMessages);
    }

    public boolean supportsPresent(long surface) {
        if (!swapchainEnabled || surface == 0L) return false;
        try (Arena tmp = Arena.ofConfined()) {
            MemorySegment supported = tmp.allocate(JAVA_INT);
            vkCheck(vk.vkGetPhysicalDeviceSurfaceSupportKHR(physicalDevice, graphicsQueueFamily, surface, supported.address()),
                    "vkGetPhysicalDeviceSurfaceSupportKHR");
            return supported.get(JAVA_INT, 0) == VK_TRUE;
        }
    }

    /** {@code typeFilter} の中に、{@code props} を全て持つメモリの型があるか。 */
    boolean hasMemoryType(int typeFilter, int props) {
        for (int i = 0; i < memoryTypeFlags.length; i++) if ((typeFilter & (1 << i)) != 0 && (memoryTypeFlags[i] & props) == props) return true;
        return false;
    }

    int findMemoryType(int typeFilter, int requiredProps, int preferredProps) {
        int fallback = -1;
        for (int i = 0; i < memoryTypeFlags.length; i++) {
            if ((typeFilter & (1 << i)) == 0) continue;
            int flags = memoryTypeFlags[i];
            if ((flags & (requiredProps | preferredProps)) == (requiredProps | preferredProps)) return i;
            if (fallback < 0 && (flags & requiredProps) == requiredProps) fallback = i;
        }
        if (fallback < 0) {
            throw new IllegalStateException("適合する Vulkan メモリ型が無い: props=0x" + Integer.toHexString(requiredProps));
        }
        return fallback;
    }

    /** 検証レイヤの知らせ（upcall。ドライバのスレッドから呼ばれることがある。例外を外へ出さない）。 */
    @SuppressWarnings("unused")
    /** 検証レイヤーの知らせの受け口の形（upcall の的。このコンテキストの {@link #onDebugMessage} に結ぶ）。 */
    @FunctionalInterface
    private interface DebugMessages {
        int call(int severity, int types, MemorySegment callbackData, MemorySegment userData);
    }

    private java.lang.invoke.MethodHandle debugCallbackHandle() {
        DebugMessages messages = this::onDebugMessage;
        try {
            return MethodHandles.lookup().findVirtual(DebugMessages.class, "call",
                    MethodType.methodType(int.class, int.class, int.class, MemorySegment.class, MemorySegment.class)).bindTo(messages);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private int onDebugMessage(int severity, int types, MemorySegment pData, MemorySegment userData) {
        try {
            if ((types & (VK_DEBUG_UTILS_MESSAGE_TYPE_VALIDATION_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_TYPE_PERFORMANCE_BIT_EXT)) == 0) return VK_FALSE;
            if ((severity & (VK_DEBUG_UTILS_MESSAGE_SEVERITY_ERROR_BIT_EXT | VK_DEBUG_UTILS_MESSAGE_SEVERITY_WARNING_BIT_EXT)) == 0) return VK_FALSE;
            MemorySegment data = pData.reinterpret(VkDebugUtilsMessengerCallbackDataEXT.SIZEOF);
            long msg = data.get(JAVA_LONG, VkDebugUtilsMessengerCallbackDataEXT.pMessage);
            String text = msg == 0L ? "" : MemorySegment.ofAddress(msg).reinterpret(Integer.MAX_VALUE).getString(0, StandardCharsets.UTF_8);
            validationErrorCount.incrementAndGet();
            if (validationMessages.size() < 64) validationMessages.add(text);
        } catch (Throwable ignored) {
            // upcall の外へ投げるとプロセスが落ちる
        }
        return VK_FALSE;
    }

    private static long[] pickPhysicalDevice(Arena tmp, VkFunctions fns, long inst, boolean requireSwapchain) {
        MemorySegment count = tmp.allocate(JAVA_INT);
        vkCheck(fns.vkEnumeratePhysicalDevices(inst, count.address(), 0L), "vkEnumeratePhysicalDevices");
        int n = count.get(JAVA_INT, 0);
        if (n == 0) throw new IllegalStateException("Vulkan 1.1 対応 GPU が見つからない");
        MemorySegment devices = tmp.allocate(JAVA_LONG, n);
        vkCheck(fns.vkEnumeratePhysicalDevices(inst, count.address(), devices.address()), "vkEnumeratePhysicalDevices");
        MemorySegment props = tmp.allocate(VkPhysicalDeviceProperties.SIZEOF, 8);
        long best = 0L;
        int bestFamily = -1;
        int bestScore = -1;
        for (int i = 0; i < count.get(JAVA_INT, 0); i++) {
            long pd = devices.getAtIndex(JAVA_LONG, i);
            fns.vkGetPhysicalDeviceProperties(pd, props.address());
            if (Integer.compareUnsigned(getInt(props, VkPhysicalDeviceProperties.apiVersion), VK_API_VERSION_1_1) < 0) continue;
            if (requireSwapchain && !names(tmp, fns, false, pd).contains(VK_KHR_SWAPCHAIN_EXTENSION_NAME)) continue;
            int fam = -1;
            int[] flags = queueFamilyFlags(tmp, fns, pd);
            for (int f = 0; f < flags.length && fam < 0; f++) if ((flags[f] & VK_QUEUE_GRAPHICS_BIT) != 0) fam = f;
            if (fam < 0) continue;
            int score = switch (getInt(props, VkPhysicalDeviceProperties.deviceType)) {
                case VK_PHYSICAL_DEVICE_TYPE_DISCRETE_GPU -> 400;
                case VK_PHYSICAL_DEVICE_TYPE_INTEGRATED_GPU -> 300;
                case VK_PHYSICAL_DEVICE_TYPE_VIRTUAL_GPU -> 200;
                case VK_PHYSICAL_DEVICE_TYPE_CPU -> 100;
                default -> 50;
            };
            if (score > bestScore) {
                bestScore = score;
                best = pd;
                bestFamily = fam;
            }
        }
        if (bestFamily < 0) throw new IllegalStateException("Vulkan 1.1 グラフィックスキューを持つ GPU が無い");
        return new long[]{best, bestFamily};
    }

    private int[] queueFamilyFlags(Arena tmp, long pd) {
        return queueFamilyFlags(tmp, vk, pd);
    }

    private static int[] queueFamilyFlags(Arena tmp, VkFunctions fns, long pd) {
        MemorySegment count = tmp.allocate(JAVA_INT);
        fns.vkGetPhysicalDeviceQueueFamilyProperties(pd, count.address(), 0L);
        int n = count.get(JAVA_INT, 0);
        MemorySegment qfs = tmp.allocate(VkQueueFamilyProperties.SIZEOF * Math.max(1, n), 8);
        fns.vkGetPhysicalDeviceQueueFamilyProperties(pd, count.address(), qfs.address());
        int[] out = new int[count.get(JAVA_INT, 0)];
        for (int i = 0; i < out.length; i++) out[i] = getInt(qfs, i * VkQueueFamilyProperties.SIZEOF + VkQueueFamilyProperties.queueFlags);
        return out;
    }

    private int[] memoryTypeFlags(Arena tmp) {
        MemorySegment mp = tmp.allocate(VkPhysicalDeviceMemoryProperties.SIZEOF, 8);
        vk.vkGetPhysicalDeviceMemoryProperties(physicalDevice, mp.address());
        int[] out = new int[getInt(mp, VkPhysicalDeviceMemoryProperties.memoryTypeCount)];
        for (int i = 0; i < out.length; i++) {
            out[i] = getInt(mp, VkPhysicalDeviceMemoryProperties.memoryTypes + i * VkMemoryType.SIZEOF + VkMemoryType.propertyFlags);
        }
        return out;
    }

    private int pickDepthFormat(Arena tmp) {
        MemorySegment fp = tmp.allocate(VkFormatProperties.SIZEOF, 8);
        for (int fmt : new int[]{VK_FORMAT_D24_UNORM_S8_UINT, VK_FORMAT_X8_D24_UNORM_PACK32, VK_FORMAT_D32_SFLOAT}) {
            vk.vkGetPhysicalDeviceFormatProperties(physicalDevice, fmt, fp.address());
            if ((getInt(fp, VkFormatProperties.optimalTilingFeatures) & VK_FORMAT_FEATURE_DEPTH_STENCIL_ATTACHMENT_BIT) != 0) return fmt;
        }
        throw new IllegalStateException("対応する深度テクスチャ形式が無い");
    }

    /** 層（{@code layers}）か拡張の名前の集合（{@code pd} が 0 ならインスタンスの拡張、そうでなければデバイスの拡張）。 */
    private static Set<String> names(Arena tmp, VkFunctions fns, boolean layers, long pd) {
        MemorySegment count = tmp.allocate(JAVA_INT);
        long stride = layers ? VkLayerProperties.SIZEOF : VkExtensionProperties.SIZEOF;
        String op = layers ? "vkEnumerateInstanceLayerProperties" : pd == 0L ? "vkEnumerateInstanceExtensionProperties" : "vkEnumerateDeviceExtensionProperties";
        vkCheck(enumerate(fns, layers, pd, count, 0L), op);
        int n = count.get(JAVA_INT, 0);
        Set<String> out = new HashSet<>(n * 2);
        if (n == 0) return out;
        MemorySegment buf = tmp.allocate(stride * n, 8);
        int err = enumerate(fns, layers, pd, count, buf.address());
        if (err != VK_SUCCESS && err != VK_INCOMPLETE) vkCheck(err, op);
        long nameOffset = layers ? VkLayerProperties.layerName : VkExtensionProperties.extensionName;
        for (int i = 0; i < count.get(JAVA_INT, 0); i++) out.add(VkStack.getString(buf, i * stride + nameOffset, 256));
        return out;
    }

    private static int enumerate(VkFunctions fns, boolean layers, long pd, MemorySegment count, long out) {
        if (layers) return fns.vkEnumerateInstanceLayerProperties(count.address(), out);
        if (pd == 0L) return fns.vkEnumerateInstanceExtensionProperties(0L, count.address(), out);
        return fns.vkEnumerateDeviceExtensionProperties(pd, 0L, count.address(), out);
    }

    private static long stringArray(Arena tmp, List<String> strings) {
        if (strings.isEmpty()) return 0L;
        MemorySegment arr = tmp.allocate(JAVA_LONG, strings.size());
        for (int i = 0; i < strings.size(); i++) arr.setAtIndex(JAVA_LONG, i, tmp.allocateFrom(strings.get(i)).address());
        return arr.address();
    }

    public static void vkCheck(int err, String op) {
        if (err != VK_SUCCESS) {
            throw new IllegalStateException("Vulkan エラー (" + op + "): VkResult=" + err);
        }
    }

    @Override
    public io.github.bulixengine.api.frame.GpuApi api() {
        return io.github.bulixengine.api.frame.GpuApi.VULKAN;
    }

    /** 壊したか（{@link #close} の後。エンジンの装置が閉じたかを試験が見る）。 */
    public boolean isClosed() {
        return closed;
    }

    /** 自分が開いた物を壊す（ホストから借りた装置とインスタンスは残す。待ちも呼び出し側の {@link VkDevice#close} が済ませている）。 */
    @Override
    public void close() {
        closed = true;
        mine.close();
    }
}
