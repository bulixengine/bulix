import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BX-263 ①: WPT の段 1・段 2（{@code core/src/test/resources/wpt/tiers/tiers.txt}）のうち、同じ版で Chrome と Firefox がどちらも
 * 合格するテストを分母の表 {@code denominator.tsv} に書く（wpt.fyi の結果の要約から）。
 *
 * <p>実行（リポジトリ直下から。版は wpt.fyi で Chrome と Firefox の stable がそろう版を選ぶ）:</p>
 * <pre>
 *   REV=76f161bdd16e4272010661f29d3e6bb97113e304
 *   git init &lt;wpt&gt; &amp;&amp; git -C &lt;wpt&gt; remote add origin https://github.com/web-platform-tests/wpt.git
 *   git -C &lt;wpt&gt; fetch --depth 1 --filter=blob:none origin $REV
 *   git -C &lt;wpt&gt; sparse-checkout set --no-cone '/css/*' '/fonts/' '/images/' '/LICENSE.md' &amp;&amp; git -C &lt;wpt&gt; checkout FETCH_HEAD
 *   curl -o chrome.json  "$(wpt.fyi の /api/runs?sha=$REV&amp;product=chrome&amp;label=master&amp;label=stable の results_url)"
 *   curl -o firefox.json "$(同じく product=firefox)"
 *   java scripts/web-platform-tests/SelectWptTiers.java &lt;wpt&gt; chrome.json firefox.json core/src/test/resources/wpt/tiers
 * </pre>
 *
 * <p>生成物（手で直さない。{@code WptTierRun} が読む）: {@code denominator.tsv} は 1 行 1 本で
 * {@code 段 \t 仕様 \t 種類 \t テスト \t 小テストの数 \t 印}。種類は</p>
 * <ul>
 *   <li>{@code reftest}: {@code rel=match}・{@code mismatch} の参照を持つ（参照画像の比較）</li>
 *   <li>{@code crashtest}: {@code crashtests/} の下か名前が {@code -crash} を含む（落ちず止まらずに描ければ合格）</li>
 *   <li>{@code parsing}: {@code parsing/} の下の testharness（構文と算出値。{@code ExtractWptParsing} が抜き出す）</li>
 *   <li>{@code layout}: {@code check-layout-th.js} を使う testharness（要素の属性の期待値と幾何を比べる）</li>
 *   <li>{@code script}: ほかの testharness（JS が要る。エンジンに JS は無いので走らせない）</li>
 * </ul>
 * 印は {@code s}（{@code <script>} を持つ）・{@code a}（Ahem）・{@code f}（{@code @font-face}）・{@code i}（画像・{@code url()}）・
 * {@code x}（XHTML・SVG の文書）の並び（無ければ {@code -}）。合格は wpt.fyi の要約で、reftest と crashtest は状態が {@code PASS}、
 * testharness は状態が {@code OK} で小テストが全て合格。WPT のライセンスは BSD 3-Clause。
 */
public final class SelectWptTiers {
    private SelectWptTiers() {}

    private static final Pattern ENTRY = Pattern.compile("\"(/[^\"]+)\":\\s*\\{\\s*\"s\":\\s*\"(\\w)\",\\s*\"c\":\\s*\\[(\\d+),\\s*(\\d+)\\]\\s*\\}");
    private static final Pattern REF = Pattern.compile("(?i)<(?:\\w+:)?link\\b[^>]*\\brel\\s*=\\s*[\"']?(?:match|mismatch)\\b");

    record Result(char status, int passed, int total) {
        boolean ok() {
            return status == 'P' || (status == 'O' && passed == total);
        }
    }

