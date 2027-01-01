package io.github.bulixengine.benchmark.regression_gates.start_up;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarFile;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.tools.ToolProvider;

/**
 * 基準の版の上で動かす {@link StartupProbe} を用意する。公開のパッケージの名前が変わる前の版（2.0.0-rc.12 まで。BX-421）には今の名前の型が
 * 無いので、同じソースの import だけを {@value #TABLE} で前の名前に戻し、その版の JAR に対して組む。測る中身は変えない。
 *
 * <p>基準（{@code start-up.txt} の {@code base}）を今の名前の版へ進めたら、この型は消す。</p>
 */
final class ProbeForBase {
    private static final String TABLE = "scripts/release/renamed-packages/moved-types.tsv", ROOT = "io.github.bulixengine.";
    private static final Path SOURCE = Path.of("core/src/benchmark/java", StartupProbe.class.getName().replace('.', '/') + ".java");
    private static final Pattern IMPORT = Pattern.compile("(?m)^import " + Pattern.quote(ROOT) + "([\\w.]+);");

    private ProbeForBase() { }

    /** {@code engine} の上で動く測定役のクラスパス。今の名前の版なら {@code built}（普段の出力）のまま。 */
    static String classpath(Path engine, String built, Path work) throws IOException {
        try (JarFile jar = new JarFile(engine.toFile())) {
            if (jar.getEntry("io/github/bulixengine/api/BulixEngine.class") != null) return built;
        }
        Path source = work.resolve("source").resolve(SOURCE.getFileName()), classes = Files.createDirectories(work.resolve("classes"));
        Files.createDirectories(source.getParent());
        Files.writeString(source, withOldNames(Files.readString(SOURCE), Files.readAllLines(Path.of(TABLE))));
        int exit = ToolProvider.getSystemJavaCompiler().run(null, null, null, "-encoding", "UTF-8", "-g", "-proc:none",
                "-cp", engine + File.pathSeparator + built, "-d", classes.toString(), source.toString());
        if (exit != 0) throw new IllegalStateException("基準の版 " + engine.getFileName() + " の名前で " + source + " を組めない");
        return classes.toString();
    }

    /** {@code source} の import を、{@code table}（前 TAB 今）で前の名前に戻す。表に無い型はそのまま。 */
    static String withOldNames(String source, List<String> table) {
        Map<String, String> old = new HashMap<>();
        for (String line : table) {
            String[] names = line.split("\t");
            if (names.length == 2) old.put(names[1], names[0]);
        }
        return IMPORT.matcher(source).replaceAll(m -> Matcher.quoteReplacement("import " + ROOT + old.getOrDefault(m.group(1), m.group(1)) + ";"));
    }
}
