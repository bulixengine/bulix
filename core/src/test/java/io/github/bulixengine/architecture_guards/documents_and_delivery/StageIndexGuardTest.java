package io.github.bulixengine.architecture_guards.documents_and_delivery;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 段の番号（{@code docs/plan/stages/README.md} の一覧）の番人。計画書 §5 の 9・10。
 * ①番号は {@code BX-001} から抜けも重なりも無く（機能の候補の番号の控えを合わせて数える）、小段の英字は A から続く。一覧は計画に入れた段だけ ②一覧の全ての段に、同じ名前の変更の記録があり、7 つの項目がそろう
 * 一覧と記録の状態が同じ
 * ③文書・コード・台帳が指す番号は、全て一覧にある ④振り直していた頃の形の番号（{@code M6a-11} など）を新しく書かない。
 * ⑤機能の候補（{@code ENGINE_FEATURE_PLAN.md}）は番号を持たない
 * ⑥{@code docs/plan/archive} のファイルの名前は、通し番号・中身・しまった日の 1 つの形。
 */
class StageIndexGuardTest {

    private static final Path STAGES = RegressionCatalogTest.root().resolve("docs/plan/stages");
    private static final Pattern ROW = Pattern.compile("^\\| \\[(BX-(\\d{3})([A-Z]?))]\\((BX-\\d{3}-\\d{3}\\.md)#(bx-\\d{3}[a-z]?)\\) \\| ([^|]+) \\| ([^|]*) \\| ([^|]+) \\| ([^|]+) \\| ([^|]*) \\|$");
    private static final Pattern NUMBER = Pattern.compile("(?<![A-Za-z0-9-])BX-\\d+[A-Za-z]*");
    private static final Pattern OLD = Pattern.compile("(?<![A-Za-z0-9_#./§-])M\\d[a-z]?-\\d+[A-Za-z]?(?![A-Za-z0-9_])");
    private static final Pattern RECORD = Pattern.compile("^## (BX-\\d{3}[A-Z]?) (.+)$");
    private static final List<String> ITEMS = List.of("範囲", "期間", "状態", "問題", "変更", "採らなかった案", "トレードオフ", "結果", "根拠", "コミット");
    private static final List<String> OPTIONAL = List.of("前の名前", "追記");
    private static final Pattern RESERVED = Pattern.compile("^\\| \\[(BX-\\d{3}[A-Z]?)]\\(#bx-\\d{3}[a-z]?\\) \\| .+ \\|$");
    private static final List<String> TEXT = List.of(".java", ".md", ".html", ".txt", ".tsv", ".gradle", ".properties", ".yml", ".sh", ".ps1", ".py", ".js", ".mjs", ".css");

    private static final List<String> STATES = List.of("完了", "途中", "未着手", "見送り", "取り下げ", "別の段へ移した");
    private static final Pattern ARCHIVE = Pattern.compile("^(\\d{2})_[a-z0-9]+(?:_[a-z0-9]+)*_\\d{4}-\\d{2}-\\d{2}\\.(md|txt)$");

    record Stage(String number, String file, String name, String scope, String state) { }

    static Map<String, Stage> index() throws IOException {
        Map<String, Stage> out = new LinkedHashMap<>();
        for (String l : Files.readAllLines(STAGES.resolve("README.md"), StandardCharsets.UTF_8)) {
            Matcher m = ROW.matcher(l);
            if (!m.matches()) continue;
            Stage s = new Stage(m.group(1), m.group(4), m.group(6).trim(), m.group(7).trim(), m.group(8).trim());
            assertEquals(s.number().toLowerCase(java.util.Locale.ROOT), m.group(5), "記録へのリンク: " + s.number());
            assertTrue(STATES.contains(s.state()), s.number() + ": 状態は " + STATES + " のどれか: " + s.state());
            assertEquals(null, out.put(s.number(), s), "番号が重なっている: " + s.number());
        }
        assertTrue(out.size() > 580, "一覧が読めていない: " + out.size());
        return out;
    }

