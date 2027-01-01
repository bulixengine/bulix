package io.github.bulixengine.vulkan.gpu_device;

import static io.github.bulixengine.vulkan.native_calls.VkConst.*;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import io.github.bulixengine.test_support.Faults;
import io.github.bulixengine.vulkan.native_calls.VkFunctions;
import io.github.bulixengine.vulkan.native_calls.VkProcs;
import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 失敗を注入できる偽の Vulkan（BX-389）。関数の表の番地を全て Java の受け口にし、{@code VkResult} を返す関数を 1 つずつ {@link Faults} に数える
 * （失敗は {@code VK_ERROR_OUT_OF_HOST_MEMORY} を返し、何もしない。{@code vkDeviceWaitIdle} だけは装置を失った扱いで、出した仕事を全て終える）。
 *
 * <p>作った物・出した仕事が使っている物・画像の配置・フェンスとセマフォの合図を追い、もう無い物を使う・使用中の物を消す・違う配置から移す・
 * 待たれないセマフォへもう 1 度合図する、などを使い方の誤りとして {@link Faults#misuse} に渡す。</p>
 */
public final class FaultyVk implements VkProcs {
    /** この番号からがハンドル（番地・大きさと取り違えない、使われない番地）。 */
    private static final long HANDLE = 0x7A11_0000_0000_0000L;
    private static final int VK_ERROR_OUT_OF_HOST_MEMORY = -1;
    static final long PHYSICAL = HANDLE + 1, QUEUE = HANDLE + 2;
    private static final ThreadLocal<FaultyVk> CURRENT = new ThreadLocal<>();
    private static final Map<String, MemorySegment> STUBS = stubs();

    /** 記録の中の 1 つの画像の配置の決まり: {@code from}（{@code UNDEFINED} なら問わない）でなければならず、{@code to} になる。{@code after} の段の後に移る。 */
    private record Move(long image, int from, int to, int after) { }

    private static final class Cmd {
        final List<Move> moves = new ArrayList<>();
        final List<Long> uses = new ArrayList<>();
        boolean recording, executable;
    }

    private record Work(long fence, long cmd, Set<Long> uses) { }

    final Faults faults;
    /** 次の提示が「面が変わった」を返す。 */
    boolean outOfDate;
    /** 面の大きさ（{@code clientSized} なら出す側が決める）。 */
    int surfaceW = 64, surfaceH = 48;
    boolean clientSized;

    private final Arena arena = Arena.ofAuto();
    private final Map<Long, String> kinds = new HashMap<>();
    /** 持ち主と一緒に消える物（コマンドバッファ・記述子・スワップチェーンの画像）→ 持ち主。 */
    private final Map<Long, Long> children = new HashMap<>();
    /** 物 → その物が使い続ける物。 */
    private final Map<Long, List<Long>> holds = new HashMap<>();
    private final Map<Long, Integer> layouts = new HashMap<>();
    private final Map<Long, Long> sizes = new HashMap<>();
    private final Map<Long, Integer> maps = new HashMap<>();
    private final Map<Long, int[]> passLayouts = new HashMap<>();
    private final Map<Long, Cmd> cmds = new HashMap<>();
    private final List<Work> pending = new ArrayList<>();
    private final Set<Long> signaled = new HashSet<>();
    private final Map<Long, long[]> swapchains = new HashMap<>();
    private final Set<Long> acquired = new HashSet<>(), retired = new HashSet<>();
    private int turn;
    private long nextChild = HANDLE + (1L << 32);
    private final int loader;

    public FaultyVk(Faults faults) {
        this.faults = faults;
        this.loader = faults.made("loader");
        CURRENT.set(this);
    }

    @Override
    public VkFunctions functions(long instance, long device) {
        faults.step("functions");
        return new VkFunctions((name, level) -> STUBS.get(name));
    }

    @Override
    public void close() {
        faults.delete("loader", loader);
    }

    /** 出して、終わったと CPU がまだ知らない仕事の数。 */
    public int unfinished() { return pending.size(); }

    /** GPU が速く、待たない問い合わせの前に、出した仕事を終えている。 */
    boolean quick;

    /** 同じ装置の上の、2 つ目の文脈の関数の引き元（閉じるのは引き元ごと）。 */
    VkProcs another() {
        int own = faults.made("loader");
        return new VkProcs() {
            @Override public VkFunctions functions(long instance, long device) { return FaultyVk.this.functions(instance, device); }
            @Override public void close() { faults.delete("loader", own); }
        };
    }

    /** 種類 {@code kind} の、まだ消していない物の数。 */
    int live(String kind) { return (int) kinds.entrySet().stream().filter(e -> kind.equals(e.getValue()) && alive(e.getKey())).count(); }

    /** ホストが先に作った物（呼び出しは数えない）。 */
    long host(String kind) { return made(kind); }

    /** ホストが自分の物を消す（それより先に消すはずの物が残っていれば、使い方の誤り）。 */
    void hostCloses(long h) { destroy(kinds.get(h), h); }

    private static Map<String, MemorySegment> stubs() {
        try {
            MethodHandle call = MethodHandles.lookup().findStatic(FaultyVk.class, "call", MethodType.methodType(Object.class, String.class, Object[].class));
            Map<String, MemorySegment> out = new HashMap<>();
            for (Method m : VkFunctions.class.getDeclaredMethods()) {
                if (!m.getName().startsWith("vk")) continue;
                MemoryLayout[] args = new MemoryLayout[m.getParameterCount()];
                for (int i = 0; i < args.length; i++) {
                    Class<?> type = m.getParameterTypes()[i];
                    args[i] = type == int.class ? JAVA_INT : type == float.class ? JAVA_FLOAT : JAVA_LONG;
                }
                MethodHandle h = call.bindTo(m.getName()).asCollector(Object[].class, args.length)
                        .asType(MethodType.methodType(m.getReturnType(), m.getParameterTypes()));
                out.put(m.getName(), Linker.nativeLinker().upcallStub(h,
                        m.getReturnType() == int.class ? FunctionDescriptor.of(JAVA_INT, args) : FunctionDescriptor.ofVoid(args), Arena.global()));
            }
            return out;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    /** ネイティブの側からの呼び出し（投げると JVM が落ちるので、必ず結果を返す）。 */
    @SuppressWarnings("unused")
    private static Object call(String name, Object[] args) {
        FaultyVk vk = CURRENT.get();
        try {
            return vk.on(name, args);
        } catch (Throwable t) {
            vk.faults.misuse(name + " の偽物が落ちた: " + t + " @ " + t.getStackTrace()[0]);
            return VK_ERROR_OUT_OF_HOST_MEMORY;
        }
    }

    private static final Set<String> VOID = Set.of("vkUpdateDescriptorSets", "vkUnmapMemory", "vkFreeMemory");

    private Integer on(String name, Object[] a) {
        faults.watch.accept(name);
        boolean result = !name.startsWith("vkCmd") && !name.startsWith("vkDestroy") && !VOID.contains(name)
                && !name.endsWith("Requirements") && !name.endsWith("Properties") && !name.equals("vkGetDeviceQueue") || name.startsWith("vkEnumerate");
        if (result && faults.fails(name)) {
            if (!name.equals("vkDeviceWaitIdle")) return VK_ERROR_OUT_OF_HOST_MEMORY;
            while (!pending.isEmpty()) finish(pending.removeFirst()); // 失った装置のフェンスの待ちは、必ず戻る
            return VK_ERROR_DEVICE_LOST;
        }
        for (Object arg : a) if (arg instanceof Long h) check(name, h);
        if (name.startsWith("vkCmd")) record(name, a);
        else if (name.startsWith("vkDestroy")) destroy(name.substring(9), (long) a[a.length == 2 ? 0 : 1]);
        else if (name.startsWith("vkCreate")) create(name.substring(8), a);
        else return other(name, a);
        return VK_SUCCESS;
    }

    private void check(String name, long h) {
        if (isHandle(h) && !alive(h)) faults.misuse(name + ": もう無い物を使った " + label(h));
    }

    private static boolean isHandle(long h) { return h >= HANDLE && h < HANDLE + (1L << 40); }

    private boolean alive(long h) {
        Long parent = children.get(h);
        if (parent != null) return alive(parent);
        return h == PHYSICAL || h == QUEUE || kinds.containsKey(h) && faults.alive(kinds.get(h), h - HANDLE);
    }

    private String label(long h) { return kinds.getOrDefault(h, "子") + ":" + (h - HANDLE); }

    private static MemorySegment at(long p, long size) { return MemorySegment.ofAddress(p).reinterpret(size); }

    private static int i32(long p, long offset) { return at(p, offset + 4).get(JAVA_INT, offset); }

    private static long i64(long p, long offset) { return at(p, offset + 8).get(JAVA_LONG, offset); }

    private static void put(long p, long offset, int v) { at(p, offset + 4).set(JAVA_INT, offset, v); }

    private static void put(long p, long offset, long v) { at(p, offset + 8).set(JAVA_LONG, offset, v); }

    private long made(String kind) {
        long h = HANDLE + faults.made(kind);
        kinds.put(h, kind);
        return h;
    }

    private long child(long parent) {
        children.put(++nextChild, parent);
        return nextChild;
    }

    private void create(String kind, Object[] a) {
        long out = (long) a[a.length - 1], info = (long) a[a.length - 3];
        if (kind.equals("GraphicsPipelines")) kind = "Pipeline";
        if (kind.endsWith("SurfaceKHR")) kind = "SurfaceKHR";
        long h = made(kind);
        put(out, 0, h);
        List<Long> uses = new ArrayList<>();
        switch (kind) {
            case "Buffer" -> sizes.put(h, i64(info, VkBufferCreateInfo.size));
            case "BufferView" -> uses.add(i64(info, VkBufferViewCreateInfo.buffer));
            case "Image" -> layouts.put(h, VK_IMAGE_LAYOUT_UNDEFINED);
            case "ImageView" -> uses.add(i64(info, VkImageViewCreateInfo.image));
            case "Framebuffer" -> {
                for (int i = 0; i < i32(info, VkFramebufferCreateInfo.attachmentCount); i++) uses.add(i64(i64(info, VkFramebufferCreateInfo.pAttachments), 8L * i));
            }
            case "RenderPass" -> {
                int[] l = new int[i32(info, VkRenderPassCreateInfo.attachmentCount)];
                for (int i = 0; i < l.length; i++) l[i] = i32(i64(info, VkRenderPassCreateInfo.pAttachments), i * VkAttachmentDescription.SIZEOF + VkAttachmentDescription.initialLayout);
                passLayouts.put(h, l);
            }
            case "Pipeline" -> {
                check("vkCreateGraphicsPipelines", i64(info, VkGraphicsPipelineCreateInfo.layout));
                check("vkCreateGraphicsPipelines", i64(info, VkGraphicsPipelineCreateInfo.renderPass));
            }
            case "SwapchainKHR" -> {
                long old = i64(info, VkSwapchainCreateInfoKHR.oldSwapchain);
                for (long s : swapchains.keySet()) if (s != old && alive(s) && !retired.contains(s)) faults.misuse("面のスワップチェーンが 2 つ: " + label(s));
                if (old != 0L) {
                    check("vkCreateSwapchainKHR", old);
                    retired.add(old);
                }
                long[] images = {child(h), child(h)};
                for (long i : images) layouts.put(i, VK_IMAGE_LAYOUT_UNDEFINED);
                swapchains.put(h, images);
            }
            default -> { }
        }
        for (long u : uses) check("vkCreate" + kind, u);
        holds.put(h, uses);
    }

    private void destroy(String kind, long h) {
        if (kind.equals("DebugUtilsMessengerEXT") || h != 0L) {
            for (Work w : pending) if (w.uses.contains(h) || w.fence == h) faults.misuse("使っている間に消した " + label(h));
            faults.gone(kind, h - HANDLE);
        }
        if (kind.equals("Device") && !pending.isEmpty()) faults.misuse("仕事が終わる前に装置を消した");
        if (kind.equals("Device") || kind.equals("Instance")) {
            long left = kinds.entrySet().stream().filter(e -> alive(e.getKey()) && belongs(kind, e.getValue())).count();
            if (left > 0) faults.misuse(kind + " を先に消した（残り " + left + "）");
        }
    }

    /** 種類 {@code of} の物は {@code owner} より先に消さなければならないか。 */
    private static boolean belongs(String owner, String of) {
        boolean instance = of.equals("SurfaceKHR") || of.equals("DebugUtilsMessengerEXT") || of.equals("Device");
        return !of.equals("Instance") && !of.equals("Map") && instance == owner.equals("Instance");
    }

    private Set<Long> closure(List<Long> uses) {
        Set<Long> out = new HashSet<>();
        List<Long> todo = new ArrayList<>(uses);
        while (!todo.isEmpty()) {
            long h = todo.removeLast();
            if (!out.add(h)) continue;
            todo.addAll(holds.getOrDefault(h, List.of()));
            if (children.containsKey(h)) todo.add(children.get(h));
        }
        return out;
    }

    private void record(String name, Object[] a) {
        Cmd c = cmds.get((long) a[0]);
        if (!c.recording) faults.misuse(name + ": 記録していないコマンドバッファ");
        for (int i = 1; i < a.length; i++) if (a[i] instanceof Long h && isHandle(h)) c.uses.add(h);
        switch (name) {
            case "vkCmdPipelineBarrier" -> {
                long b = (long) a[9];
                c.uses.add(i64(b, VkImageMemoryBarrier.image));
                c.moves.add(new Move(i64(b, VkImageMemoryBarrier.image), i32(b, VkImageMemoryBarrier.oldLayout), i32(b, VkImageMemoryBarrier.newLayout), (int) a[1]));
            }
            case "vkCmdBeginRenderPass" -> {
                long pass = i64((long) a[1], VkRenderPassBeginInfo.renderPass), fb = i64((long) a[1], VkRenderPassBeginInfo.framebuffer);
                c.uses.addAll(List.of(pass, fb));
                for (int i = 0; i < holds.get(fb).size(); i++) stay(c, holds.get(holds.get(fb).get(i)).getFirst(), passLayouts.get(pass)[i]);
            }
            case "vkCmdBindDescriptorSets" -> {
                long set = i64((long) a[5], 0);
                c.uses.add(set);
                for (long h : holds.get(set)) if ("ImageView".equals(kinds.get(h))) stay(c, holds.get(h).getFirst(), VK_IMAGE_LAYOUT_SHADER_READ_ONLY_OPTIMAL);
            }
            case "vkCmdBindVertexBuffers" -> c.uses.add(i64((long) a[3], 0));
            case "vkCmdBlitImage", "vkCmdCopyImage", "vkCmdResolveImage" -> {
                stay(c, (long) a[1], (int) a[2]);
                stay(c, (long) a[3], (int) a[4]);
            }
            case "vkCmdCopyBufferToImage" -> stay(c, (long) a[2], (int) a[3]);
            case "vkCmdCopyImageToBuffer" -> stay(c, (long) a[1], (int) a[2]);
            default -> { }
        }
    }

    private static void stay(Cmd c, long image, int layout) { c.moves.add(new Move(image, layout, layout, -1)); }

    private int other(String name, Object[] a) {
        switch (name) {
            case "vkEnumerateInstanceLayerProperties" -> names((long) a[0], (long) a[1], VkLayerProperties.SIZEOF, "VK_LAYER_KHRONOS_validation");
            case "vkEnumerateInstanceExtensionProperties" -> names((long) a[1], (long) a[2], VkExtensionProperties.SIZEOF, "VK_EXT_debug_utils");
            case "vkEnumerateDeviceExtensionProperties" -> names((long) a[2], (long) a[3], VkExtensionProperties.SIZEOF, "VK_KHR_swapchain");
            case "vkEnumeratePhysicalDevices" -> {
                put((long) a[1], 0, 1);
                if ((long) a[2] != 0L) put((long) a[2], 0, PHYSICAL);
            }
            case "vkGetPhysicalDeviceProperties" -> {
                long p = (long) a[1], lim = VkPhysicalDeviceProperties.limits;
                put(p, VkPhysicalDeviceProperties.apiVersion, VkContext.VK_API_VERSION_1_1);
                put(p, lim + VkPhysicalDeviceLimits.maxImageDimension2D, 4096);
                put(p, lim + VkPhysicalDeviceLimits.maxTexelBufferElements, 1 << 20);
                put(p, lim + VkPhysicalDeviceLimits.minUniformBufferOffsetAlignment, 16L);
                put(p, lim + VkPhysicalDeviceLimits.framebufferColorSampleCounts, 7);
                put(p, lim + VkPhysicalDeviceLimits.framebufferDepthSampleCounts, 7);
                put(p, lim + VkPhysicalDeviceLimits.timestampComputeAndGraphics, 1);
                put(p, lim + VkPhysicalDeviceLimits.timestampPeriod, Float.floatToRawIntBits(1f));
            }
            case "vkGetPhysicalDeviceQueueFamilyProperties" -> {
                put((long) a[1], 0, 1);
                if ((long) a[2] != 0L) put((long) a[2], VkQueueFamilyProperties.queueFlags, VK_QUEUE_GRAPHICS_BIT);
            }
            case "vkGetPhysicalDeviceMemoryProperties" -> {
                put((long) a[1], VkPhysicalDeviceMemoryProperties.memoryTypeCount, 2);
                put((long) a[1], VkPhysicalDeviceMemoryProperties.memoryTypes + VkMemoryType.propertyFlags, VK_MEMORY_PROPERTY_DEVICE_LOCAL_BIT);
                put((long) a[1], VkPhysicalDeviceMemoryProperties.memoryTypes + VkMemoryType.SIZEOF + VkMemoryType.propertyFlags,
                        VK_MEMORY_PROPERTY_HOST_VISIBLE_BIT | VK_MEMORY_PROPERTY_HOST_COHERENT_BIT);
            }
            case "vkGetPhysicalDeviceFormatProperties" -> put((long) a[2], VkFormatProperties.optimalTilingFeatures, -1);
            case "vkGetPhysicalDeviceSurfaceSupportKHR" -> put((long) a[3], 0, 1);
            case "vkGetPhysicalDeviceSurfaceCapabilitiesKHR" -> {
                long p = (long) a[2];
                put(p, VkSurfaceCapabilitiesKHR.minImageCount, 1);
                put(p, VkSurfaceCapabilitiesKHR.currentExtent + VkExtent2D.width, clientSized ? -1 : surfaceW);
                put(p, VkSurfaceCapabilitiesKHR.currentExtent + VkExtent2D.height, clientSized ? -1 : surfaceH);
                put(p, VkSurfaceCapabilitiesKHR.maxImageExtent + VkExtent2D.width, 4096);
                put(p, VkSurfaceCapabilitiesKHR.maxImageExtent + VkExtent2D.height, 4096);
                put(p, VkSurfaceCapabilitiesKHR.supportedUsageFlags, -1);
                put(p, VkSurfaceCapabilitiesKHR.supportedCompositeAlpha, VK_COMPOSITE_ALPHA_OPAQUE_BIT_KHR);
            }
            case "vkGetPhysicalDeviceSurfaceFormatsKHR" -> {
                put((long) a[2], 0, 1);
                if ((long) a[3] != 0L) put((long) a[3], VkSurfaceFormatKHR.format, VK_FORMAT_B8G8R8A8_UNORM);
            }
            case "vkGetPhysicalDeviceSurfacePresentModesKHR" -> {
                put((long) a[2], 0, 1);
                if ((long) a[3] != 0L) put((long) a[3], 0, VK_PRESENT_MODE_FIFO_KHR);
            }
            case "vkGetDeviceQueue" -> put((long) a[3], 0, QUEUE);
            case "vkGetBufferMemoryRequirements", "vkGetImageMemoryRequirements" -> {
                put((long) a[2], VkMemoryRequirements.size, sizes.getOrDefault((long) a[1], 1024L));
                put((long) a[2], VkMemoryRequirements.alignment, 16L);
                put((long) a[2], VkMemoryRequirements.memoryTypeBits, 3);
            }
            case "vkAllocateMemory" -> {
                long m = made("Memory");
                sizes.put(m, i64((long) a[1], VkMemoryAllocateInfo.allocationSize));
                put((long) a[3], 0, m);
            }
            case "vkFreeMemory" -> destroy("Memory", (long) a[1]);
            case "vkBindBufferMemory", "vkBindImageMemory" -> holds.get((long) a[1]).add((long) a[2]);
            case "vkMapMemory" -> {
                maps.put((long) a[1], faults.made("Map"));
                put((long) a[5], 0, arena.allocate(sizes.get((long) a[1]), 16).address());
            }
            case "vkUnmapMemory" -> faults.gone("Map", maps.get((long) a[1]));
            case "vkAllocateCommandBuffers" -> {
                long c = child(i64((long) a[1], VkCommandBufferAllocateInfo.commandPool));
                cmds.put(c, new Cmd());
                put((long) a[2], 0, c);
            }
            case "vkAllocateDescriptorSets" -> {
                long s = child(i64((long) a[1], VkDescriptorSetAllocateInfo.descriptorPool));
                check(name, s);
                holds.put(s, new ArrayList<>());
                put((long) a[2], 0, s);
            }
            case "vkUpdateDescriptorSets" -> updateSets((int) a[1], (long) a[2]);
            case "vkResetCommandPool" -> cmds.forEach((cmd, c) -> {
                if (!children.get(cmd).equals(a[1])) return;
                if (pending.stream().anyMatch(w -> w.cmd == cmd)) faults.misuse("実行中のコマンドバッファを戻した");
                c.moves.clear();
                c.uses.clear();
                c.recording = c.executable = false;
            });
            case "vkBeginCommandBuffer" -> {
                Cmd c = cmds.get((long) a[0]);
                if (c.recording || c.executable) faults.misuse("戻していないコマンドバッファの記録を始めた");
                c.recording = true;
            }
            case "vkEndCommandBuffer" -> {
                Cmd c = cmds.get((long) a[0]);
                if (!c.recording) faults.misuse("記録していないコマンドバッファを閉じた");
                c.recording = false;
                c.executable = true;
            }
            case "vkQueueSubmit" -> submit((long) a[2], (long) a[3]);
            case "vkResetFences" -> {
                long f = i64((long) a[2], 0);
                if (pending.stream().anyMatch(w -> w.fence == f)) faults.misuse("出した仕事のフェンスを戻した");
                signaled.remove(f);
            }
            case "vkWaitForFences" -> {
                long fence = i64((long) a[2], 0);
                if ((long) a[4] == 0L && !quick && pending.stream().anyMatch(w -> w.fence == fence)) return 2; // VK_TIMEOUT: 待たない問い合わせ
                await(fence);
            }
            case "vkDeviceWaitIdle" -> {
                while (!pending.isEmpty()) finish(pending.removeFirst());
            }
            case "vkGetQueryPoolResults" -> put((long) a[5], 8, 1_000_000L);
            case "vkGetSwapchainImagesKHR" -> {
                put((long) a[2], 0, 2);
                if ((long) a[3] != 0L) for (int i = 0; i < 2; i++) put((long) a[3], 8L * i, swapchains.get((long) a[1])[i]);
            }
            case "vkAcquireNextImageKHR" -> {
                return acquire((long) a[1], (long) a[3], (long) a[5]);
            }
            case "vkQueuePresentKHR" -> {
                return present((long) a[1]);
            }
            default -> throw new IllegalStateException("偽物に無い関数: " + name);
        }
        return VK_SUCCESS;
    }

    private static void names(long count, long out, long stride, String name) {
        put(count, 0, 1);
        if (out == 0L) return;
        byte[] b = name.getBytes(StandardCharsets.US_ASCII);
        MemorySegment.copy(b, 0, at(out, stride), java.lang.foreign.ValueLayout.JAVA_BYTE, 0, b.length);
    }

    private void updateSets(int n, long writes) {
        for (int i = 0; i < n; i++) {
            long w = writes + i * VkWriteDescriptorSet.SIZEOF;
            List<Long> uses = holds.get(i64(w, VkWriteDescriptorSet.dstSet));
            long image = i64(w, VkWriteDescriptorSet.pImageInfo), buffer = i64(w, VkWriteDescriptorSet.pBufferInfo), view = i64(w, VkWriteDescriptorSet.pTexelBufferView);
            if (image != 0L) uses.addAll(List.of(i64(image, VkDescriptorImageInfo.sampler), i64(image, VkDescriptorImageInfo.imageView)));
            if (buffer != 0L) uses.add(i64(buffer, VkDescriptorBufferInfo.buffer));
            if (view != 0L) uses.add(i64(view, 0));
            for (long u : uses) check("vkUpdateDescriptorSets", u);
        }
    }

    private void submit(long info, long fence) {
        long cmd = i64(i64(info, VkSubmitInfo.pCommandBuffers), 0);
        Cmd c = cmds.get(cmd);
        if (!c.executable) faults.misuse("閉じていないコマンドバッファを出した");
        if (fence != 0L && signaled.contains(fence)) faults.misuse("合図したままのフェンスで出した");
        int waits = 0; // 合図を待つ段
        if (i32(info, VkSubmitInfo.waitSemaphoreCount) == 1) {
            consume(i64(i64(info, VkSubmitInfo.pWaitSemaphores), 0));
            waits = i32(i64(info, VkSubmitInfo.pWaitDstStageMask), 0);
        }
        Set<Long> uses = closure(c.uses);
        for (long h : uses) check("vkQueueSubmit", h);
        for (Move m : c.moves) {
            int now = layouts.get(m.image);
            if (acquired.contains(m.image) && (m.after & waits) == 0) faults.misuse("受け取りの合図を待たずに画像の配置を移す");
            if (m.from != VK_IMAGE_LAYOUT_UNDEFINED && m.from != now) faults.misuse(label(m.image) + " の配置は " + now + "（記録は " + m.from + "）");
            layouts.put(m.image, m.to);
        }
        if (i32(info, VkSubmitInfo.signalSemaphoreCount) == 1) signal(i64(i64(info, VkSubmitInfo.pSignalSemaphores), 0));
        pending.add(new Work(fence, cmd, uses));
    }

    private void signal(long semaphore) {
        check("合図", semaphore);
        if (!signaled.add(semaphore)) faults.misuse("待たれていないセマフォへもう 1 度合図した");
    }

    private void consume(long semaphore) {
        check("待ち", semaphore);
        if (!signaled.remove(semaphore)) faults.misuse("合図の来ないセマフォを待った");
    }

    private void await(long fence) {
        int at = -1;
        for (int i = 0; i < pending.size(); i++) if (pending.get(i).fence == fence) at = i;
        if (at < 0 && !signaled.contains(fence)) faults.misuse("合図の来ないフェンスを待った");
        for (int i = 0; i <= at; i++) finish(pending.removeFirst()); // 1 つのキューなので、先に出した仕事も終わっている
    }

    /** 仕事 {@code w} が終わった（フェンスなしで出したものは、後のフェンスの合図で終わりと分かる）。 */
    private void finish(Work w) {
        if (w.fence != 0L) signaled.add(w.fence);
    }

    private int acquire(long swapchain, long semaphore, long out) {
        if (retired.contains(swapchain)) faults.misuse("渡した後のスワップチェーンから受け取った");
        long[] images = swapchains.get(swapchain);
        long image = images[turn++ % images.length];
        if (!acquired.add(image)) faults.misuse("出していない画像をもう 1 度受け取った");
        signal(semaphore);
        put(out, 0, (turn - 1) % images.length);
        return VK_SUCCESS;
    }

    private int present(long info) {
        consume(i64(i64(info, VkPresentInfoKHR.pWaitSemaphores), 0));
        long image = swapchains.get(i64(i64(info, VkPresentInfoKHR.pSwapchains), 0))[i32(i64(info, VkPresentInfoKHR.pImageIndices), 0)];
        if (!acquired.remove(image)) faults.misuse("受け取っていない画像を出した");
        if (layouts.get(image) != VK_IMAGE_LAYOUT_PRESENT_SRC_KHR) faults.misuse("提示の配置でない画像を出した");
        if (!outOfDate) return VK_SUCCESS;
        outOfDate = false;
        return VK_ERROR_OUT_OF_DATE_KHR;
    }
}
