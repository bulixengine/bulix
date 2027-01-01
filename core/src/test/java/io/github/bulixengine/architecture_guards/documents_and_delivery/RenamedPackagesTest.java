package io.github.bulixengine.architecture_guards.documents_and_delivery;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 利用者に渡す、公開のパッケージの名前を書き換える道具（{@code scripts/release/renamed-packages}。BX-421）が、今の型を指し、何度掛けても同じ結果になるか。 */
class RenamedPackagesTest {
    private static final Path TOOL = Path.of("scripts/release/renamed-packages");
    /** 手で書いた型と、組むときに生成する型（{@code api.ui.css} の {@code Css}・{@code Keyword}）。 */
    private static final List<Path> SOURCES = List.of(Path.of("core/src/main/java/io/github/bulixengine"), Path.of("core/build/generated/sources/css/java/main/io/github/bulixengine"));

    @Test
    void everyNewNameInTheTableExists() throws IOException {
        List<String[]> rows = Files.readAllLines(TOOL.resolve("moved-types.tsv")).stream().filter(l -> !l.startsWith("#")).map(l -> l.split("\t")).toList();
        assertTrue(rows.size() > 300, "対応表が読めていない: " + rows.size());
        assertEquals(List.of(), rows.stream().map(r -> r[1]).filter(now -> SOURCES.stream().noneMatch(s -> Files.exists(s.resolve(now.replace('.', '/') + ".java")))).toList(),
                "対応表の今の名前の型が無い。公開の型を動かしたら、scripts/release/renamed-packages/moved-types.tsv の右側も直す");
    }

    @Test
    void oldNamesAreRewrittenAndOtherFilesStayAsTheyAre(@TempDir Path dir) throws Exception {
        Path user = dir.resolve("Page.java"), plain = dir.resolve("Plain.java"), text = dir.resolve("Names.java");
        Files.writeString(user, """
                package app;

                import io.github.bulixengine.host.View;
                import io.github.bulixengine.web.*;
                import io.github.bulixengine.platform.window.WindowEvents;

                class Page {
                    Element body(View v) { return v.window().getDocument().querySelector("body"); }
                    WindowEvents.Region caption() { return WindowEvents.Region.CAPTION; }
                }
                """);
        String sorted = "package app;\n\nimport java.util.Map;\nimport java.util.List;\n\nclass Plain { Map<String, List<String>> m; }\n";
        Files.writeString(plain, sorted);
        Files.writeString(text, "package app;\n\nclass Names { String web = \"io.github.bulixengine.web.\"; }\n");

        String first = run(dir), once = Files.readString(user);
        assertEquals("""
                package app;

                import io.github.bulixengine.api.View;
                import io.github.bulixengine.api.dom.Element;
                import io.github.bulixengine.api.frame.WindowRegion;
                import io.github.bulixengine.spi.window.WindowEvents;

                class Page {
                    Element body(View v) { return v.window().getDocument().querySelector("body"); }
                    WindowRegion caption() { return WindowRegion.CAPTION; }
                }
                """, once);
        assertEquals(sorted, Files.readString(plain), "古い名前の無いファイルを変えた");
        assertTrue(first.contains("Names.java:3"), "文字列に書いた古い名前を知らせていない: " + first);
        run(dir);
        assertEquals(once, Files.readString(user), "2 回目で結果が変わった");
    }

    private static String run(Path dir) throws IOException, InterruptedException {
        Process p = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Dstdout.encoding=UTF-8",
                TOOL.resolve("RewriteImports.java").toString(), dir.toString()).redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertEquals(0, p.waitFor(), out);
        return out;
    }
}
