// 生成物: scripts/file-generation/GenVkBindings.java が scripts/file-generation/khronos/vk.xml（KhronosGroup/Vulkan-Headers v1.3.296（29f979ee））と
// scripts/file-generation/khronos/vk-bindings.txt の [functions] から作った。手で直さない（VkBindingsTest が生成し直して比べる）。
package io.github.bulixengine.vulkan.native_calls;

import static java.lang.foreign.ValueLayout.JAVA_DOUBLE;
import static java.lang.foreign.ValueLayout.JAVA_FLOAT;
import static java.lang.foreign.ValueLayout.JAVA_INT;
import static java.lang.foreign.ValueLayout.JAVA_LONG;

import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemorySegment;
import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.function.BiFunction;

/**
 * Vulkan の描画器が使う関数 98 個の FFM の呼び出しの部品（計画書 §3.8 BX-259 ⑤）。関数の形は Khronos の
 * {@code vk.xml} のまま（32 ビットの整数・列挙・印は {@code int}、64 ビットの整数・ハンドル・ポインタは {@code long}）。
 * 1 つのインスタンスとデバイスの関数の番地を持つ。番地は {@link #LEVELS} の段（0 = ローダ、1 = インスタンス、2 = デバイス）ごとに
 * 引く。構造体と配列は呼ぶ側が番地にして渡す（{@link VkStructs}・{@link VkStack}）。
 */
public final class VkFunctions {
    private static final Linker LINKER = Linker.nativeLinker();

    /** 関数の名前（番地の配列の添え字の順）。 */
    public static final List<String> NAMES = List.of(
            "vkAcquireNextImageKHR", "vkAllocateCommandBuffers", "vkAllocateDescriptorSets", "vkAllocateMemory",
            "vkBeginCommandBuffer", "vkBindBufferMemory", "vkBindImageMemory", "vkCmdBeginRenderPass",
            "vkCmdBindDescriptorSets", "vkCmdBindIndexBuffer", "vkCmdBindPipeline", "vkCmdBindVertexBuffers",
            "vkCmdBlitImage", "vkCmdClearAttachments", "vkCmdCopyBufferToImage", "vkCmdCopyImage",
            "vkCmdCopyImageToBuffer", "vkCmdDraw", "vkCmdDrawIndexed", "vkCmdEndRenderPass",
            "vkCmdPipelineBarrier", "vkCmdResetQueryPool", "vkCmdResolveImage", "vkCmdSetDepthBias",
            "vkCmdSetScissor", "vkCmdSetViewport", "vkCmdWriteTimestamp", "vkCreateBuffer",
            "vkCreateBufferView", "vkCreateCommandPool", "vkCreateDebugUtilsMessengerEXT", "vkCreateDescriptorPool",
            "vkCreateDescriptorSetLayout", "vkCreateDevice", "vkCreateFence", "vkCreateFramebuffer",
            "vkCreateGraphicsPipelines", "vkCreateImage", "vkCreateImageView", "vkCreateInstance",
            "vkCreatePipelineLayout", "vkCreateQueryPool", "vkCreateRenderPass", "vkCreateSampler",
            "vkCreateSemaphore", "vkCreateShaderModule", "vkCreateSwapchainKHR", "vkCreateWaylandSurfaceKHR",
            "vkCreateWin32SurfaceKHR", "vkDestroyBuffer", "vkDestroyBufferView", "vkDestroyCommandPool",
            "vkDestroyDebugUtilsMessengerEXT", "vkDestroyDescriptorPool", "vkDestroyDescriptorSetLayout", "vkDestroyDevice",
            "vkDestroyFence", "vkDestroyFramebuffer", "vkDestroyImage", "vkDestroyImageView",
            "vkDestroyInstance", "vkDestroyPipeline", "vkDestroyPipelineLayout", "vkDestroyQueryPool",
            "vkDestroyRenderPass", "vkDestroySampler", "vkDestroySemaphore", "vkDestroyShaderModule",
            "vkDestroySurfaceKHR", "vkDestroySwapchainKHR", "vkDeviceWaitIdle", "vkEndCommandBuffer",
            "vkEnumerateDeviceExtensionProperties", "vkEnumerateInstanceExtensionProperties", "vkEnumerateInstanceLayerProperties", "vkEnumeratePhysicalDevices",
            "vkFreeMemory", "vkGetBufferMemoryRequirements", "vkGetDeviceQueue", "vkGetImageMemoryRequirements",
            "vkGetPhysicalDeviceFormatProperties", "vkGetPhysicalDeviceMemoryProperties", "vkGetPhysicalDeviceProperties", "vkGetPhysicalDeviceQueueFamilyProperties",
            "vkGetPhysicalDeviceSurfaceCapabilitiesKHR", "vkGetPhysicalDeviceSurfaceFormatsKHR", "vkGetPhysicalDeviceSurfacePresentModesKHR", "vkGetPhysicalDeviceSurfaceSupportKHR",
            "vkGetQueryPoolResults", "vkGetSwapchainImagesKHR", "vkMapMemory", "vkQueuePresentKHR",
            "vkQueueSubmit", "vkResetCommandPool", "vkResetFences", "vkUnmapMemory",
            "vkUpdateDescriptorSets", "vkWaitForFences");

    /** 関数ごとの番地の引き方（0 = ローダ、1 = インスタンス、2 = デバイス。{@link #NAMES} の順）。 */
    public static final String LEVELS = "22222222222222222222222222222212212222202222222112221222222212222222122210012222111111112222222222";

