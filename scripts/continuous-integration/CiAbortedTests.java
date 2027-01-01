import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * GPU・画面の試験が、緑のまま中断していないかを見る（計画書 BX-372）。GPU の試験は装置が無ければ自分で中断するので、CI の環境が壊れても
 * 失敗は 0 のまま何も見なくなる（以前は GL の 228 件中 216 件が毎回そうなっていた）。モジュールごとに、実際に走った数の下限と、GPU・画面が
 * 無いために中断した数の上限を表 {@code scripts/continuous-integration/ci-aborted-tests.txt} に固定し、外れたら終了コード 1 で落とす。
 *
 * <p>数えるのは中断の理由が GPU・画面のものだけ（{@link #DEVICE}）。書体が無い・OS が違うなどの中断と {@code @Disabled} は数えない。
 * クラスの準備（{@code @BeforeAll}）で中断したクラスは 1 件に数えられるので、上限と下限の両方を見る。
 *
 * <p>使い方: {@code java scripts/continuous-integration/CiAbortedTests.java <環境> <モジュール>... [--root=ディレクトリ] [--table=表]}。
 * {@code --report} なら数を出すだけで合否を決めない（表に無い環境を初めて測るとき）。
 */
public class CiAbortedTests {
    static final Pattern DEVICE = Pattern.compile("GL|GPU|Vulkan|Wayland|画面が無い|ディスプレイ");

    record Limit(int minRun, int maxAborted) {}

    public static void main(String[] args) throws Exception {
        Path root = Path.of("."), table = null;
        boolean report = false;
        List<String> names = new ArrayList<>();
        for (String a : args) {
            if (a.startsWith("--root=")) root = Path.of(a.substring(7));
            else if (a.startsWith("--table=")) table = Path.of(a.substring(8));
            else if (a.equals("--report")) report = true;
            else names.add(a);
        }
        if (names.size() < 2) throw new IllegalArgumentException("使い方: CiAbortedTests <環境> <モジュール>...");
        String env = names.remove(0);
        Map<String, Limit> limits = report ? Map.of() : read(table != null ? table : root.resolve("scripts/continuous-integration/ci-aborted-tests.txt"));
        List<String> bad = new ArrayList<>();
        StringBuilder rows = new StringBuilder();
        for (String module : names) {
            int run = 0, aborted = 0;
            Map<String, Integer> why = new TreeMap<>();
            for (Path xml : results(root.resolve(module).resolve("build/test-results/test"))) {
                NodeList cases = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xml.toFile()).getElementsByTagName("testcase");
                for (int i = 0; i < cases.getLength(); i++) {
                    NodeList skipped = ((Element) cases.item(i)).getElementsByTagName("skipped");
                    if (skipped.getLength() == 0) {
                        run++;
                        continue;
                    }
                    Element s = (Element) skipped.item(0);
                    String reason = (s.hasAttribute("message") ? s.getAttribute("message") : s.getTextContent()).strip().lines().findFirst().orElse("");
                    reason = reason.replaceFirst("^[\\w.]+TestAbortedException: ", "");
                    if (!DEVICE.matcher(reason).find()) continue;
                    aborted++;
                    why.merge(reason.substring(0, Math.min(160, reason.length())), 1, Integer::sum);
                }
            }
            String line = env + " " + module + ": 実行 " + run + "・GPU か画面が無くて中断 " + aborted;
            System.out.println(line);
            why.forEach((r, n) -> System.out.println("    " + n + " 件: " + r));
            rows.append("| ").append(env).append(" | ").append(module).append(" | ").append(run).append(" | ").append(aborted).append(" |\n");
            if (report) continue;
            Limit limit = limits.get(env + " " + module);
            if (limit == null) bad.add(line + "（表に行が無い）");
            else if (run < limit.minRun()) bad.add(line + "（実行の下限 " + limit.minRun() + " を下回った）");
            else if (aborted > limit.maxAborted()) bad.add(line + "（中断の上限 " + limit.maxAborted() + " を超えた）");
        }
        String summary = System.getenv("GITHUB_STEP_SUMMARY");
        if (summary != null && !summary.isEmpty()) {
            Files.writeString(Path.of(summary), "### GPU・画面の試験\n\n| 環境 | モジュール | 実行 | 中断 |\n|---|---|---|---|\n" + rows + "\n",
                    StandardCharsets.UTF_8, java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        }
        for (String b : bad) System.out.println((System.getenv("GITHUB_ACTIONS") != null ? "::error title=GPU tests did not run::" : "  不合格 ") + b);
        if (!bad.isEmpty()) System.exit(1);
    }

    static Map<String, Limit> read(Path table) throws IOException {
        Map<String, Limit> out = new TreeMap<>();
        for (String line : Files.readAllLines(table, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] c = line.split("\\|");
            out.put(c[0].strip() + " " + c[1].strip(), new Limit(Integer.parseInt(c[2].strip()), Integer.parseInt(c[3].strip())));
        }
        return out;
    }

    static List<Path> results(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of(); // 走っていなければ実行 0 で下限に掛かる
        try (Stream<Path> s = Files.list(dir)) {
            return s.filter(p -> p.toString().endsWith(".xml")).sorted().toList();
        }
    }
}