    public static void main(String[] args) throws IOException {
        Path wpt = Path.of(args[0]);
        Map<String, Result> chrome = results(Path.of(args[1])), firefox = results(Path.of(args[2]));
        Path out = Path.of(args[3]);
        Map<String, String> tiers = new HashMap<>();
        List<String> excluded = new ArrayList<>();
        for (String line : Files.readAllLines(out.resolve("tiers.txt"), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\t");
            if (p[0].equals("-")) excluded.add(p[1]);
            else tiers.put(p[1], p[0]);
        }
        String revision = Files.readString(wpt.resolve(".git/HEAD")).strip();
        List<String> rows = new ArrayList<>();
        Map<String, int[]> tally = new TreeMap<>();
        List<String> missing = new ArrayList<>();
        for (var e : new TreeMap<>(chrome).entrySet()) {
            String test = e.getKey();
            String[] seg = test.split("/");
            if (seg.length < 4 || !seg[1].equals("css")) continue;
            String tier = tiers.get(seg[2]);
            if (tier == null || excluded.stream().anyMatch(test::contains)) continue;
            Result f = firefox.get(test);
            if (!e.getValue().ok() || f == null || !f.ok()) continue;
            String file = test.contains("?") ? test.substring(0, test.indexOf('?')) : test;
            if (file.contains("#")) file = file.substring(0, file.indexOf('#'));
            Path p = wpt.resolve(file.substring(1));
            if (!Files.isRegularFile(p)) {
                // .any.js・.window.js から作られる testharness（文書の実体が無い）は JS のテスト
                if (file.matches(".*\\.(any|window|worker|sharedworker|serviceworker)(\\.worker)?\\.html")) {
                    rows.add(tier + "\t" + seg[2] + "\tscript\t" + test.substring(1) + "\t" + e.getValue().total + "\ts");
                    tally.computeIfAbsent(tier + " script", k -> new int[1])[0]++;
                } else {
                    missing.add(test);
                }
                continue;
            }
            String src = Files.readString(p, StandardCharsets.UTF_8);
            String kind = kind(test, src);
            rows.add(tier + "\t" + seg[2] + "\t" + kind + "\t" + test.substring(1) + "\t" + e.getValue().total + "\t" + flags(file, src));
            tally.computeIfAbsent(tier + " " + kind, k -> new int[1])[0]++;
        }
        List<String> head = List.of(
                "# 生成物（scripts/web-platform-tests/SelectWptTiers.java。手で直さない）。WPT " + revision + "。Chrome と Firefox がどちらも合格するテスト",
                "# 段\t仕様\t種類\tテスト\t小テストの数\t印");
        List<String> all = new ArrayList<>(head);
        all.addAll(rows);
        Files.write(out.resolve("denominator.tsv"), all, StandardCharsets.UTF_8);
        tally.forEach((k, v) -> System.out.println(k + " " + v[0]));
        System.out.println("計 " + rows.size() + " 本（木に無い " + missing.size() + "）");
    }

    static Map<String, Result> results(Path json) throws IOException {
        Map<String, Result> out = new HashMap<>();
        Matcher m = ENTRY.matcher(Files.readString(json, StandardCharsets.UTF_8));
        while (m.find()) {
            out.put(m.group(1), new Result(m.group(2).charAt(0), Integer.parseInt(m.group(3)), Integer.parseInt(m.group(4))));
        }
        return out;
    }

    static String kind(String test, String src) {
        String name = test.substring(test.lastIndexOf('/') + 1);
        if (test.contains("/crashtests/") || name.contains("-crash")) return "crashtest";
        if (REF.matcher(src).find()) return "reftest";
        if (src.contains("check-layout-th.js")) return "layout";
        if (test.contains("/parsing/")) return "parsing";
        return "script";
    }

    static String flags(String file, String src) {
        String lower = src.toLowerCase(Locale.ROOT);
        StringBuilder sb = new StringBuilder();
        if (lower.contains("<script")) sb.append('s');
        if (lower.contains("ahem")) sb.append('a');
        if (lower.contains("@font-face")) sb.append('f');
        if (lower.contains("url(") || lower.contains("<img") || lower.contains("<image") || lower.contains("<link") && lower.contains("stylesheet")) sb.append('i');
        if (file.endsWith(".xht") || file.endsWith(".xhtml") || file.endsWith(".svg") || file.endsWith(".xml")) sb.append('x');
        return sb.isEmpty() ? "-" : sb.toString();
    }
}
