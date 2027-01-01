import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * JUnit の結果 XML（各モジュールの {@code build/test-results/<タスク>/*.xml}）から、失敗したテストを集めて出力する。
 * 依存 0 の方針（機能の候補 §5 の「依存は配布物に入れない」）で、以前の {@code ci-summarize-tests.py} を JDK だけで動く形に書き直した。
 *
 * <p>CI では GitHub のエラー注釈（{@code ::error}）と、ジョブのサマリー（{@code $GITHUB_STEP_SUMMARY}）へ書く。注釈はログを
 * 取得する権限が無くても API（check-runs/&lt;id&gt;/annotations）から読めるので、失敗の原因を後から調べやすい。ローカル（{@code --plain}）
 * では標準出力へ並べるだけ。
 *
 * <p>使い方: {@code java scripts/continuous-integration/CiSummarizeTests.java [--plain] [ルートディレクトリ]}
 */
public class CiSummarizeTests {
    /** GitHub は 1 ステップあたり 10 件までしか表示しないが、API には残る。多すぎる出力は切る。 */
    static final int MAX_ANNOTATIONS = 40;

    record Failure(String cls, String name, String msg) {
        String simpleClass() { return cls.substring(cls.lastIndexOf('.') + 1); }
    }

    public static void main(String[] args) throws Exception {
        boolean plain = List.of(args).contains("--plain");
        Path root = Path.of(Stream.of(args).filter(a -> !a.startsWith("--")).findFirst().orElse("."));
        List<Failure> failures = new ArrayList<>();
        int[] totals = new int[3]; // tests, failed, skipped
        for (Path xml : results(root)) collect(xml, failures, totals);
        String line = "tests=" + totals[0] + " failed=" + totals[1] + " skipped=" + totals[2];
        if (plain) {
            System.out.println(line);
            for (Failure f : failures) System.out.println("  FAILED " + f.simpleClass() + " > " + f.name() + "\n         " + f.msg());
            return;
        }
        for (Failure f : failures.subList(0, Math.min(MAX_ANNOTATIONS, failures.size()))) {
            String text = (f.cls() + " > " + f.name() + ": " + f.msg()).replace("%", "%25").replace("\r", "").replace("\n", "%0A");
            System.out.println("::error title=Test failed::" + text);
        }
        String summary = System.getenv("GITHUB_STEP_SUMMARY");
        if (summary != null && !summary.isEmpty()) {
            StringBuilder sb = new StringBuilder("### Test results\n\n" + line + "\n\n");
            if (!failures.isEmpty()) {
                sb.append("| class | test | message |\n|---|---|---|\n");
                for (Failure f : failures) sb.append("| ").append(f.simpleClass()).append(" | ").append(f.name()).append(" | ")
                        .append(f.msg().replace('|', '/')).append(" |\n");
            }
            Files.writeString(Path.of(summary), sb, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        }
        System.out.println(line);
    }

    /** {@code **}{@code /build/test-results/*}{@code /*.xml} を名前の順に。 */
    static List<Path> results(Path root) throws IOException {
        try (Stream<Path> s = Files.walk(root)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".xml") && p.getParent() != null && p.getParent().getParent() != null
                            && p.getParent().getParent().getFileName().toString().equals("test-results")
                            && p.getParent().getParent().getParent() != null
                            && p.getParent().getParent().getParent().getFileName().toString().equals("build"))
                    .sorted().toList();
        }
    }

    static void collect(Path xml, List<Failure> failures, int[] totals) {
        Element suite;
        try {
            suite = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.toFile()).getDocumentElement();
        } catch (Exception e) {
            return; // 書きかけ・壊れた XML は飛ばす
        }
        NodeList cases = suite.getElementsByTagName("testcase");
        for (int i = 0; i < cases.getLength(); i++) {
            Element c = (Element) cases.item(i);
            totals[0]++;
            if (c.getElementsByTagName("skipped").getLength() > 0) totals[2]++;
            NodeList bad = c.getElementsByTagName("failure");
            if (bad.getLength() == 0) bad = c.getElementsByTagName("error");
            if (bad.getLength() == 0) continue;
            totals[1]++;
            Element b = (Element) bad.item(0);
            String msg = b.hasAttribute("message") ? b.getAttribute("message") : b.getTextContent();
            msg = msg == null ? "" : msg.strip().replace("\n", " ");
            failures.add(new Failure(c.hasAttribute("classname") ? c.getAttribute("classname") : "?",
                    c.hasAttribute("name") ? c.getAttribute("name") : "?", msg.substring(0, Math.min(400, msg.length()))));
        }
    }
}
