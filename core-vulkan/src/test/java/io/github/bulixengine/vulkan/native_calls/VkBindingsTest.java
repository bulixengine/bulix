package io.github.bulixengine.vulkan.native_calls;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.vulkan.native_calls.VkStructs.*;
import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/**
 * FFM 版の Vulkan の呼び出しの部品（計画書 §3.8 BX-259 ⑤）: {@code VkFunctions}・{@code VkStructs}・{@code VkConst} は
 * {@code scripts/file-generation/GenVkBindings.java} が Khronos の {@code vk.xml} と使うものの一覧から作った生成物のままで、手で直していないこと
 * （生成し直して比べる）。構造体の配置は C の規則（64 ビット）で、Vulkan の仕様の値と合うこと。番地を引けない関数は JVM を落とさずに
 * 名前つきで断る。ネイティブの Vulkan は使わない（どの OS でも回る）。
 */
class VkBindingsTest {
    private static final Path DIR = Path.of("core-vulkan/src/main/java/io/github/bulixengine/vulkan/native_calls");
    private static final List<String> GENERATED = List.of("VkFunctions.java", "VkStructs.java", "VkConst.java");

    @Test
    void generatedBindingsAreUpToDateWithTheRegistry() throws IOException, InterruptedException {
        Path out = Files.createTempDirectory("vk-bindings");
        try {
            String java = ProcessHandle.current().info().command().orElseThrow();
            Process p = new ProcessBuilder(java, "scripts/file-generation/GenVkBindings.java", "scripts/file-generation/khronos/vk.xml", "scripts/file-generation/khronos/vk-bindings.txt",
                    out.toString()).redirectErrorStream(true).start();
            String log = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(p.waitFor(2, TimeUnit.MINUTES), "生成が終わらない");
            assertEquals(0, p.exitValue(), log);
            for (String name : GENERATED) {
                assertEquals(normalize(Files.readString(out.resolve(name))), normalize(Files.readString(DIR.resolve(name))),
                        name + " が生成物と違う（手で直さない。vk-bindings.txt を変えたら scripts/file-generation/GenVkBindings.java で生成し直す）");
            }
        } finally {
            try (var files = Files.list(out)) {
                for (Path f : files.toList()) Files.deleteIfExists(f);
            }
            Files.deleteIfExists(out);
        }
    }

    private static String normalize(String s) {
        return s.replace("\r\n", "\n");
    }

    @Test
    void theListIsWhatTheGeneratedClassBinds() throws IOException {
        List<String> functions = new ArrayList<>();
        String section = "";
        for (String raw : Files.readAllLines(Path.of("scripts/file-generation/khronos/vk-bindings.txt"), StandardCharsets.UTF_8)) {
            String l = raw.strip();
            if (l.isEmpty() || l.startsWith("#")) continue;
            if (l.startsWith("[")) section = l;
            else if (section.equals("[functions]")) functions.add(l);
        }
        assertEquals(functions.stream().sorted().toList(), VkFunctions.NAMES);
        assertEquals(VkFunctions.NAMES.size(), VkFunctions.LEVELS.length());
        // ローダから引くのは vkCreateInstance と列挙だけ。デバイスの関数は第 1 引数がデバイスかその子
        for (String global : List.of("vkCreateInstance", "vkEnumerateInstanceExtensionProperties", "vkEnumerateInstanceLayerProperties")) {
            assertEquals('0', VkFunctions.LEVELS.charAt(VkFunctions.NAMES.indexOf(global)), global);
        }
        for (String inst : List.of("vkCreateDevice", "vkEnumeratePhysicalDevices", "vkCreateWin32SurfaceKHR", "vkDestroySurfaceKHR")) {
            assertEquals('1', VkFunctions.LEVELS.charAt(VkFunctions.NAMES.indexOf(inst)), inst);
        }
        for (String dev : List.of("vkQueueSubmit", "vkCmdDraw", "vkCreateSwapchainKHR", "vkDestroyDevice")) {
            assertEquals('2', VkFunctions.LEVELS.charAt(VkFunctions.NAMES.indexOf(dev)), dev);
        }
    }

    @Test
    void structLayoutsFollowTheCRulesOfTheSpec() {
        // Vulkan-Headers の vulkan_core.h を 64 ビットの C で組んだ値（LWJGL の SIZEOF とも一致）
        assertEquals(48, VkApplicationInfo.SIZEOF);
        assertEquals(64, VkInstanceCreateInfo.SIZEOF);
        assertEquals(88, VkImageCreateInfo.SIZEOF);
        assertEquals(824, VkPhysicalDeviceProperties.SIZEOF);
        assertEquals(504, VkPhysicalDeviceLimits.SIZEOF);
        assertEquals(520, VkPhysicalDeviceMemoryProperties.SIZEOF);
        assertEquals(16, VkClearValue.SIZEOF);
        assertEquals(80, VkImageBlit.SIZEOF);
        assertEquals(104, VkSwapchainCreateInfoKHR.SIZEOF);
        assertEquals(40, VkWin32SurfaceCreateInfoKHR.SIZEOF);
        assertEquals(144, VkGraphicsPipelineCreateInfo.SIZEOF);
        // 欄の位置: 8 バイトに揃うポインタの前の詰め物
        assertEquals(0, VkImageCreateInfo.sType);
        assertEquals(8, VkImageCreateInfo.pNext);
        assertEquals(20, VkImageCreateInfo.imageType);
        assertEquals(296, VkPhysicalDeviceProperties.limits);
        assertEquals(800, VkPhysicalDeviceProperties.sparseProperties);
        assertEquals(24, VkWin32SurfaceCreateInfoKHR.hinstance);
        assertEquals(32, VkWin32SurfaceCreateInfoKHR.hwnd);
    }

    @Test
    void constantsCarryTheRegistryValues() {
        assertEquals(0, VkConst.VK_SUCCESS);
        assertEquals(-1000001004, VkConst.VK_ERROR_OUT_OF_DATE_KHR);
        assertEquals(1000001003, VkConst.VK_SUBOPTIMAL_KHR);
        assertEquals(1000001002, VkConst.VK_IMAGE_LAYOUT_PRESENT_SRC_KHR);
        assertEquals(1000009000, VkConst.VK_STRUCTURE_TYPE_WIN32_SURFACE_CREATE_INFO_KHR);
        assertEquals(-1000069000, VkConst.VK_ERROR_OUT_OF_POOL_MEMORY);
        assertEquals(-1, VkConst.VK_QUEUE_FAMILY_IGNORED);
        assertEquals("VK_KHR_win32_surface", VkConst.VK_KHR_WIN32_SURFACE_EXTENSION_NAME);
    }

    @Test
    void missingFunctionsRefuseByNameInsteadOfCrashing() {
        VkFunctions none = new VkFunctions((name, level) -> name.equals("vkCreateInstance") ? null : MemorySegment.NULL);
        assertFalse(none.has("vkQueueSubmit"));
        UnsupportedOperationException e = assertThrows(UnsupportedOperationException.class, () -> none.vkDeviceWaitIdle(1L));
        assertTrue(e.getMessage().contains("vkDeviceWaitIdle"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> none.has("vkCmdDrawMeshTasksEXT"), "一覧に無い名前は問えない");
    }
}
