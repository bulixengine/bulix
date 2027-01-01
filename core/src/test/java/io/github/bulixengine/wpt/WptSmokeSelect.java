package io.github.bulixengine.wpt;

import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.wpt.WptReftestRatchetTest.Verdict;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * BX-324: 常時回す WPT のスモークの組（{@link WptSmokeTest}）を、WPT の段の分母と合格の一覧から選び、テストと依存するファイルを
 * {@code core/src/test/resources/wpt/smoke/tree} へ複製する道具。手で走らせる:
 * <pre>
 *   ./gradlew :core:wptSmokeSelect -Pwpt.root=&lt;WPT の木&gt;
 * </pre>
 * 選び方（決定的）: 段 1・段 2 の仕様ごとに、真合格の一覧（{@link WptTierLists#PASSING}）の行のうち {@code @font-face} を使わないもの
 * （書体の登録はプロセスに 1 つの状態）を、名前の SHA-256 の順に並べて仕様の合格の 1 割（5 本以上 80 本以下）と、落ちずに描けた
 * crashtest を 2 本まで取る。OS の書体に依らない資源（{@link WptTierRun.Resources#fixed}: 木の Ahem と CSSTest の書体だけ）で
 * 合格するものだけを残し（OS の書体でしか合わない行は飛ばして次の行へ）、複製した木でもう一度判定して合格するものだけを一覧にする。
 * 一覧 {@code smoke.tsv} は生成物（手で直さない。直した不具合で偶然の合格が外れたら、選び直す）。
 */
public final class WptSmokeSelect {
    private WptSmokeSelect() {}

    private static final Pattern ATTR = Pattern.compile("(?i)\\s(?:src|href|xlink:href|poster|data)\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");
    private static final Pattern URL = Pattern.compile("(?i)url\\(\\s*(?:\"([^\"]*)\"|'([^']*)'|([^)\\s]*))\\s*\\)");
    private static final Pattern IMPORT = Pattern.compile("(?i)@import\\s+(?:\"([^\"]*)\"|'([^']*)')");
    /** 木に必ず置くファイル（書体と使用許諾）。 */
    static final List<String> ALWAYS = List.of("LICENSE.md", "fonts/Ahem.ttf", "fonts/CSSTest/csstest-basic-regular.ttf", "fonts/CSSTest/LICENSE");

    public static void main(String[] args) throws Exception {
        String r = System.getProperty("wpt.root");
        if (r == null || r.isBlank()) throw new IllegalArgumentException("-Dwpt.root=<WPT の木> を渡す");
        Path root = Path.of(r).toAbsolutePath().normalize();
        List<WptTierRun.Row> rows = WptTierRun.denominator();
        Set<String> statics = WptReftestRatchetTest.readList(WptTierLists.PASSING);
        Set<String> crashes = WptReftestRatchetTest.readList(WptTierLists.PASSING_CRASH);
        Set<String> unstable = WptReftestRatchetTest.readList(WptTierRun.UNSTABLE);
        Map<String, List<WptTierRun.Row>> bySpec = new TreeMap<>();
        Map<String, List<WptTierRun.Row>> crashBySpec = new TreeMap<>();
        for (WptTierRun.Row row : rows) {
            if (row.flags().contains("f") || unstable.contains(row.test())) continue;
            if (row.pass() == WptTierRun.Pass.STATIC && statics.contains(row.test())) bySpec.computeIfAbsent(row.spec(), k -> new ArrayList<>()).add(row);
            if (row.pass() == WptTierRun.Pass.CRASH && crashes.contains(row.test())) crashBySpec.computeIfAbsent(row.spec(), k -> new ArrayList<>()).add(row);
        }
        EngineContext ctx = new EngineContext();
        List<WptTierRun.Row> chosen = EngineContext.callWith(ctx, () -> {
            WptTierRun.Resources res = WptTierRun.Resources.fixed(root, ctx);
            List<WptTierRun.Row> out = new ArrayList<>();
            for (var e : bySpec.entrySet()) {
                int n = e.getValue().size();
                out.addAll(pick(res, e.getValue(), Math.min(n, Math.max(5, Math.min(80, Math.round(n * 0.1f))))));
            }
            for (var e : crashBySpec.entrySet()) out.addAll(pick(res, e.getValue(), Math.min(2, e.getValue().size())));
            return out;
        });
        Path tree = WptSmokeTest.TREE;
        deleteTree(tree);
        Set<String> files = new TreeSet<>(ALWAYS);
        for (WptTierRun.Row row : chosen) collect(root, row.test().replaceAll("[?#].*$", ""), files);
        long bytes = 0;
        for (String f : files) {
            Path from = root.resolve(f), to = tree.resolve(f);
            if (!Files.isRegularFile(from)) continue;
            Files.createDirectories(to.getParent());
            Files.copy(from, to);
            bytes += Files.size(from);
        }
        // 複製した木でもう一度判定する（依存の取りこぼしで結果が変わる行を残さない）
        EngineContext again = new EngineContext();
        List<String> lines = EngineContext.callWith(again, () -> {
            WptTierRun.Resources res = WptTierRun.Resources.fixed(tree, again);
            List<String> out = new ArrayList<>();
            for (WptTierRun.Row row : chosen) {
                Verdict v = WptTierRun.judge(res, WptSmokeTest.kindOf(row), row.test());
                if (v == Verdict.PASS) out.add(WptSmokeTest.kindOf(row) + "\t" + row.test());
                else System.out.println("WPT-SMOKE 複製した木で " + v + "（外す）: " + row.test());
            }
            return out;
        });
        List<String> head = new ArrayList<>(List.of(
                "# 生成物（WptSmokeSelect。手で直さない）。WPT " + version() + " の段の分母から選んだ、常時回すスモークの組（WptSmokeTest）。",
                "# 種類\tテスト（tree/ の下。WPT のライセンスは BSD 3-Clause〈tree/LICENSE.md〉、書体は tree/fonts/CSSTest/LICENSE）"));
        head.addAll(lines);
        Files.write(WptSmokeTest.LIST, head, StandardCharsets.UTF_8);
        System.out.println("WPT-SMOKE " + lines.size() + " 本・" + files.size() + " ファイル・" + bytes / 1024 + " KiB → " + tree.toAbsolutePath());
    }

    /** {@code rows} を名前の SHA-256 の順に並べ、固定の資源で合格するものを {@code quota} 本まで取る。 */
    private static List<WptTierRun.Row> pick(WptTierRun.Resources res, List<WptTierRun.Row> rows, int quota) {
        List<WptTierRun.Row> sorted = new ArrayList<>(rows);
        sorted.sort(Comparator.comparing(row -> sha(row.test())));
        List<WptTierRun.Row> out = new ArrayList<>();
        for (WptTierRun.Row row : sorted) {
            if (out.size() >= quota) break;
            Verdict v;
            try {
                v = WptTierRun.judge(res, WptSmokeTest.kindOf(row), row.test());
            } catch (Throwable e) {
                v = Verdict.ERROR;
            }
            if (v == Verdict.PASS) out.add(row);
        }
        return out;
    }

    private static String sha(String s) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** 文書 {@code rel} と、それが参照するファイル（参照の文書・スタイルシート・画像・書体。文書と CSS の中は続けてたどる）。 */
    static void collect(Path root, String rel, Set<String> out) throws IOException {
        if (!out.add(rel)) return;
        Path p = root.resolve(rel);
        if (!Files.isRegularFile(p) || !isText(rel)) return;
        String src = new String(Files.readAllBytes(p), StandardCharsets.ISO_8859_1); // 参照の URL は ASCII（UTF-8 でない文書もある）
        Set<String> refs = new LinkedHashSet<>();
        for (Pattern pat : List.of(ATTR, URL, IMPORT)) {
            Matcher m = pat.matcher(src);
            while (m.find()) {
                for (int g = 1; g <= m.groupCount(); g++) if (m.group(g) != null) { refs.add(m.group(g)); break; }
            }
        }
        for (String ref : refs) {
            String target = WptTreeDocument.resolve("/" + rel, ref.replace("&amp;", "&"));
            if (target == null) continue;
            target = target.replaceAll("[?#].*$", "");
            Path t = root.resolve(target).normalize();
            if (t.startsWith(root) && Files.isRegularFile(t) && Files.size(t) < 2_000_000) collect(root, target, out);
        }
    }

    private static boolean isText(String rel) {
        String l = rel.toLowerCase(java.util.Locale.ROOT);
        return l.endsWith(".html") || l.endsWith(".htm") || l.endsWith(".xht") || l.endsWith(".xhtml") || l.endsWith(".svg")
                || l.endsWith(".xml") || l.endsWith(".css");
    }

    private static String version() throws IOException {
        String head = Files.readAllLines(WptTierRun.DENOMINATOR, StandardCharsets.UTF_8).get(0);
        Matcher m = Pattern.compile("WPT ([0-9a-f]{40})").matcher(head);
        return m.find() ? m.group(1) : "?";
    }

    private static void deleteTree(Path dir) throws IOException {
        if (!Files.exists(dir)) return;
        try (var s = Files.walk(dir)) {
            for (Path p : s.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
}