    /** 一覧と、機能の候補の番号の控え（{@code reserved-numbers.md}）を合わせた、使ってある番号。 */
    static Set<String> used(Map<String, Stage> stages) throws IOException {
        Set<String> out = new TreeSet<>(stages.keySet());
        for (String l : Files.readAllLines(STAGES.resolve("reserved-numbers.md"), StandardCharsets.UTF_8)) {
            Matcher m = RESERVED.matcher(l);
            if (m.matches()) assertTrue(out.add(m.group(1)), "一覧と控えの両方にある番号: " + m.group(1));
        }
        return out;
    }

    @Test
    void numbersAreConsecutiveAndLettersStartFromA() throws IOException {
        Map<String, Stage> stages = index();
        Set<String> used = used(stages);
        int last = 0;
        Map<String, Character> letters = new LinkedHashMap<>();
        List<String> bad = new ArrayList<>();
        for (String number : used) {
            String base = number.substring(0, 6);
            if (number.length() == 6) {
                int n = Integer.parseInt(base.substring(3));
                if (n != last + 1) bad.add(number + ": 前の番号は " + last);
                last = n;
            } else {
                char c = number.charAt(6), want = (char) (letters.getOrDefault(base, (char) ('A' - 1)) + 1);
                if (c != want || !used.contains(base)) bad.add(number + ": 小段は A から続け、元の番号を持つ");
                letters.put(base, c);
            }
        }
        for (Stage s : stages.values()) {
            String scope = s.scope().split(" ")[0];
            if (!scope.isEmpty() && !scope.equals("—") && !stages.containsKey(scope)) bad.add(s.number() + ": 範囲 " + scope + " が一覧に無い");
        }
        assertTrue(bad.isEmpty(), "段の番号（計画書 §5 の 9。振り直さず、末尾に足す）:\n  " + String.join("\n  ", bad));
    }

    @Test
    void everyStageHasACompleteRecordWithTheSameName() throws IOException {
        Map<String, Stage> stages = index();
        Map<String, List<String>> records = new LinkedHashMap<>();
        List<String> bad = new ArrayList<>();
        try (Stream<Path> files = Files.list(STAGES)) {
            for (Path p : files.filter(f -> f.getFileName().toString().startsWith("BX-")).sorted().toList()) {
                List<String> items = null;
                Stage now = null;
                for (String l : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                    Matcher m = RECORD.matcher(l);
                    if (m.matches()) {
                        items = new ArrayList<>();
                        if (records.put(m.group(1), items) != null) bad.add(m.group(1) + ": 記録が 2 つある");
                        Stage s = stages.get(m.group(1));
                        now = s;
                        if (s == null || !s.name().equals(m.group(2)) || !s.file().equals(p.getFileName().toString())) bad.add(m.group(1) + ": 記録の名前か場所が一覧と違う: " + m.group(2));
                    } else if (items != null && l.startsWith("- **")) {
                        items.add(l.substring(4, l.indexOf("**", 4)));
                        if (now != null && l.startsWith("- **状態**: ") && !l.startsWith(now.state(), "- **状態**: ".length())) bad.add(now.number() + ": 一覧の状態（" + now.state() + "）と記録の状態が違う");
                    }
                }
            }
        }
        for (String n : stages.keySet()) {
            if (!records.containsKey(n)) bad.add(n + ": 変更の記録が無い");
            else if (!records.get(n).stream().filter(i -> !OPTIONAL.contains(i)).toList().equals(ITEMS)) bad.add(n + ": 項目が違う: " + records.get(n));
        }
        assertTrue(bad.isEmpty(), "段の変更の記録（計画書 §5 の 10）:\n  " + String.join("\n  ", bad));
    }

