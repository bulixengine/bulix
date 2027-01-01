package io.github.bulixengine.core.l1_base.text;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 行分割クラスの表（{@code line-break.txt}。BX-345）は {@code scripts/file-generation/GenLineBreakTable.java} が Unicode の LineBreak.txt から作った
 * 生成物のままで、手で直していないこと（生成し直して比べる）。
 */
class LineBreakClassesTest {
    private static final Path GENERATED = Path.of("core/src/main/resources/io/github/bulixengine/core/l1_base/text/line-break.txt");

    @Test
    void generatedTableIsUpToDateWithTheUnicodeData() throws IOException, InterruptedException {
        Path out = Files.createTempFile("line-break", ".txt");
        try {
            String java = ProcessHandle.current().info().command().orElseThrow();
            Process p = new ProcessBuilder(java, "scripts/file-generation/GenLineBreakTable.java", "scripts/file-generation/unicode/LineBreak-15.0.0.txt", out.toString())
                    .redirectErrorStream(true).start();
            String log = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(p.waitFor(2, TimeUnit.MINUTES), "生成が終わらない");
            assertEquals(0, p.exitValue(), log);
            assertEquals(normalize(Files.readString(out)), normalize(Files.readString(GENERATED)),
                    "line-break.txt が生成物と違う（手で直さない。scripts/file-generation/GenLineBreakTable.java で生成し直す）");
        } finally {
            Files.deleteIfExists(out);
        }
    }

    private static String normalize(String s) {
        return s.replace("\r\n", "\n");
    }
}
