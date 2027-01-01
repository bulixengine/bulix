package io.github.bulixengine.desktop.gl;

import io.github.bulixengine.gl.GlApi;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.lang.foreign.MemorySegment;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/**
 * FFM 版の GL の呼び出しの部品（BX-259 ③）: {@code GlFunctions} は {@code scripts/file-generation/GenGlBindings.java} が Khronos の {@code gl.xml} と
 * 使う関数の一覧から作った生成物のままで、手で直していないこと（生成し直して比べる）。関数の番地を持たない部品は、呼ぶと
 * JVM を落とさずに名前つきで断る。ネイティブの GL は使わない（どの OS でも回る）。
 */
class GlFunctionsTest {
    private static final Path GENERATED = Path.of("core-desktop/src/main/java/io/github/bulixengine/desktop/gl/GlFunctions.java");

    @Test
    void generatedBindingsAreUpToDateWithTheRegistry() throws IOException, InterruptedException {
        Path out = Files.createTempFile("GlFunctions", ".java");
        try {
            String java = ProcessHandle.current().info().command().orElseThrow();
            Process p = new ProcessBuilder(java, "scripts/file-generation/GenGlBindings.java", "scripts/file-generation/khronos/gl.xml", "scripts/file-generation/khronos/gl-functions.txt",
                    out.toString()).redirectErrorStream(true).start();
            String log = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(p.waitFor(2, TimeUnit.MINUTES), "生成が終わらない");
            assertEquals(0, p.exitValue(), log);
            assertEquals(normalize(Files.readString(out)), normalize(Files.readString(GENERATED)),
                    "GlFunctions.java が生成物と違う（手で直さない。gl-functions.txt を変えたら scripts/file-generation/GenGlBindings.java で生成し直す）");
        } finally {
            Files.deleteIfExists(out);
        }
    }

    private static String normalize(String s) {
        return s.replace("\r\n", "\n");
    }

    @Test
    void theListIsWhatTheGeneratedClassBinds() throws IOException {
        List<String> listed = Files.readAllLines(Path.of("scripts/file-generation/khronos/gl-functions.txt"), StandardCharsets.UTF_8).stream()
                .map(String::strip).filter(l -> !l.isEmpty() && !l.startsWith("#")).toList();
        assertEquals(listed, GlFunctions.NAMES);
        for (String name : listed) {
            assertTrue(Arrays.stream(GlFunctions.class.getMethods()).anyMatch(m -> m.getName().equals(name)), "部品に無い: " + name);
        }
    }

    @Test
    void everyPortFunctionHasAGeneratedCounterpart() {
        // 口の glFoo は、GL の glFoo か、値を 1 つ返す形（LWJGL の呼び名）の glFoov・glFoo_v（glGetIntegeri → glGetIntegeri_v）で呼ぶ
        for (Method m : GlApi.class.getMethods()) {
            String n = m.getName();
            if (!n.startsWith("gl")) continue;
            List<String> candidates = List.of(n, n + "v", n + "_v");
            assertTrue(candidates.stream().anyMatch(GlFunctions.NAMES::contains), "口の " + n + " に当たる GL の関数が一覧に無い");
        }
    }

    @Test
    void missingFunctionsRefuseByNameInsteadOfCrashing() {
        GlFunctions none = new GlFunctions(name -> name.equals("glFlush") ? null : MemorySegment.NULL);
        assertFalse(none.has("glBufferStorage"));
        assertEquals(GlFunctions.NAMES, none.missing());
        UnsupportedOperationException e = assertThrows(UnsupportedOperationException.class, () -> none.glBufferStorage(0, 0L, 0L, 0));
        assertTrue(e.getMessage().contains("glBufferStorage"), e.getMessage());
        assertThrows(IllegalArgumentException.class, () -> none.has("glBegin"), "一覧に無い名前は問えない");
    }
}