    @Test
    void referencesPointAtListedStagesAndTheOldFormStaysGone() throws IOException {
        Set<String> used = used(index());
        List<String> bad = new ArrayList<>();
        Path root = RegressionCatalogTest.root();
        List<Path> files = new ArrayList<>();
        try (Stream<Path> top = Files.list(root)) {
            for (Path p : top.sorted().toList()) {
                String n = p.getFileName().toString();
                if (Files.isRegularFile(p)) files.add(p);
                else if (n.equals("docs") || n.equals("scripts") || n.equals("samples") || n.equals("core") || n.startsWith("core-")) {
                    try (Stream<Path> s = Files.walk(p)) { s.filter(Files::isRegularFile).forEach(files::add); }
                }
            }
        }
        for (Path p : files) {
            String rel = root.relativize(p).toString().replace('\\', '/');
            if (rel.contains("/build/") || rel.contains("/resources/wpt/") || rel.startsWith("docs/report/") || rel.startsWith("docs/plan/stages/README") || rel.endsWith("StageIndexGuardTest.java")
                    || TEXT.stream().noneMatch(rel::endsWith)) continue;
            String text = Files.readString(p, StandardCharsets.UTF_8);
            if (!text.contains("BX-") && !OLD.matcher(text).find()) continue;
            String[] lines = text.split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                Matcher m = NUMBER.matcher(lines[i]);
                while (m.find()) if (!used.contains(m.group())) bad.add(rel + ":" + (i + 1) + ": 一覧に無い番号 " + m.group());
                Matcher o = OLD.matcher(lines[i]);
                while (o.find()) bad.add(rel + ":" + (i + 1) + ": 旧い形の番号 " + o.group());
            }
        }
        assertTrue(bad.isEmpty(), "段を指す番号（docs/plan/stages/README.md の一覧から引く）:\n  " + String.join("\n  ", bad));
    }

    /** 一覧には、行うと決めて計画に入れた段だけを置く（決めていない機能は、番号なしで機能の候補に置く）。 */
    @Test
    void openStagesAreInThePlan() throws IOException {
        String plan = Files.readString(STAGES.resolveSibling("ENGINE_REARCHITECTURE_PLAN.md"), StandardCharsets.UTF_8);
        List<String> bad = index().values().stream().filter(s -> s.state().equals("未着手"))
                .filter(s -> !Pattern.compile(s.number() + "(?![0-9A-Z])").matcher(plan).find()).map(s -> s.number() + " " + s.name()).toList();
        assertTrue(bad.isEmpty(), "計画書に無い「未着手」の段（決めていない物は ENGINE_FEATURE_PLAN.md へ）:\n  " + String.join("\n  ", bad));
    }

    @Test
    void archiveFilesShareOneNameForm() throws IOException {
        List<String> bad = new ArrayList<>();
        try (Stream<Path> files = Files.list(STAGES.resolveSibling("archive"))) {
            int next = 0;
            for (Path p : files.sorted().toList()) {
                String n = p.getFileName().toString();
                Matcher m = ARCHIVE.matcher(n);
                if (!m.matches() || Integer.parseInt(m.group(1)) != next) bad.add(n + ": 番号は " + next);
                try (Stream<String> lines = Files.lines(p, StandardCharsets.UTF_8)) {
                    if (!lines.findFirst().orElse("").startsWith("# 記録 " + n.substring(0, 2) + ": ")) bad.add(n + ": 見出しは「# 記録 NN: 題」");
                }
                next++;
            }
        }
        assertTrue(bad.isEmpty(), "アーカイブの名前は NN_中身_しまった日（ENGINE_REARCHITECTURE_PLAN_ARCHIVE.md の頭）:\n  " + String.join("\n  ", bad));
    }

    @Test
    void featureCandidatesCarryNoStageNumbers() throws IOException {
        List<String> bad = new ArrayList<>();
        List<String> lines = Files.readAllLines(STAGES.resolveSibling("ENGINE_FEATURE_PLAN.md"), StandardCharsets.UTF_8);
        for (int i = 0; i < lines.size(); i++) {
            String l = lines.get(i).replaceAll("\\]\\([^)]*\\)", "]"); // リンクの先は計画書と記録の番号でよい
            if (NUMBER.matcher(l).find()) bad.add((i + 1) + ": " + l.strip());
        }
        assertTrue(bad.isEmpty(), "機能の候補は番号を持たない。行うと決めたら計画書へ移す（ENGINE_FEATURE_PLAN.md §5 の 1・2）:\n  " + String.join("\n  ", bad));
    }
}
