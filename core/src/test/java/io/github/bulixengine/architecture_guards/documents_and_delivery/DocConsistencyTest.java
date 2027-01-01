package io.github.bulixengine.architecture_guards.documents_and_delivery;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.io.StringWriter;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.tools.Diagnostic;
import javax.tools.DiagnosticCollector;
import javax.tools.JavaCompiler;
import javax.tools.JavaFileObject;
import javax.tools.SimpleJavaFileObject;
import javax.tools.ToolProvider;
import javax.xml.parsers.SAXParser;
import javax.xml.parsers.SAXParserFactory;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.xml.sax.SAXParseException;
import org.xml.sax.helpers.DefaultHandler;

/**
 * 文書と実装のずれを機械的に見つける（ENGINE_REARCHITECTURE_PLAN BX-088）。
 *
 * <p>2026-11-17 の点検で、{@code core/README.md} が存在しないクラス（{@code api.ui.React}・{@code useState}）を例示し、
 * 設計書が存在しないファイル（{@code core/MEASUREMENT.md}・{@code STANDALONE_RENDERING.md}）へリンクし、性能値が文書ごとに
 * 食い違っていた。どれも利用者が「無いものを探す」ことになるので、次の 4 つを検査する。</p>
 * <ol>
 *   <li>追跡している Markdown と HTML の相対リンクが実在し、追跡対象外（{@code .gitignore}）の文書を指していない</li>
 *   <li>{@code core/README.md} の {@code java} のコード例がコンパイルできる</li>
 *   <li>README（リポジトリ直下と {@code core/}）に書いた性能値（{@code `… ms`}）が、出所である {@code BENCHMARK.html} の
 *   「今の経路」の節にある（計画書 §1.8 決定 Z）。WPT の合格数がラチェットの一覧の実数と一致する</li>
 *   <li>{@code core/README.md} の単体のアプリの組み方が、見本の組み立てと同じ引数を使う（BX-407A）</li>
 * </ol>
 * 作業ディレクトリはリポジトリ直下（{@code core/dev.gradle} の {@code test} が設定する）。
 */
class DocConsistencyTest {

    private static final Path ROOT = Path.of("").toAbsolutePath();
    private static final Path CORE_README = ROOT.resolve("core/README.md");
    private static final Path BENCHMARK = ROOT.resolve("docs/BENCHMARK.html");
    private static final Path ARCHIVED_PLANS = ROOT.resolve("docs/plan/archive");
    private static final Path REPORTS = ROOT.resolve("docs/report");