    private static final MethodHandle MH_vkAcquireNextImageKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkAllocateCommandBuffers = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkAllocateDescriptorSets = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkAllocateMemory = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkBeginCommandBuffer = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkBindBufferMemory = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkBindImageMemory = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCmdBeginRenderPass = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_vkCmdBindDescriptorSets = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdBindIndexBuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_vkCmdBindPipeline = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdBindVertexBuffers = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCmdBlitImage = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_vkCmdClearAttachments = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdCopyBufferToImage = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdCopyImage = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdCopyImageToBuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdDraw = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_vkCmdDrawIndexed = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_vkCmdEndRenderPass = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG));
    private static final MethodHandle MH_vkCmdPipelineBarrier = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdResetQueryPool = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT));
    private static final MethodHandle MH_vkCmdResolveImage = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdSetDepthBias = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_FLOAT, JAVA_FLOAT, JAVA_FLOAT));
    private static final MethodHandle MH_vkCmdSetScissor = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdSetViewport = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkCmdWriteTimestamp = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_vkCreateBuffer = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateBufferView = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateCommandPool = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateDebugUtilsMessengerEXT = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateDescriptorPool = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateDescriptorSetLayout = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateDevice = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateFence = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateFramebuffer = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateGraphicsPipelines = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateImage = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateImageView = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateInstance = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreatePipelineLayout = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateQueryPool = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateRenderPass = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateSampler = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateSemaphore = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateShaderModule = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateSwapchainKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateWaylandSurfaceKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkCreateWin32SurfaceKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyBuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyBufferView = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyCommandPool = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyDebugUtilsMessengerEXT = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyDescriptorPool = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyDescriptorSetLayout = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyDevice = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyFence = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyFramebuffer = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyImage = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyImageView = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyInstance = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyPipeline = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyPipelineLayout = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyQueryPool = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyRenderPass = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroySampler = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroySemaphore = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroyShaderModule = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroySurfaceKHR = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDestroySwapchainKHR = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkDeviceWaitIdle = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkEndCommandBuffer = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkEnumerateDeviceExtensionProperties = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkEnumerateInstanceExtensionProperties = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkEnumerateInstanceLayerProperties = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkEnumeratePhysicalDevices = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkFreeMemory = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetBufferMemoryRequirements = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetDeviceQueue = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkGetImageMemoryRequirements = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetPhysicalDeviceFormatProperties = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkGetPhysicalDeviceMemoryProperties = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetPhysicalDeviceProperties = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetPhysicalDeviceQueueFamilyProperties = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetPhysicalDeviceSurfaceCapabilitiesKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetPhysicalDeviceSurfaceFormatsKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetPhysicalDeviceSurfacePresentModesKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetPhysicalDeviceSurfaceSupportKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkGetQueryPoolResults = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_vkGetSwapchainImagesKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkMapMemory = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkQueuePresentKHR = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkQueueSubmit = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkResetCommandPool = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_LONG, JAVA_INT));
    private static final MethodHandle MH_vkResetFences = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkUnmapMemory = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_LONG));
    private static final MethodHandle MH_vkUpdateDescriptorSets = LINKER.downcallHandle(FunctionDescriptor.ofVoid(JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG));
    private static final MethodHandle MH_vkWaitForFences = LINKER.downcallHandle(FunctionDescriptor.of(JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG, JAVA_INT, JAVA_LONG));

    private final MemorySegment[] fn = new MemorySegment[98];

    /** 関数の番地を {@code resolve}（名前と段 → 番地。無ければ {@code null} か番地 0）で引く。 */
    public VkFunctions(BiFunction<String, Integer, MemorySegment> resolve) {
        for (int i = 0; i < fn.length; i++) {
            MemorySegment s = resolve.apply(NAMES.get(i), LEVELS.charAt(i) - '0');
            fn[i] = s == null || s.address() == 0L ? MemorySegment.NULL : s;
        }
    }

    /** 関数 {@code name}（{@link #NAMES} にある名前）を引けたか（拡張を有効にしていなければ無い）。 */
    public boolean has(String name) {
        int i = NAMES.indexOf(name);
        if (i < 0) throw new IllegalArgumentException("一覧に無い関数: " + name);
        return fn[i].address() != 0L;
    }

    private MemorySegment need(int i) {
        MemorySegment s = fn[i];
        if (s.address() == 0L) throw new UnsupportedOperationException("引けなかった Vulkan の関数: " + NAMES.get(i));
        return s;
    }

    private static RuntimeException rethrow(Throwable t) {
        if (t instanceof RuntimeException r) return r;
        if (t instanceof Error e) throw e;
        return new IllegalStateException(t);
    }

    /** {@code VkResult vkAcquireNextImageKHR(VkDevice device, VkSwapchainKHR swapchain, uint64_t timeout, VkSemaphore semaphore, VkFence fence, uint32_t* pImageIndex)}。 */
    public int vkAcquireNextImageKHR(long device, long swapchain, long timeout, long semaphore, long fence, long pImageIndex) {
        try { return (int) MH_vkAcquireNextImageKHR.invokeExact(need(0), device, swapchain, timeout, semaphore, fence, pImageIndex); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkAllocateCommandBuffers(VkDevice device, const VkCommandBufferAllocateInfo* pAllocateInfo, VkCommandBuffer* pCommandBuffers)}。 */
    public int vkAllocateCommandBuffers(long device, long pAllocateInfo, long pCommandBuffers) {
        try { return (int) MH_vkAllocateCommandBuffers.invokeExact(need(1), device, pAllocateInfo, pCommandBuffers); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkAllocateDescriptorSets(VkDevice device, const VkDescriptorSetAllocateInfo* pAllocateInfo, VkDescriptorSet* pDescriptorSets)}。 */
    public int vkAllocateDescriptorSets(long device, long pAllocateInfo, long pDescriptorSets) {
        try { return (int) MH_vkAllocateDescriptorSets.invokeExact(need(2), device, pAllocateInfo, pDescriptorSets); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkAllocateMemory(VkDevice device, const VkMemoryAllocateInfo* pAllocateInfo, const VkAllocationCallbacks* pAllocator, VkDeviceMemory* pMemory)}。 */
    public int vkAllocateMemory(long device, long pAllocateInfo, long pAllocator, long pMemory) {
        try { return (int) MH_vkAllocateMemory.invokeExact(need(3), device, pAllocateInfo, pAllocator, pMemory); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkBeginCommandBuffer(VkCommandBuffer commandBuffer, const VkCommandBufferBeginInfo* pBeginInfo)}。 */
    public int vkBeginCommandBuffer(long commandBuffer, long pBeginInfo) {
        try { return (int) MH_vkBeginCommandBuffer.invokeExact(need(4), commandBuffer, pBeginInfo); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkBindBufferMemory(VkDevice device, VkBuffer buffer, VkDeviceMemory memory, VkDeviceSize memoryOffset)}。 */
    public int vkBindBufferMemory(long device, long buffer, long memory, long memoryOffset) {
        try { return (int) MH_vkBindBufferMemory.invokeExact(need(5), device, buffer, memory, memoryOffset); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkBindImageMemory(VkDevice device, VkImage image, VkDeviceMemory memory, VkDeviceSize memoryOffset)}。 */
    public int vkBindImageMemory(long device, long image, long memory, long memoryOffset) {
        try { return (int) MH_vkBindImageMemory.invokeExact(need(6), device, image, memory, memoryOffset); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdBeginRenderPass(VkCommandBuffer commandBuffer, const VkRenderPassBeginInfo* pRenderPassBegin, VkSubpassContents contents)}。 */
    public void vkCmdBeginRenderPass(long commandBuffer, long pRenderPassBegin, int contents) {
        try { MH_vkCmdBeginRenderPass.invokeExact(need(7), commandBuffer, pRenderPassBegin, contents); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdBindDescriptorSets(VkCommandBuffer commandBuffer, VkPipelineBindPoint pipelineBindPoint, VkPipelineLayout layout, uint32_t firstSet, uint32_t descriptorSetCount, const VkDescriptorSet* pDescriptorSets, uint32_t dynamicOffsetCount, const uint32_t* pDynamicOffsets)}。 */
    public void vkCmdBindDescriptorSets(long commandBuffer, int pipelineBindPoint, long layout, int firstSet, int descriptorSetCount, long pDescriptorSets, int dynamicOffsetCount, long pDynamicOffsets) {
        try { MH_vkCmdBindDescriptorSets.invokeExact(need(8), commandBuffer, pipelineBindPoint, layout, firstSet, descriptorSetCount, pDescriptorSets, dynamicOffsetCount, pDynamicOffsets); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdBindIndexBuffer(VkCommandBuffer commandBuffer, VkBuffer buffer, VkDeviceSize offset, VkIndexType indexType)}。 */
    public void vkCmdBindIndexBuffer(long commandBuffer, long buffer, long offset, int indexType) {
        try { MH_vkCmdBindIndexBuffer.invokeExact(need(9), commandBuffer, buffer, offset, indexType); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdBindPipeline(VkCommandBuffer commandBuffer, VkPipelineBindPoint pipelineBindPoint, VkPipeline pipeline)}。 */
    public void vkCmdBindPipeline(long commandBuffer, int pipelineBindPoint, long pipeline) {
        try { MH_vkCmdBindPipeline.invokeExact(need(10), commandBuffer, pipelineBindPoint, pipeline); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdBindVertexBuffers(VkCommandBuffer commandBuffer, uint32_t firstBinding, uint32_t bindingCount, const VkBuffer* pBuffers, const VkDeviceSize* pOffsets)}。 */
    public void vkCmdBindVertexBuffers(long commandBuffer, int firstBinding, int bindingCount, long pBuffers, long pOffsets) {
        try { MH_vkCmdBindVertexBuffers.invokeExact(need(11), commandBuffer, firstBinding, bindingCount, pBuffers, pOffsets); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdBlitImage(VkCommandBuffer commandBuffer, VkImage srcImage, VkImageLayout srcImageLayout, VkImage dstImage, VkImageLayout dstImageLayout, uint32_t regionCount, const VkImageBlit* pRegions, VkFilter filter)}。 */
    public void vkCmdBlitImage(long commandBuffer, long srcImage, int srcImageLayout, long dstImage, int dstImageLayout, int regionCount, long pRegions, int filter) {
        try { MH_vkCmdBlitImage.invokeExact(need(12), commandBuffer, srcImage, srcImageLayout, dstImage, dstImageLayout, regionCount, pRegions, filter); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdClearAttachments(VkCommandBuffer commandBuffer, uint32_t attachmentCount, const VkClearAttachment* pAttachments, uint32_t rectCount, const VkClearRect* pRects)}。 */
    public void vkCmdClearAttachments(long commandBuffer, int attachmentCount, long pAttachments, int rectCount, long pRects) {
        try { MH_vkCmdClearAttachments.invokeExact(need(13), commandBuffer, attachmentCount, pAttachments, rectCount, pRects); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdCopyBufferToImage(VkCommandBuffer commandBuffer, VkBuffer srcBuffer, VkImage dstImage, VkImageLayout dstImageLayout, uint32_t regionCount, const VkBufferImageCopy* pRegions)}。 */
    public void vkCmdCopyBufferToImage(long commandBuffer, long srcBuffer, long dstImage, int dstImageLayout, int regionCount, long pRegions) {
        try { MH_vkCmdCopyBufferToImage.invokeExact(need(14), commandBuffer, srcBuffer, dstImage, dstImageLayout, regionCount, pRegions); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdCopyImage(VkCommandBuffer commandBuffer, VkImage srcImage, VkImageLayout srcImageLayout, VkImage dstImage, VkImageLayout dstImageLayout, uint32_t regionCount, const VkImageCopy* pRegions)}。 */
    public void vkCmdCopyImage(long commandBuffer, long srcImage, int srcImageLayout, long dstImage, int dstImageLayout, int regionCount, long pRegions) {
        try { MH_vkCmdCopyImage.invokeExact(need(15), commandBuffer, srcImage, srcImageLayout, dstImage, dstImageLayout, regionCount, pRegions); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdCopyImageToBuffer(VkCommandBuffer commandBuffer, VkImage srcImage, VkImageLayout srcImageLayout, VkBuffer dstBuffer, uint32_t regionCount, const VkBufferImageCopy* pRegions)}。 */
    public void vkCmdCopyImageToBuffer(long commandBuffer, long srcImage, int srcImageLayout, long dstBuffer, int regionCount, long pRegions) {
        try { MH_vkCmdCopyImageToBuffer.invokeExact(need(16), commandBuffer, srcImage, srcImageLayout, dstBuffer, regionCount, pRegions); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdDraw(VkCommandBuffer commandBuffer, uint32_t vertexCount, uint32_t instanceCount, uint32_t firstVertex, uint32_t firstInstance)}。 */
    public void vkCmdDraw(long commandBuffer, int vertexCount, int instanceCount, int firstVertex, int firstInstance) {
        try { MH_vkCmdDraw.invokeExact(need(17), commandBuffer, vertexCount, instanceCount, firstVertex, firstInstance); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdDrawIndexed(VkCommandBuffer commandBuffer, uint32_t indexCount, uint32_t instanceCount, uint32_t firstIndex, int32_t vertexOffset, uint32_t firstInstance)}。 */
    public void vkCmdDrawIndexed(long commandBuffer, int indexCount, int instanceCount, int firstIndex, int vertexOffset, int firstInstance) {
        try { MH_vkCmdDrawIndexed.invokeExact(need(18), commandBuffer, indexCount, instanceCount, firstIndex, vertexOffset, firstInstance); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdEndRenderPass(VkCommandBuffer commandBuffer)}。 */
    public void vkCmdEndRenderPass(long commandBuffer) {
        try { MH_vkCmdEndRenderPass.invokeExact(need(19), commandBuffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdPipelineBarrier(VkCommandBuffer commandBuffer, VkPipelineStageFlags srcStageMask, VkPipelineStageFlags dstStageMask, VkDependencyFlags dependencyFlags, uint32_t memoryBarrierCount, const VkMemoryBarrier* pMemoryBarriers, uint32_t bufferMemoryBarrierCount, const VkBufferMemoryBarrier* pBufferMemoryBarriers, uint32_t imageMemoryBarrierCount, const VkImageMemoryBarrier* pImageMemoryBarriers)}。 */
    public void vkCmdPipelineBarrier(long commandBuffer, int srcStageMask, int dstStageMask, int dependencyFlags, int memoryBarrierCount, long pMemoryBarriers, int bufferMemoryBarrierCount, long pBufferMemoryBarriers, int imageMemoryBarrierCount, long pImageMemoryBarriers) {
        try { MH_vkCmdPipelineBarrier.invokeExact(need(20), commandBuffer, srcStageMask, dstStageMask, dependencyFlags, memoryBarrierCount, pMemoryBarriers, bufferMemoryBarrierCount, pBufferMemoryBarriers, imageMemoryBarrierCount, pImageMemoryBarriers); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdResetQueryPool(VkCommandBuffer commandBuffer, VkQueryPool queryPool, uint32_t firstQuery, uint32_t queryCount)}。 */
    public void vkCmdResetQueryPool(long commandBuffer, long queryPool, int firstQuery, int queryCount) {
        try { MH_vkCmdResetQueryPool.invokeExact(need(21), commandBuffer, queryPool, firstQuery, queryCount); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdResolveImage(VkCommandBuffer commandBuffer, VkImage srcImage, VkImageLayout srcImageLayout, VkImage dstImage, VkImageLayout dstImageLayout, uint32_t regionCount, const VkImageResolve* pRegions)}。 */
    public void vkCmdResolveImage(long commandBuffer, long srcImage, int srcImageLayout, long dstImage, int dstImageLayout, int regionCount, long pRegions) {
        try { MH_vkCmdResolveImage.invokeExact(need(22), commandBuffer, srcImage, srcImageLayout, dstImage, dstImageLayout, regionCount, pRegions); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdSetDepthBias(VkCommandBuffer commandBuffer, float depthBiasConstantFactor, float depthBiasClamp, float depthBiasSlopeFactor)}。 */
    public void vkCmdSetDepthBias(long commandBuffer, float depthBiasConstantFactor, float depthBiasClamp, float depthBiasSlopeFactor) {
        try { MH_vkCmdSetDepthBias.invokeExact(need(23), commandBuffer, depthBiasConstantFactor, depthBiasClamp, depthBiasSlopeFactor); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdSetScissor(VkCommandBuffer commandBuffer, uint32_t firstScissor, uint32_t scissorCount, const VkRect2D* pScissors)}。 */
    public void vkCmdSetScissor(long commandBuffer, int firstScissor, int scissorCount, long pScissors) {
        try { MH_vkCmdSetScissor.invokeExact(need(24), commandBuffer, firstScissor, scissorCount, pScissors); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdSetViewport(VkCommandBuffer commandBuffer, uint32_t firstViewport, uint32_t viewportCount, const VkViewport* pViewports)}。 */
    public void vkCmdSetViewport(long commandBuffer, int firstViewport, int viewportCount, long pViewports) {
        try { MH_vkCmdSetViewport.invokeExact(need(25), commandBuffer, firstViewport, viewportCount, pViewports); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkCmdWriteTimestamp(VkCommandBuffer commandBuffer, VkPipelineStageFlagBits pipelineStage, VkQueryPool queryPool, uint32_t query)}。 */
    public void vkCmdWriteTimestamp(long commandBuffer, int pipelineStage, long queryPool, int query) {
        try { MH_vkCmdWriteTimestamp.invokeExact(need(26), commandBuffer, pipelineStage, queryPool, query); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateBuffer(VkDevice device, const VkBufferCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkBuffer* pBuffer)}。 */
    public int vkCreateBuffer(long device, long pCreateInfo, long pAllocator, long pBuffer) {
        try { return (int) MH_vkCreateBuffer.invokeExact(need(27), device, pCreateInfo, pAllocator, pBuffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateBufferView(VkDevice device, const VkBufferViewCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkBufferView* pView)}。 */
    public int vkCreateBufferView(long device, long pCreateInfo, long pAllocator, long pView) {
        try { return (int) MH_vkCreateBufferView.invokeExact(need(28), device, pCreateInfo, pAllocator, pView); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateCommandPool(VkDevice device, const VkCommandPoolCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkCommandPool* pCommandPool)}。 */
    public int vkCreateCommandPool(long device, long pCreateInfo, long pAllocator, long pCommandPool) {
        try { return (int) MH_vkCreateCommandPool.invokeExact(need(29), device, pCreateInfo, pAllocator, pCommandPool); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateDebugUtilsMessengerEXT(VkInstance instance, const VkDebugUtilsMessengerCreateInfoEXT* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkDebugUtilsMessengerEXT* pMessenger)}。 */
    public int vkCreateDebugUtilsMessengerEXT(long instance, long pCreateInfo, long pAllocator, long pMessenger) {
        try { return (int) MH_vkCreateDebugUtilsMessengerEXT.invokeExact(need(30), instance, pCreateInfo, pAllocator, pMessenger); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateDescriptorPool(VkDevice device, const VkDescriptorPoolCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkDescriptorPool* pDescriptorPool)}。 */
    public int vkCreateDescriptorPool(long device, long pCreateInfo, long pAllocator, long pDescriptorPool) {
        try { return (int) MH_vkCreateDescriptorPool.invokeExact(need(31), device, pCreateInfo, pAllocator, pDescriptorPool); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateDescriptorSetLayout(VkDevice device, const VkDescriptorSetLayoutCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkDescriptorSetLayout* pSetLayout)}。 */
    public int vkCreateDescriptorSetLayout(long device, long pCreateInfo, long pAllocator, long pSetLayout) {
        try { return (int) MH_vkCreateDescriptorSetLayout.invokeExact(need(32), device, pCreateInfo, pAllocator, pSetLayout); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateDevice(VkPhysicalDevice physicalDevice, const VkDeviceCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkDevice* pDevice)}。 */
    public int vkCreateDevice(long physicalDevice, long pCreateInfo, long pAllocator, long pDevice) {
        try { return (int) MH_vkCreateDevice.invokeExact(need(33), physicalDevice, pCreateInfo, pAllocator, pDevice); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateFence(VkDevice device, const VkFenceCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkFence* pFence)}。 */
    public int vkCreateFence(long device, long pCreateInfo, long pAllocator, long pFence) {
        try { return (int) MH_vkCreateFence.invokeExact(need(34), device, pCreateInfo, pAllocator, pFence); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateFramebuffer(VkDevice device, const VkFramebufferCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkFramebuffer* pFramebuffer)}。 */
    public int vkCreateFramebuffer(long device, long pCreateInfo, long pAllocator, long pFramebuffer) {
        try { return (int) MH_vkCreateFramebuffer.invokeExact(need(35), device, pCreateInfo, pAllocator, pFramebuffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateGraphicsPipelines(VkDevice device, VkPipelineCache pipelineCache, uint32_t createInfoCount, const VkGraphicsPipelineCreateInfo* pCreateInfos, const VkAllocationCallbacks* pAllocator, VkPipeline* pPipelines)}。 */
    public int vkCreateGraphicsPipelines(long device, long pipelineCache, int createInfoCount, long pCreateInfos, long pAllocator, long pPipelines) {
        try { return (int) MH_vkCreateGraphicsPipelines.invokeExact(need(36), device, pipelineCache, createInfoCount, pCreateInfos, pAllocator, pPipelines); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateImage(VkDevice device, const VkImageCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkImage* pImage)}。 */
    public int vkCreateImage(long device, long pCreateInfo, long pAllocator, long pImage) {
        try { return (int) MH_vkCreateImage.invokeExact(need(37), device, pCreateInfo, pAllocator, pImage); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateImageView(VkDevice device, const VkImageViewCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkImageView* pView)}。 */
    public int vkCreateImageView(long device, long pCreateInfo, long pAllocator, long pView) {
        try { return (int) MH_vkCreateImageView.invokeExact(need(38), device, pCreateInfo, pAllocator, pView); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateInstance(const VkInstanceCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkInstance* pInstance)}。 */
    public int vkCreateInstance(long pCreateInfo, long pAllocator, long pInstance) {
        try { return (int) MH_vkCreateInstance.invokeExact(need(39), pCreateInfo, pAllocator, pInstance); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreatePipelineLayout(VkDevice device, const VkPipelineLayoutCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkPipelineLayout* pPipelineLayout)}。 */
    public int vkCreatePipelineLayout(long device, long pCreateInfo, long pAllocator, long pPipelineLayout) {
        try { return (int) MH_vkCreatePipelineLayout.invokeExact(need(40), device, pCreateInfo, pAllocator, pPipelineLayout); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateQueryPool(VkDevice device, const VkQueryPoolCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkQueryPool* pQueryPool)}。 */
    public int vkCreateQueryPool(long device, long pCreateInfo, long pAllocator, long pQueryPool) {
        try { return (int) MH_vkCreateQueryPool.invokeExact(need(41), device, pCreateInfo, pAllocator, pQueryPool); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateRenderPass(VkDevice device, const VkRenderPassCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkRenderPass* pRenderPass)}。 */
    public int vkCreateRenderPass(long device, long pCreateInfo, long pAllocator, long pRenderPass) {
        try { return (int) MH_vkCreateRenderPass.invokeExact(need(42), device, pCreateInfo, pAllocator, pRenderPass); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateSampler(VkDevice device, const VkSamplerCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkSampler* pSampler)}。 */
    public int vkCreateSampler(long device, long pCreateInfo, long pAllocator, long pSampler) {
        try { return (int) MH_vkCreateSampler.invokeExact(need(43), device, pCreateInfo, pAllocator, pSampler); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateSemaphore(VkDevice device, const VkSemaphoreCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkSemaphore* pSemaphore)}。 */
    public int vkCreateSemaphore(long device, long pCreateInfo, long pAllocator, long pSemaphore) {
        try { return (int) MH_vkCreateSemaphore.invokeExact(need(44), device, pCreateInfo, pAllocator, pSemaphore); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateShaderModule(VkDevice device, const VkShaderModuleCreateInfo* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkShaderModule* pShaderModule)}。 */
    public int vkCreateShaderModule(long device, long pCreateInfo, long pAllocator, long pShaderModule) {
        try { return (int) MH_vkCreateShaderModule.invokeExact(need(45), device, pCreateInfo, pAllocator, pShaderModule); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateSwapchainKHR(VkDevice device, const VkSwapchainCreateInfoKHR* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkSwapchainKHR* pSwapchain)}。 */
    public int vkCreateSwapchainKHR(long device, long pCreateInfo, long pAllocator, long pSwapchain) {
        try { return (int) MH_vkCreateSwapchainKHR.invokeExact(need(46), device, pCreateInfo, pAllocator, pSwapchain); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateWaylandSurfaceKHR(VkInstance instance, const VkWaylandSurfaceCreateInfoKHR* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkSurfaceKHR* pSurface)}。 */
    public int vkCreateWaylandSurfaceKHR(long instance, long pCreateInfo, long pAllocator, long pSurface) {
        try { return (int) MH_vkCreateWaylandSurfaceKHR.invokeExact(need(47), instance, pCreateInfo, pAllocator, pSurface); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkCreateWin32SurfaceKHR(VkInstance instance, const VkWin32SurfaceCreateInfoKHR* pCreateInfo, const VkAllocationCallbacks* pAllocator, VkSurfaceKHR* pSurface)}。 */
    public int vkCreateWin32SurfaceKHR(long instance, long pCreateInfo, long pAllocator, long pSurface) {
        try { return (int) MH_vkCreateWin32SurfaceKHR.invokeExact(need(48), instance, pCreateInfo, pAllocator, pSurface); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyBuffer(VkDevice device, VkBuffer buffer, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyBuffer(long device, long buffer, long pAllocator) {
        try { MH_vkDestroyBuffer.invokeExact(need(49), device, buffer, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyBufferView(VkDevice device, VkBufferView bufferView, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyBufferView(long device, long bufferView, long pAllocator) {
        try { MH_vkDestroyBufferView.invokeExact(need(50), device, bufferView, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyCommandPool(VkDevice device, VkCommandPool commandPool, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyCommandPool(long device, long commandPool, long pAllocator) {
        try { MH_vkDestroyCommandPool.invokeExact(need(51), device, commandPool, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyDebugUtilsMessengerEXT(VkInstance instance, VkDebugUtilsMessengerEXT messenger, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyDebugUtilsMessengerEXT(long instance, long messenger, long pAllocator) {
        try { MH_vkDestroyDebugUtilsMessengerEXT.invokeExact(need(52), instance, messenger, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyDescriptorPool(VkDevice device, VkDescriptorPool descriptorPool, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyDescriptorPool(long device, long descriptorPool, long pAllocator) {
        try { MH_vkDestroyDescriptorPool.invokeExact(need(53), device, descriptorPool, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyDescriptorSetLayout(VkDevice device, VkDescriptorSetLayout descriptorSetLayout, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyDescriptorSetLayout(long device, long descriptorSetLayout, long pAllocator) {
        try { MH_vkDestroyDescriptorSetLayout.invokeExact(need(54), device, descriptorSetLayout, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyDevice(VkDevice device, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyDevice(long device, long pAllocator) {
        try { MH_vkDestroyDevice.invokeExact(need(55), device, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyFence(VkDevice device, VkFence fence, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyFence(long device, long fence, long pAllocator) {
        try { MH_vkDestroyFence.invokeExact(need(56), device, fence, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyFramebuffer(VkDevice device, VkFramebuffer framebuffer, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyFramebuffer(long device, long framebuffer, long pAllocator) {
        try { MH_vkDestroyFramebuffer.invokeExact(need(57), device, framebuffer, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyImage(VkDevice device, VkImage image, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyImage(long device, long image, long pAllocator) {
        try { MH_vkDestroyImage.invokeExact(need(58), device, image, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyImageView(VkDevice device, VkImageView imageView, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyImageView(long device, long imageView, long pAllocator) {
        try { MH_vkDestroyImageView.invokeExact(need(59), device, imageView, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyInstance(VkInstance instance, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyInstance(long instance, long pAllocator) {
        try { MH_vkDestroyInstance.invokeExact(need(60), instance, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyPipeline(VkDevice device, VkPipeline pipeline, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyPipeline(long device, long pipeline, long pAllocator) {
        try { MH_vkDestroyPipeline.invokeExact(need(61), device, pipeline, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyPipelineLayout(VkDevice device, VkPipelineLayout pipelineLayout, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyPipelineLayout(long device, long pipelineLayout, long pAllocator) {
        try { MH_vkDestroyPipelineLayout.invokeExact(need(62), device, pipelineLayout, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyQueryPool(VkDevice device, VkQueryPool queryPool, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyQueryPool(long device, long queryPool, long pAllocator) {
        try { MH_vkDestroyQueryPool.invokeExact(need(63), device, queryPool, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyRenderPass(VkDevice device, VkRenderPass renderPass, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyRenderPass(long device, long renderPass, long pAllocator) {
        try { MH_vkDestroyRenderPass.invokeExact(need(64), device, renderPass, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroySampler(VkDevice device, VkSampler sampler, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroySampler(long device, long sampler, long pAllocator) {
        try { MH_vkDestroySampler.invokeExact(need(65), device, sampler, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroySemaphore(VkDevice device, VkSemaphore semaphore, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroySemaphore(long device, long semaphore, long pAllocator) {
        try { MH_vkDestroySemaphore.invokeExact(need(66), device, semaphore, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroyShaderModule(VkDevice device, VkShaderModule shaderModule, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroyShaderModule(long device, long shaderModule, long pAllocator) {
        try { MH_vkDestroyShaderModule.invokeExact(need(67), device, shaderModule, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroySurfaceKHR(VkInstance instance, VkSurfaceKHR surface, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroySurfaceKHR(long instance, long surface, long pAllocator) {
        try { MH_vkDestroySurfaceKHR.invokeExact(need(68), instance, surface, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkDestroySwapchainKHR(VkDevice device, VkSwapchainKHR swapchain, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkDestroySwapchainKHR(long device, long swapchain, long pAllocator) {
        try { MH_vkDestroySwapchainKHR.invokeExact(need(69), device, swapchain, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkDeviceWaitIdle(VkDevice device)}。 */
    public int vkDeviceWaitIdle(long device) {
        try { return (int) MH_vkDeviceWaitIdle.invokeExact(need(70), device); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkEndCommandBuffer(VkCommandBuffer commandBuffer)}。 */
    public int vkEndCommandBuffer(long commandBuffer) {
        try { return (int) MH_vkEndCommandBuffer.invokeExact(need(71), commandBuffer); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkEnumerateDeviceExtensionProperties(VkPhysicalDevice physicalDevice, const char* pLayerName, uint32_t* pPropertyCount, VkExtensionProperties* pProperties)}。 */
    public int vkEnumerateDeviceExtensionProperties(long physicalDevice, long pLayerName, long pPropertyCount, long pProperties) {
        try { return (int) MH_vkEnumerateDeviceExtensionProperties.invokeExact(need(72), physicalDevice, pLayerName, pPropertyCount, pProperties); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkEnumerateInstanceExtensionProperties(const char* pLayerName, uint32_t* pPropertyCount, VkExtensionProperties* pProperties)}。 */
    public int vkEnumerateInstanceExtensionProperties(long pLayerName, long pPropertyCount, long pProperties) {
        try { return (int) MH_vkEnumerateInstanceExtensionProperties.invokeExact(need(73), pLayerName, pPropertyCount, pProperties); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkEnumerateInstanceLayerProperties(uint32_t* pPropertyCount, VkLayerProperties* pProperties)}。 */
    public int vkEnumerateInstanceLayerProperties(long pPropertyCount, long pProperties) {
        try { return (int) MH_vkEnumerateInstanceLayerProperties.invokeExact(need(74), pPropertyCount, pProperties); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkEnumeratePhysicalDevices(VkInstance instance, uint32_t* pPhysicalDeviceCount, VkPhysicalDevice* pPhysicalDevices)}。 */
    public int vkEnumeratePhysicalDevices(long instance, long pPhysicalDeviceCount, long pPhysicalDevices) {
        try { return (int) MH_vkEnumeratePhysicalDevices.invokeExact(need(75), instance, pPhysicalDeviceCount, pPhysicalDevices); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkFreeMemory(VkDevice device, VkDeviceMemory memory, const VkAllocationCallbacks* pAllocator)}。 */
    public void vkFreeMemory(long device, long memory, long pAllocator) {
        try { MH_vkFreeMemory.invokeExact(need(76), device, memory, pAllocator); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkGetBufferMemoryRequirements(VkDevice device, VkBuffer buffer, VkMemoryRequirements* pMemoryRequirements)}。 */
    public void vkGetBufferMemoryRequirements(long device, long buffer, long pMemoryRequirements) {
        try { MH_vkGetBufferMemoryRequirements.invokeExact(need(77), device, buffer, pMemoryRequirements); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkGetDeviceQueue(VkDevice device, uint32_t queueFamilyIndex, uint32_t queueIndex, VkQueue* pQueue)}。 */
    public void vkGetDeviceQueue(long device, int queueFamilyIndex, int queueIndex, long pQueue) {
        try { MH_vkGetDeviceQueue.invokeExact(need(78), device, queueFamilyIndex, queueIndex, pQueue); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkGetImageMemoryRequirements(VkDevice device, VkImage image, VkMemoryRequirements* pMemoryRequirements)}。 */
    public void vkGetImageMemoryRequirements(long device, long image, long pMemoryRequirements) {
        try { MH_vkGetImageMemoryRequirements.invokeExact(need(79), device, image, pMemoryRequirements); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkGetPhysicalDeviceFormatProperties(VkPhysicalDevice physicalDevice, VkFormat format, VkFormatProperties* pFormatProperties)}。 */
    public void vkGetPhysicalDeviceFormatProperties(long physicalDevice, int format, long pFormatProperties) {
        try { MH_vkGetPhysicalDeviceFormatProperties.invokeExact(need(80), physicalDevice, format, pFormatProperties); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkGetPhysicalDeviceMemoryProperties(VkPhysicalDevice physicalDevice, VkPhysicalDeviceMemoryProperties* pMemoryProperties)}。 */
    public void vkGetPhysicalDeviceMemoryProperties(long physicalDevice, long pMemoryProperties) {
        try { MH_vkGetPhysicalDeviceMemoryProperties.invokeExact(need(81), physicalDevice, pMemoryProperties); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkGetPhysicalDeviceProperties(VkPhysicalDevice physicalDevice, VkPhysicalDeviceProperties* pProperties)}。 */
    public void vkGetPhysicalDeviceProperties(long physicalDevice, long pProperties) {
        try { MH_vkGetPhysicalDeviceProperties.invokeExact(need(82), physicalDevice, pProperties); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkGetPhysicalDeviceQueueFamilyProperties(VkPhysicalDevice physicalDevice, uint32_t* pQueueFamilyPropertyCount, VkQueueFamilyProperties* pQueueFamilyProperties)}。 */
    public void vkGetPhysicalDeviceQueueFamilyProperties(long physicalDevice, long pQueueFamilyPropertyCount, long pQueueFamilyProperties) {
        try { MH_vkGetPhysicalDeviceQueueFamilyProperties.invokeExact(need(83), physicalDevice, pQueueFamilyPropertyCount, pQueueFamilyProperties); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkGetPhysicalDeviceSurfaceCapabilitiesKHR(VkPhysicalDevice physicalDevice, VkSurfaceKHR surface, VkSurfaceCapabilitiesKHR* pSurfaceCapabilities)}。 */
    public int vkGetPhysicalDeviceSurfaceCapabilitiesKHR(long physicalDevice, long surface, long pSurfaceCapabilities) {
        try { return (int) MH_vkGetPhysicalDeviceSurfaceCapabilitiesKHR.invokeExact(need(84), physicalDevice, surface, pSurfaceCapabilities); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkGetPhysicalDeviceSurfaceFormatsKHR(VkPhysicalDevice physicalDevice, VkSurfaceKHR surface, uint32_t* pSurfaceFormatCount, VkSurfaceFormatKHR* pSurfaceFormats)}。 */
    public int vkGetPhysicalDeviceSurfaceFormatsKHR(long physicalDevice, long surface, long pSurfaceFormatCount, long pSurfaceFormats) {
        try { return (int) MH_vkGetPhysicalDeviceSurfaceFormatsKHR.invokeExact(need(85), physicalDevice, surface, pSurfaceFormatCount, pSurfaceFormats); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkGetPhysicalDeviceSurfacePresentModesKHR(VkPhysicalDevice physicalDevice, VkSurfaceKHR surface, uint32_t* pPresentModeCount, VkPresentModeKHR* pPresentModes)}。 */
    public int vkGetPhysicalDeviceSurfacePresentModesKHR(long physicalDevice, long surface, long pPresentModeCount, long pPresentModes) {
        try { return (int) MH_vkGetPhysicalDeviceSurfacePresentModesKHR.invokeExact(need(86), physicalDevice, surface, pPresentModeCount, pPresentModes); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkGetPhysicalDeviceSurfaceSupportKHR(VkPhysicalDevice physicalDevice, uint32_t queueFamilyIndex, VkSurfaceKHR surface, VkBool32* pSupported)}。 */
    public int vkGetPhysicalDeviceSurfaceSupportKHR(long physicalDevice, int queueFamilyIndex, long surface, long pSupported) {
        try { return (int) MH_vkGetPhysicalDeviceSurfaceSupportKHR.invokeExact(need(87), physicalDevice, queueFamilyIndex, surface, pSupported); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkGetQueryPoolResults(VkDevice device, VkQueryPool queryPool, uint32_t firstQuery, uint32_t queryCount, size_t dataSize, void* pData, VkDeviceSize stride, VkQueryResultFlags flags)}。 */
    public int vkGetQueryPoolResults(long device, long queryPool, int firstQuery, int queryCount, long dataSize, long pData, long stride, int flags) {
        try { return (int) MH_vkGetQueryPoolResults.invokeExact(need(88), device, queryPool, firstQuery, queryCount, dataSize, pData, stride, flags); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkGetSwapchainImagesKHR(VkDevice device, VkSwapchainKHR swapchain, uint32_t* pSwapchainImageCount, VkImage* pSwapchainImages)}。 */
    public int vkGetSwapchainImagesKHR(long device, long swapchain, long pSwapchainImageCount, long pSwapchainImages) {
        try { return (int) MH_vkGetSwapchainImagesKHR.invokeExact(need(89), device, swapchain, pSwapchainImageCount, pSwapchainImages); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkMapMemory(VkDevice device, VkDeviceMemory memory, VkDeviceSize offset, VkDeviceSize size, VkMemoryMapFlags flags, void** ppData)}。 */
    public int vkMapMemory(long device, long memory, long offset, long size, int flags, long ppData) {
        try { return (int) MH_vkMapMemory.invokeExact(need(90), device, memory, offset, size, flags, ppData); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkQueuePresentKHR(VkQueue queue, const VkPresentInfoKHR* pPresentInfo)}。 */
    public int vkQueuePresentKHR(long queue, long pPresentInfo) {
        try { return (int) MH_vkQueuePresentKHR.invokeExact(need(91), queue, pPresentInfo); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkQueueSubmit(VkQueue queue, uint32_t submitCount, const VkSubmitInfo* pSubmits, VkFence fence)}。 */
    public int vkQueueSubmit(long queue, int submitCount, long pSubmits, long fence) {
        try { return (int) MH_vkQueueSubmit.invokeExact(need(92), queue, submitCount, pSubmits, fence); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkResetCommandPool(VkDevice device, VkCommandPool commandPool, VkCommandPoolResetFlags flags)}。 */
    public int vkResetCommandPool(long device, long commandPool, int flags) {
        try { return (int) MH_vkResetCommandPool.invokeExact(need(93), device, commandPool, flags); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkResetFences(VkDevice device, uint32_t fenceCount, const VkFence* pFences)}。 */
    public int vkResetFences(long device, int fenceCount, long pFences) {
        try { return (int) MH_vkResetFences.invokeExact(need(94), device, fenceCount, pFences); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkUnmapMemory(VkDevice device, VkDeviceMemory memory)}。 */
    public void vkUnmapMemory(long device, long memory) {
        try { MH_vkUnmapMemory.invokeExact(need(95), device, memory); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code void vkUpdateDescriptorSets(VkDevice device, uint32_t descriptorWriteCount, const VkWriteDescriptorSet* pDescriptorWrites, uint32_t descriptorCopyCount, const VkCopyDescriptorSet* pDescriptorCopies)}。 */
    public void vkUpdateDescriptorSets(long device, int descriptorWriteCount, long pDescriptorWrites, int descriptorCopyCount, long pDescriptorCopies) {
        try { MH_vkUpdateDescriptorSets.invokeExact(need(96), device, descriptorWriteCount, pDescriptorWrites, descriptorCopyCount, pDescriptorCopies); } catch (Throwable t) { throw rethrow(t); }
    }

    /** {@code VkResult vkWaitForFences(VkDevice device, uint32_t fenceCount, const VkFence* pFences, VkBool32 waitAll, uint64_t timeout)}。 */
    public int vkWaitForFences(long device, int fenceCount, long pFences, int waitAll, long timeout) {
        try { return (int) MH_vkWaitForFences.invokeExact(need(97), device, fenceCount, pFences, waitAll, timeout); } catch (Throwable t) { throw rethrow(t); }
    }
}
