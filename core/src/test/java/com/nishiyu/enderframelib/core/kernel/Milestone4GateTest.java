package com.nishiyu.enderframelib.core.kernel;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/** エンジン再設計 Milestone 4 の番人（機械的ゲート）。 */
class Milestone4GateTest {

    private static final Path MAIN = Path.of("core/src/main/java/com/nishiyu/enderframelib");

    /**
     * GPU のカーネルは LWJGL を知らず Device 越しにだけ触る（:core の本体全体が LWJGL を持たないことは
     * {@code ArchitectureHealthTest#coreMainHasNoLwjgl}。M6b）。
     * Minecraft・プレビュー API の禁止は {@code ArchitectureHealthTest#coreModuleBoundaryPurity} が全体で見る。
     */
    @Test
    void kernelGpuPackageIsGlFree() throws IOException {
        try (var files = Files.walk(MAIN.resolve("core/kernel/gpu"))) { // 下位パッケージ（rhi）も対象
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String s = Files.readString(p);
                assertFalse(s.contains("org.lwjgl"), p + ": GL/LWJGL に依存してはならない（Device 越しにだけ触る）");
            }
        }
    }

    @Test
    void recordStridesAreTheDesignedSizes() {
        assertEquals(32, com.nishiyu.enderframelib.core.kernel.gpu.GpuRecords.TRANSFORM_STRIDE); // 行列 6 f（決定 BL で補間の欄を消した）
        assertEquals(64, com.nishiyu.enderframelib.core.kernel.gpu.GpuRecords.CLIP_STRIDE);
        assertEquals(16, com.nishiyu.enderframelib.core.kernel.gpu.GpuRecords.EFFECT_STRIDE); // 不透明度 1 f
        assertEquals(128, com.nishiyu.enderframelib.core.kernel.gpu.GpuRecords.PRIMITIVE_STRIDE);
    }

    @Test
    void hotPathsHaveNoStringFormatOrRegex() throws IOException {
        try (var files = Files.walk(MAIN.resolve("core/kernel/gpu"))) { // 下位パッケージ（rhi）も対象
            for (Path p : files.filter(f -> f.toString().endsWith(".java")).toList()) {
                String s = Files.readString(p);
                assertFalse(s.contains("String.format"), p.toString());
                assertFalse(s.contains("java.util.regex"), p.toString());
                assertFalse(s.contains("new HashMap"), p.toString());
            }
        }
    }
}