    /**
     * 検査する文書: リポジトリ直下・docs/ の全体（計画書と ARCHIVE を含む）・追跡している core 配下の README。MOD の文書（mod/ 直下と
     * その下の docs）は MOD の {@code ModDocLinksTest} が同じ規則（{@link DocLinks}）で見る（BX-339）。
     * {@code docs/plan/archive/} は過去の計画の原文（当時のパス・消えた型へのリンクをそのまま残す読み物）なので見ない。{@code docs/report/} は
     * 追跡しない置き場（{@code .gitignore}）なので見ない。
     */
    static List<Path> trackedDocs() throws IOException {
        List<Path> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(ROOT)) {
            s.filter(p -> p.toString().endsWith(".md")).sorted().forEach(out::add);
        }
        try (Stream<Path> s = Files.walk(ROOT.resolve("docs"))) {
            s.filter(p -> p.toString().endsWith(".md") || (p.getParent().equals(ROOT.resolve("docs")) && p.toString().endsWith(".html")))
                    .filter(p -> !p.startsWith(ARCHIVED_PLANS) && !p.startsWith(REPORTS))
                    .sorted().forEach(out::add);
        }
        out.add(CORE_README);
        for (String guide : List.of("core/src/benchmark/README.md", "core/src/benchmark/other_engines/README.md", "core-demo/README.md", "scripts/README.md", "scripts/documentation/docs-site/README.md")) {
            out.add(ROOT.resolve(guide));
        }
        return out;
    }

    /** {@code .gitignore} の「core 配下の .md は README 以外追跡しない」に当たるか（clone した人の手元には無い文書）。 */
    static boolean untrackedCoreDoc(Path target) {
        return DocLinks.untrackedCoreDoc(ROOT, target);
    }

    /** 文書のリンク切れ（実在しない・追跡対象外を指す）を「文書: リンク（理由）」の一覧で返す。 */
    static List<String> brokenLinks(Path doc, String text) {
        return DocLinks.broken(ROOT, doc, text);
    }

    @Test
    void relativeLinksInTrackedDocsResolve() throws IOException {
        List<String> bad = new ArrayList<>();
        for (Path doc : trackedDocs()) {
            if (!Files.exists(doc)) continue;
            bad.addAll(brokenLinks(doc, Files.readString(doc, StandardCharsets.UTF_8)));
        }
        assertTrue(bad.isEmpty(), "文書のリンク切れ（リンク先を直すか、リンクをやめて文章で説明する）:\n  " + String.join("\n  ", bad));
    }

    @Test
    void linkCheckerSeesMissingAndUntrackedTargets() {
        Path doc = ROOT.resolve("core/README.md");
        List<String> bad = brokenLinks(doc, "see [a](NO_SUCH_FILE.md) and [b](../docs/plan/ENGINE_REARCHITECTURE_PLAN.md) and [c](../README.md) and `[d](x.md)`");
        assertTrue(bad.stream().anyMatch(s -> s.contains("NO_SUCH_FILE.md")), bad.toString());
        assertTrue(bad.stream().noneMatch(s -> s.contains("ENGINE_REARCHITECTURE_PLAN.md")), "docs/ の計画書は追跡している: " + bad);
        // core 配下の README 以外の .md は追跡しない（作業メモ）。手元にあっても、リンク先にしてはいけない
        assertTrue(untrackedCoreDoc(ROOT.resolve("core/NOTES.md")));
        assertFalse(untrackedCoreDoc(ROOT.resolve("core/README.md")));
        assertFalse(untrackedCoreDoc(ROOT.resolve("docs/plan/ENGINE_REARCHITECTURE_PLAN.md")));
        assertTrue(bad.stream().noneMatch(s -> s.contains("../README.md")), bad.toString());
        assertTrue(bad.stream().noneMatch(s -> s.contains("x.md")), "コードの中はリンクとして数えない: " + bad);
    }

    @Test
    void htmlCheckerFindsMissingPagesAndStylesWithoutParsingCodeSamples() {
        List<String> bad = brokenLinks(BENCHMARK, """
                <link rel="stylesheet" href="missing.css" />
                <a href='missing.html#chapter'>section</a>
                <a href="COVERAGE.html#section-5">coverage</a>
                <code>&lt;a href="example.html"&gt;</code>
                """);
        assertEquals(2, bad.size(), bad.toString());
        assertTrue(bad.get(0).contains("missing.css") && bad.get(1).contains("missing.html"));
    }

    /**
     * docs/ の直下の HTML が XML として読める。利用ガイドのサイト（{@code scripts/documentation/docs-site/render.py}）は原稿を XML として読むので、
     * HTML だけの実体参照（{@code &nbsp;} ほか）や閉じていないタグが 1 つでもあると、サイトの全体を生成できない。
     */
    @Test
    void htmlDocsAreReadableAsXmlForTheGuideSite() throws Exception {
        List<Path> docs;
        try (Stream<Path> s = Files.list(ROOT.resolve("docs"))) {
            docs = s.filter(p -> p.toString().endsWith(".html")).sorted().toList();
        }
        assertFalse(docs.isEmpty(), "docs/ に HTML が無い");
        SAXParser parser = SAXParserFactory.newInstance().newSAXParser();
        List<String> bad = new ArrayList<>();
        for (Path doc : docs) {
            try {
                parser.parse(doc.toFile(), new DefaultHandler());
            } catch (SAXParseException e) {
                bad.add(ROOT.relativize(doc) + ":" + e.getLineNumber() + " " + e.getMessage());
            }
        }
        assertTrue(bad.isEmpty(), "XML として読めない文書（&nbsp; は &#160; と書き、タグは閉じる）:\n  " + String.join("\n  ", bad));
    }

    // ---- README のコード例 ----

    private static final Pattern JAVA_BLOCK = Pattern.compile("(?m)^```java[ \\t]*\\R(.*?)^```[ \\t]*$", Pattern.DOTALL);
    private static final Pattern IMPORT_LINE = Pattern.compile("(?m)^\\s*import\\s+[^;]+;\\s*$");
    private static final Pattern PUBLIC_CLASS = Pattern.compile("public\\s+(?:final\\s+)?class\\s+(\\w+)");

    static List<String> javaBlocks(String markdown) {
        List<String> out = new ArrayList<>();
        Matcher m = JAVA_BLOCK.matcher(markdown.replace("\r\n", "\n"));
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** クラス 1 つのソースになった例。断片は、README の文脈にある名前（{@code html}・{@code surface} など）を引数に持つメソッドへ包む。 */
    record Snippet(String className, String source) {}

    static Snippet wrap(String block, int index) {
        Matcher pc = PUBLIC_CLASS.matcher(block);
        if (pc.find()) return new Snippet(pc.group(1), block);
        StringBuilder imports = new StringBuilder();
        Matcher im = IMPORT_LINE.matcher(block);
        while (im.find()) imports.append(im.group().trim()).append('\n');
        String body = IMPORT_LINE.matcher(block).replaceAll("");
        String name = "ReadmeSnippet" + index;
        String src = "import io.github.bulixengine.api.*;\nimport io.github.bulixengine.api.dom.*;\n"
                + imports
                + "class " + name + " {\n"
                // 例が前提にする名前は欄にする（例の中で同じ名前の局所変数を宣言しても、欄なら隠すだけで誤りにならない）
                + "    String html;\n    View surface;\n    io.github.bulixengine.api.dom.Element rootElement;\n    double x, y;\n"
                + "    static void upload(int[] px, int w, int h) {}\n"
                + "    void run() throws Exception {\n"
                + body
                + "\n    }\n}\n";
        return new Snippet(name, src);
    }

    /** コンパイルの誤り（無ければ空）。 */
    static List<String> compileErrors(Snippet snippet) throws IOException {
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        Assumptions.assumeTrue(compiler != null, "JDK のコンパイラが無い（JRE で実行している）");
        Path out = Files.createTempDirectory("readme-snippet");
        try {
            JavaFileObject file = new SimpleJavaFileObject(URI.create("string:///" + snippet.className() + ".java"), JavaFileObject.Kind.SOURCE) {
                @Override
                public CharSequence getCharContent(boolean ignoreEncodingErrors) {
                    return snippet.source();
                }
            };
            DiagnosticCollector<JavaFileObject> diags = new DiagnosticCollector<>();
            List<String> options = List.of("-proc:none", "-d", out.toString(), "-cp", System.getProperty("java.class.path"));
            compiler.getTask(new StringWriter(), null, diags, options, null, List.of(file)).call();
            List<String> errors = new ArrayList<>();
            for (Diagnostic<? extends JavaFileObject> d : diags.getDiagnostics()) {
                if (d.getKind() == Diagnostic.Kind.ERROR) errors.add("行 " + d.getLineNumber() + ": " + d.getMessage(Locale.ROOT));
            }
            return errors;
        } finally {
            try (Stream<Path> s = Files.walk(out)) {
                s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    @Test
    void readmeJavaExamplesCompile() throws IOException {
        List<String> blocks = javaBlocks(Files.readString(CORE_README, StandardCharsets.UTF_8));
        assertTrue(blocks.size() >= 5, "core/README.md の java のコード例が見つからない（数: " + blocks.size() + "）");
        List<String> bad = new ArrayList<>();
        for (int i = 0; i < blocks.size(); i++) {
            Snippet s = wrap(blocks.get(i), i + 1);
            List<String> errors = compileErrors(s);
            if (!errors.isEmpty()) bad.add("コード例 " + (i + 1) + "（" + firstLine(blocks.get(i)) + "）\n      " + String.join("\n      ", errors));
        }
        assertTrue(bad.isEmpty(), "core/README.md のコード例がコンパイルできない（実在する API に直す）:\n  " + String.join("\n  ", bad));
    }

    @Test
    void exampleCheckerRejectsApisThatDoNotExist() throws IOException {
        // 実際に README に載っていた誤り: 存在しないクラスとフック
        String block = "import static io.github.bulixengine.api.ui.React.*;\n\nvar count = useState(0);\n";
        if (!compileErrors(wrap(block, 99)).isEmpty()) return;
        fail("存在しない API を使った例がコンパイルを通った（検査が効いていない）");
    }

    private static String firstLine(String block) {
        for (String line : block.split("\n")) if (!line.isBlank()) return line.trim();
        return "";
    }

    // ---- README の、単体のアプリの組み方 ----

    private static final Pattern PACKAGING_OPTION = Pattern.compile("(?<![\\w-])(?:--[a-z][a-z-]+|-XX:\\w+=|-Xmx)");

    /** README の手順（{@code shell} の例と、版ごとの違いの表）が使う引数。 */
    static Set<String> packagingOptions(String readme) {
        String text = readme.replace("\r\n", "\n");
        int start = text.indexOf("### Ship a desktop app that starts fast"), end = text.indexOf("\n### ", start + 1);
        if (start < 0 || end < 0) return Set.of();
        Set<String> out = new LinkedHashSet<>();
        boolean steps = false;
        for (String line : text.substring(start, end).split("\n")) {
            if (line.startsWith("```")) steps = line.startsWith("```shell");
            else if (steps && !line.startsWith("#") || line.startsWith("|")) PACKAGING_OPTION.matcher(line).results().forEach(m -> out.add(m.group()));
        }
        out.remove("--train"); // 例のアプリ自身の引数
        return out;
    }

    /**
     * 利用者に書いた組み方（BX-407A）は、CI が組んで起動している見本（{@code gradle/packaged-viewer.gradle}）と同じ引数を使う。見本だけを直して手順を
     * 忘れると、書いたとおりに組んだアプリが黙って元の速さで動く。
     */
    @Test
    void readmePackagingStepsUseTheOptionsOfTheSampleBuild() throws IOException {
        Set<String> steps = packagingOptions(Files.readString(CORE_README, StandardCharsets.UTF_8));
        String build = "";
        for (String script : List.of("gradle/packaged-viewer.gradle", "core-desktop/dev.gradle")) {
            build += Files.readString(ROOT.resolve(script), StandardCharsets.UTF_8);
        }
        for (String option : List.of("-XX:AOTCacheOutput=", "-XX:AOTCache=", "-XX:ArchiveClassesAtExit=", "-XX:SharedArchiveFile=", "-Xmx",
                "--generate-cds-archive", "--runtime-image", "--enable-native-access", "--add-modules")) {
            assertTrue(steps.contains(option), "core/README.md の組み方に " + option + " が無い: " + steps);
        }
        for (String option : steps) assertTrue(build.contains("'" + option), "core/README.md の組み方の " + option + " を、見本の組み立てが使っていない");
    }

    // ---- README の性能値 ----

    private static final Pattern MS_VALUE = Pattern.compile("`(\\d+(?:\\.\\d+)?(?:[–-]\\d+(?:\\.\\d+)?)? ms)`");

    static Set<String> msValues(String text) {
        Set<String> out = new LinkedHashSet<>();
        Matcher m = MS_VALUE.matcher(text);
        while (m.find()) out.add(m.group(1));
        return out;
    }

    /** 公開する README（性能値と WPT の合格数を書く文書）。 */
    private static final List<Path> PUBLIC_READMES = List.of(ROOT.resolve("README.md"), CORE_README);

    /** BENCHMARK.html の中で公開してよい値の節の見出し（計画書 §1.8 決定 Z: 今の経路で測った値だけを公開する）。 */
    static final String CURRENT_SECTION = "<h2 id=\"section-1\">公開している性能値（今の経路";

    /** 今の経路の見出しから次の h2 の直前まで。無ければ空。 */
    static String currentPathSection(String bench) {
        int s = bench.indexOf(CURRENT_SECTION);
        if (s < 0) return "";
        int e = bench.indexOf("<h2", s + CURRENT_SECTION.length());
        return bench.substring(s, e < 0 ? bench.length() : e);
    }

    /**
     * README の性能値（{@code `… ms`}）は、BENCHMARK.html の「今の経路」の節にある値だけにする。旧経路の節（記録）にしか無い値を
     * 公開しない（決定 Z。2026-11-30 までは旧経路の 2026-11-17 の値が README に残っていた）。
     */
    @Test
    void readmePerformanceNumbersComeFromTheCurrentPathSection() throws IOException {
        String section = currentPathSection(Files.readString(BENCHMARK, StandardCharsets.UTF_8));
        assertFalse(section.isEmpty(), "BENCHMARK.html に「" + CURRENT_SECTION + "」の節が無い");
        for (Path readme : PUBLIC_READMES) {
            Set<String> values = msValues(Files.readString(readme, StandardCharsets.UTF_8));
            assertTrue(values.size() >= 3, ROOT.relativize(readme) + " の性能値（`… ms`）が見つからない");
            List<String> missing = new ArrayList<>();
            for (String v : values) if (!section.contains("<code>" + v + "</code>")) missing.add(v);
            assertTrue(missing.isEmpty(), ROOT.relativize(readme) + " の性能値が BENCHMARK.html の「今の経路」の節（出所）に無い。"
                    + "測り直したら両方を同じ値にする（旧経路の節の値は公開しない）: " + missing);
        }
    }

    @Test
    void currentPathSectionCheckerIgnoresLegacySections() {
        String bench = "<h2>旧経路</h2><code>9.99 ms</code>" + CURRENT_SECTION
                + "。2026-11-30）</h2><code>1.00 ms</code><h2>次の節</h2><code>2.00 ms</code>";
        String section = currentPathSection(bench);
        assertTrue(section.contains("<code>1.00 ms</code>"));
        assertFalse(section.contains("9.99 ms") || section.contains("2.00 ms"));
        assertTrue(currentPathSection("<h2>別の節</h2><code>1.00 ms</code>").isEmpty());
    }

    // ---- README の WPT の合格数 ----

    private static final Path SMOKE = ROOT.resolve("core/src/test/resources/wpt/smoke/smoke.tsv");
    private static final Pattern SMOKE_COUNT = Pattern.compile("always-on WPT smoke set of \\*\\*([\\d,]+) tests\\*\\*");

    private static List<String> entries(Path file) throws IOException {
        List<String> out = new ArrayList<>();
        for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
            if (!line.isBlank() && !line.startsWith("#")) out.add(line.split("\t")[0].trim());
        }
        return out;
    }

    /**
     * README に書いた常時回す WPT のスモークの組の数が、生成物の一覧（{@code wpt/smoke/smoke.tsv}。{@code WptSmokeSelect}）の行の数と
     * 一致する（BX-324。以前は 300 組の部分集合の合格数を書き、組の一覧〈{@code reftests/manifest.tsv}〉と照らしていた。組は削除した）。
     */
    @Test
    void readmeSmokeCountMatchesTheSmokeList() throws IOException {
        long tests = entries(SMOKE).size();
        for (Path readme : PUBLIC_READMES) {
            String name = ROOT.relativize(readme).toString();
            Matcher m = SMOKE_COUNT.matcher(Files.readString(readme, StandardCharsets.UTF_8));
            assertTrue(m.find(), name + " にスモークの組の数（「always-on WPT smoke set of **N tests**」）が無い");
            assertEquals(tests, Long.parseLong(m.group(1).replace(",", "")), name + ": スモークの組の数");
        }
    }

    private static final Pattern TIER_COUNT = Pattern.compile("WPT tier 1 .*?\\*\\*([\\d,]+) of ([\\d,]+) tests pass \\((\\d+)%\\)\\*\\*");

    /** README に書いた WPT の段 1 の合格数が、生成物の要約（{@code wpt/tiers/summary.tsv}。{@code WptTierRun}）の段 1 の計と一致する（BX-263 ①）。 */
    @Test
    void readmeTierCountsMatchTheTierSummary() throws IOException {
        String[] total = Files.readAllLines(ROOT.resolve("core/src/test/resources/wpt/tiers/summary.tsv"), StandardCharsets.UTF_8).stream()
                .filter(l -> l.startsWith("1\t(計)\t")).findFirst().orElseThrow().split("\t");
        Matcher m = TIER_COUNT.matcher(Files.readString(ROOT.resolve("README.md"), StandardCharsets.UTF_8));
        assertTrue(m.find(), "README.md に WPT の段 1 の合格数（「WPT tier 1 … **N of M tests pass (P%)**」）が無い");
        assertEquals(Integer.parseInt(total[2]), Integer.parseInt(m.group(1).replace(",", "")), "README.md: 段 1 の合格数");
        assertEquals(Integer.parseInt(total[3]), Integer.parseInt(m.group(2).replace(",", "")), "README.md: 段 1 の分母");
        assertEquals(Math.round(100f * Integer.parseInt(total[2]) / Integer.parseInt(total[3])), Integer.parseInt(m.group(3)), "README.md: 段 1 の合格率");
    }

    private static final Path PARSING = ROOT.resolve("core/src/test/resources/wpt/parsing");
    private static final Pattern PARSING_COUNT = Pattern.compile("([\\d,]+) of ([\\d,]+) cases extracted from WPT's `css/\\*/parsing/`");

    /** README に書いた構文と算出値のテスト（BX-214C）の合格数が、{@code WptParsingRatchetTest} の一覧と表の実数と一致する。 */
    @Test
    void readmeParsingCountsMatchTheRatchetList() throws IOException {
        long passing = entries(PARSING.resolve("parsing-passing.txt")).size();
        long cases = entries(PARSING.resolve("cases.tsv")).size();
        for (Path readme : PUBLIC_READMES) {
            Matcher m = PARSING_COUNT.matcher(Files.readString(readme, StandardCharsets.UTF_8));
            String name = ROOT.relativize(readme).toString();
            assertTrue(m.find(), name + " に構文テストの合格数（「N of M cases extracted from WPT's `css/*/parsing/`」）が無い");
            assertEquals(passing, Long.parseLong(m.group(1).replace(",", "")), name + ": 合格数");
            assertEquals(cases, Long.parseLong(m.group(2).replace(",", "")), name + ": 件数");
        }
    }
}
