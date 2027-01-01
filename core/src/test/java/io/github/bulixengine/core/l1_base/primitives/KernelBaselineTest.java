package io.github.bulixengine.core.l1_base.primitives;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.io.InputStream;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * エンジン再設計 Milestone 0 の番人: 外部依存ゼロ・JVM フラグ強制ゼロ。
 * 利用側（Minecraft ランチャー等）に特別な起動引数も追加ネイティブも要求しないことを機械的に守る。
 */
class KernelBaselineTest {


    @Test
    void testJvmRunsWithoutKernelFlags() {
        List<String> args = ManagementFactory.getRuntimeMXBean().getInputArguments();
        assertFalse(args.contains("--enable-preview"), args.toString());
        assertTrue(args.stream().noneMatch(a -> a.startsWith("--add-modules") || a.startsWith("--enable-native-access")), args.toString());
        assertFalse(ModuleLayer.boot().findModule("jdk.incubator.vector").isPresent(),
                "テストは incubator モジュール無しで走る（任意プラグインが無くても動く証明）");
    }

    @Test
    void buildFilesDoNotForceFlagsOrNativeExtras() throws IOException {
        for (String file : List.of("build.gradle", "core/build.gradle", "core/dev.gradle", "core-gl/build.gradle", "core-gl/dev.gradle",
                "core-lwjgl/build.gradle", "core-lwjgl/dev.gradle")) {
            String text = Files.readString(Path.of(file));
            for (String forbidden : List.of("--enable-preview", "--add-modules", "--enable-native-access", "jdk.incubator", "harfbuzz")) {
                assertFalse(text.contains(forbidden), file + " に " + forbidden);
            }
        }
    }

    /**
     * FFM（{@code java.lang.foreign}）と起動引数 {@code --enable-native-access} を求めるのはデスクトップのモジュールと Vulkan のモジュール
     * だけ（決定 BD・CF。BX-259 ⑤ で Vulkan のローダを FFM で呼ぶ。{@code :core}・{@code :core-gl}・{@code :core-lwjgl} は求めない。MOD は MOD の {@code ModHealthRatchetTest} が見る）。
     */
    @Test
    void onlyTheDesktopAndVulkanModulesAskForNativeAccess() throws IOException {
        for (String module : List.of("core-desktop", "core-vulkan")) {
            String build = io.github.bulixengine.architecture_guards.RatchetSupport.buildScript(Path.of(""), module);
            assertTrue(build.contains("--enable-native-access"), module + " は試験で FFM を許す");
            assertTrue(build.contains("languageVersion = JavaLanguageVersion.of(25)"), "FFM を使うモジュールは Java 25: " + module);
            assertFalse(build.contains("org.lwjgl:lwjgl-vulkan"), "Vulkan は LWJGL を使わない: " + module);
        }
    }

    @Test
    void kernelClassesAreNotPreviewClassFiles() throws IOException {
        for (Class<?> c : List.of(io.github.bulixengine.core.l1_base.primitives.offheap_memory.OffHeapColumns.class,
                io.github.bulixengine.core.l1_base.primitives.offheap_memory.AtomTable.class,
                io.github.bulixengine.core.l1_base.primitives.css_units.PackedCssValue.class)) {
            try (InputStream in = c.getResourceAsStream(c.getSimpleName() + ".class")) {
                assertNotNull(in, c.getName());
                byte[] head = in.readNBytes(8);
                int minor = ((head[4] & 0xFF) << 8) | (head[5] & 0xFF);
                assertNotEquals(0xFFFF, minor, c.getName() + " はプレビュー印のクラス（--enable-preview 必須になる）");
            }
        }
    }
}
