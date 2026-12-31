package io.github.bulixengine.core;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 構造の番人（{@link ArchitectureHealthTest}・{@link ModuleDependencyGuardTest}・{@link LayoutPaintGuardTest}・{@link EngineStateGuardTest}・
 * {@link PaintPipelineGuardTest}・{@link RemovedTypesGuardTest}）が走査するソースの場所と、共通の読み手。
 */
final class ArchitectureSources {
    private ArchitectureSources() {}

    static final List<String> ALL_MODULE_MAIN_ROOTS = List.of(
            "core/src/main/java", "core-gl/src/main/java", "core-vulkan/src/main/java",
            "core-lwjgl/src/main/java", "core-desktop/src/main/java", RatchetSupport.GENERATED_CSS_ROOT);

    static final List<String> PURE_JAVA_MAIN_ROOTS = List.of(
            "core/src/main/java", "core-gl/src/main/java", "core-vulkan/src/main/java",
            "core-lwjgl/src/main/java", RatchetSupport.GENERATED_CSS_ROOT);

    /** FFM（{@code java.lang.foreign}）で OS・ドライバを呼ぶ Java 25 のモジュールのうち、上の走査に入るもの（BX-259 ⑤: Vulkan のローダ）。 */
    static final Set<String> FFM_MAIN_ROOTS = Set.of("core-vulkan/src/main/java");

    static Path repoRoot() {
        Path p = Path.of("").toAbsolutePath();
        while (p != null && !Files.exists(p.resolve("settings.gradle"))) p = p.getParent();
        assertTrue(p != null, "リポジトリルートが見つからない");
        return p;
    }

    /** {@code path}（ディレクトリなら配下の .java 全て、ファイルならそれ 1 つ）のコメントでない行のうち {@code p} に当たる行。 */
    static List<String> checkCodeLines(Path path, Pattern p) throws IOException {
        return RatchetSupport.codeLineHits(path, p);
    }

    static List<String> checkTypeNames(Path base, List<String> names) throws IOException {
        return RatchetSupport.typeNameHits(base, names);
    }

    /** 全モジュールの本体とテスト・ベンチ・見本のソースの根。 */
    static List<String> allSourceRoots() {
        List<String> roots = new ArrayList<>(ALL_MODULE_MAIN_ROOTS);
        // GL の描画器の試験は :core-gl に置く（BX-367D）
        roots.addAll(List.of("core/src/test/java", "core/src/testFixtures/java", "core/src/jmh/java", "core/demo/java", "core-gl/src/test/java"));
        return roots;
    }
}
