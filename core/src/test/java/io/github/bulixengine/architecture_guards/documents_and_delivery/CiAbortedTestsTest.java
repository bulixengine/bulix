package io.github.bulixengine.architecture_guards.documents_and_delivery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * GPU の試験が緑のまま中断したことを落とす検査 {@code scripts/continuous-integration/CiAbortedTests.java}（BX-372）が、走っていない形を見逃さないこと。
 */
class CiAbortedTestsTest {
    @TempDir
    Path root;

    private static final String NO_GL = "<skipped message='org.opentest4j.TestAbortedException: OpenGL を使えない: GLFW を初期化できない'/>";
    private static final String NO_FONT = "<skipped message='org.opentest4j.TestAbortedException: Arial が無い環境'/>";

    private int check(String... bodies) throws Exception {
        Path dir = Files.createDirectories(root.resolve("core-gl/build/test-results/test"));
        StringBuilder xml = new StringBuilder("<testsuite>");
        for (String b : bodies) xml.append("<testcase name='t' classname='C'>").append(b).append("</testcase>");
        Files.writeString(dir.resolve("TEST-C.xml"), xml + "</testsuite>", StandardCharsets.UTF_8);
        return run("linux", "core-gl");
    }

    private int run(String... args) throws IOException, InterruptedException {
        Path table = Files.writeString(root.resolve("t.txt"), "# 表\nlinux | core-gl | 2 | 1\n", StandardCharsets.UTF_8);
        List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                Path.of("scripts/continuous-integration/CiAbortedTests.java").toAbsolutePath().toString(), "--root=" + root, "--table=" + table));
        cmd.addAll(List.of(args));
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().remove("GITHUB_STEP_SUMMARY"); // CI の中で動いても、この試験の結果をジョブのサマリーへ書かない
        pb.environment().remove("GITHUB_ACTIONS");
        Process p = pb.start();
        p.getInputStream().readAllBytes();
        return p.waitFor();
    }

    @Test
    void failsWhenDeviceTestsDidNotRun() throws Exception {
        assertEquals(0, check("", "", NO_GL), "上限までの中断は通す");
        assertEquals(0, check("", "", NO_FONT, NO_FONT, "<skipped/>"), "GPU・画面でない中断は数えない");
        assertEquals(1, check("", "", NO_GL, NO_GL), "中断が上限を超えた");
        assertEquals(1, check("", NO_FONT), "走った数が下限を下回った");
        assertEquals(1, run("linux", "core-vulkan"), "表に行が無い・結果が無いモジュール");
        assertEquals(0, run("windows", "core-gl", "--report"), "数を出すだけのとき");
    }

    /** push の CI が、GL・Vulkan・Windows を実際に走らせる手順と、この検査を持つ。 */
    @Test
    void pushCiRunsTheDevicesAndChecksTheCounts() throws IOException {
        String yaml = Files.readString(Path.of(".github/workflows/build.yml"), StandardCharsets.UTF_8).replaceAll("(?m)^\\s*#.*$", "");
        for (String need : List.of("x11-headless.sh ./gradlew :core:test", "x11-headless.sh ./gradlew :core-gl:test", ":core-vulkan:test",
                "wayland-headless.sh ./gradlew :core-desktop:test", "runs-on: windows-", "CiAbortedTests.java linux core core-demo\n",
                "CiAbortedTests.java linux core-gl core-lwjgl core-vulkan core-desktop\n", "CiAbortedTests.java windows")) {
            assertTrue((yaml.replace("\r\n", "\n") + "\n").contains(need), "build.yml に無い: " + need);
        }
    }
}
