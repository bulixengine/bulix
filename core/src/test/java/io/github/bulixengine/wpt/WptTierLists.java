package io.github.bulixengine.wpt;

import io.github.bulixengine.wpt.WptReftestRatchetTest.Verdict;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * BX-324: WPT の段の合格の一覧・要約・ラチェット。合格は数え方ごとに別の一覧に持つ（{@link WptTierRun.Pass}）:
 * <ul>
 *   <li>{@code passing.txt}（真合格）: {@code <script>} を持たない reftest と、JS なしで判定できる layout。落ちたら回帰</li>
 *   <li>{@code passing-crash.txt}: {@code <script>} を持たない crashtest（落ちず止まらずに描けた）。落ちたら回帰だが、描いた絵の
 *       正しさは見ないので段の合格には数えない</li>
 *   <li>{@code passing-script.txt}（印）: {@code <script>} を持つ reftest で、JS を走らせずに合ったもの。JS が描く絵を見ていないので
 *       偶然の合格を含み、合格に数えず、落ちても回帰にしない（変化を出すだけ）</li>
 *   <li>{@code passing-suspect.txt}（印）: 合ったが参照が描くはずの箱を描いていない組（{@link Verdict#SUSPECT}）。合格に数えない</li>
 * </ul>
 * 結果が走らせるたびに変わるテストは {@code unstable.txt} に明示して外す。回帰に見えたテストを 1 本ずつ判定し直して黙って外すことは
 * しない（BX-324 で廃止。1 本ずつなら合格するものは手がかりとして出すが、回帰のまま落とす）。
 */
final class WptTierLists {
    private WptTierLists() {}

    static final Path PASSING = WptTierRun.TIERS.resolve("passing.txt");
    static final Path PASSING_CRASH = WptTierRun.TIERS.resolve("passing-crash.txt");
    static final Path PASSING_SCRIPT = WptTierRun.TIERS.resolve("passing-script.txt");
    static final Path PASSING_SUSPECT = WptTierRun.TIERS.resolve("passing-suspect.txt");

    /** 数え方ごとの一覧のファイル。 */
    static Path listOf(WptTierRun.Pass p) {
        return switch (p) {
            case STATIC -> PASSING;
            case CRASH -> PASSING_CRASH;
            case SCRIPT -> PASSING_SCRIPT;
        };
    }

    private static String header(WptTierRun.Pass p) {
        return switch (p) {
            case STATIC -> "# 生成物（WptTierRun。-Pwpt.update で締める）。真合格: <script> を持たない reftest と JS なしで判定できる layout"
                    + "（落ちたら回帰）";
            case CRASH -> "# 生成物（WptTierRun。-Pwpt.update で締める）。<script> を持たない crashtest で落ちず止まらずに描けたもの"
                    + "（落ちたら回帰。段の合格には数えない）";
            case SCRIPT -> "# 生成物（WptTierRun。-Pwpt.update で締める）。印: <script> を持つ reftest で JS を走らせずに合ったもの"
                    + "（偶然の合格を含む。合格に数えず、落ちても回帰にしない）";
        };
    }

    /** 今回の判定を数え方ごとの合格の集合へ分ける（{@code unstable} は外す）。 */
    static Map<WptTierRun.Pass, TreeSet<String>> passed(List<WptTierRun.Row> rows, Map<String, Verdict> verdicts, Set<String> unstable) {
        Map<WptTierRun.Pass, TreeSet<String>> out = new EnumMap<>(WptTierRun.Pass.class);
        for (WptTierRun.Pass p : WptTierRun.Pass.values()) out.put(p, new TreeSet<>());
        for (WptTierRun.Row r : rows) {
            if (r.pass() == null || unstable.contains(r.test())) continue;
            if (verdicts.get(r.test()) == Verdict.PASS) out.get(r.pass()).add(r.test());
        }
        return out;
    }

    /** 一覧から読んだ数え方ごとの合格（分母にあるものだけ）。 */
    static Map<WptTierRun.Pass, TreeSet<String>> locked(List<WptTierRun.Row> rows) throws IOException {
        Map<WptTierRun.Pass, TreeSet<String>> out = new EnumMap<>(WptTierRun.Pass.class);
        Map<String, WptTierRun.Pass> kinds = new HashMap<>();
        for (WptTierRun.Row r : rows) if (r.pass() != null) kinds.put(r.test(), r.pass());
        for (WptTierRun.Pass p : WptTierRun.Pass.values()) {
            TreeSet<String> s = new TreeSet<>();
            for (String t : WptReftestRatchetTest.readList(listOf(p))) if (kinds.get(t) == p) s.add(t);
            out.put(p, s);
        }
        return out;
    }

    /**
     * {@code parsing} の行のうち合格のファイル: {@code cases.tsv} の件数が小テストの数と同じで、全ての件が {@code parsing-passing.txt} にある。
     */
    static Set<String> parsingFilesPassing(List<WptTierRun.Row> rows) throws IOException {
        Map<String, Integer> cases = new HashMap<>();
        Map<String, Integer> passing = new HashMap<>();
        Set<String> passed = WptReftestRatchetTest.readList(WptParsingRatchetTest.DIR.resolve("parsing-passing.txt"));
        for (WptParsingRatchetTest.Case c : WptParsingRatchetTest.cases()) {
            cases.merge(c.file(), 1, Integer::sum);
            if (passed.contains(c.id())) passing.merge(c.file(), 1, Integer::sum);
        }
        Set<String> out = new TreeSet<>();
        for (WptTierRun.Row r : rows) {
            if (!r.kind().equals("parsing")) continue;
            Integer n = cases.get(r.test());
            if (n != null && n == r.subtests() && n.equals(passing.get(r.test()))) out.add(r.test());
        }
        return out;
    }

    /** 要約の種類の名前（{@code <script>} を持つ reftest は {@code reftest-script}）。 */
    static String kindLabel(WptTierRun.Row r) {
        return r.kind().equals("reftest") && r.pass() == WptTierRun.Pass.SCRIPT ? "reftest-script" : r.kind();
    }

    /**
     * 段・仕様ごとの {@code 段 \t 仕様 \t 真合格 \t 分母 \t 種類ごとの 合格/分母}（先頭は段ごとの計）。真合格は {@code <script>} を持たない
     * reftest・layout・parsing の合格。{@code reftest-script} と {@code crashtest} の合格は種類の欄にだけ出し、真合格に数えない。
     */
    static List<String> summarize(List<WptTierRun.Row> rows, Map<WptTierRun.Pass, ? extends Set<String>> passed, Set<String> parsing) {
        Map<String, Map<String, int[]>> bySpec = new TreeMap<>();
        Map<String, Map<String, int[]>> byTier = new TreeMap<>();
        for (WptTierRun.Row r : rows) {
            boolean ok = r.kind().equals("parsing") ? parsing.contains(r.test())
                    : r.pass() != null && passed.get(r.pass()).contains(r.test());
            boolean counts = r.kind().equals("parsing") || r.pass() == WptTierRun.Pass.STATIC;
            for (var m : List.of(bySpec.computeIfAbsent(r.tier() + "\t" + r.spec(), k -> new TreeMap<>()),
                    byTier.computeIfAbsent(r.tier() + "\t(計)", k -> new TreeMap<>()))) {
                int[] all = m.computeIfAbsent("*", x -> new int[2]);
                all[1]++;
                if (ok && counts) all[0]++;
                int[] c = m.computeIfAbsent(kindLabel(r), x -> new int[2]);
                c[1]++;
                if (ok) c[0]++;
            }
        }
        List<String> out = new ArrayList<>();
        out.add("# 生成物（WptTierRun。手で直さない）。段\t仕様\t真合格\t分母\t種類ごとの 合格/分母（真合格は <script> を持たない reftest・"
                + "layout〈JS なしで判定できるもの〉・parsing〈parsing-passing.txt から〉。reftest-script〈JS を走らせずに合った印〉と crashtest は"
                + "真合格に数えない。script は走らせない）");
        for (var e : List.of(byTier, bySpec)) {
            for (var s : e.entrySet()) {
                int[] all = s.getValue().get("*");
                StringBuilder sb = new StringBuilder(s.getKey() + "\t" + all[0] + "\t" + all[1]);
                for (var k : s.getValue().entrySet()) {
                    if (!k.getKey().equals("*")) sb.append('\t').append(k.getKey()).append(' ').append(k.getValue()[0]).append('/').append(k.getValue()[1]);
                }
                out.add(sb.toString());
            }
        }
        return out;
    }

    /**
     * 一覧と今回の合格を比べる。{@code update} なら一覧と要約を書き直す。そうでなければ真合格と crashtest の回帰で落ち、印の一覧の
     * 変化と新しい合格は出すだけ。回帰に見えたテストは 1 本ずつ新しい子の JVM でも判定し、合格するものは「結果が変わる」手がかりとして
     * 出す（回帰のまま。直すか {@code unstable.txt} に明示する）。
     */
    static void ratchet(List<WptTierRun.Row> rows, Map<WptTierRun.Pass, TreeSet<String>> passed, Set<String> suspect, List<String> summary,
                        boolean update, Function<String, Verdict> isolated) throws IOException {
        ratchet(rows, passed, suspect, summary, update, isolated, "");
    }

    /**
     * {@code platform} が空でなければ、その環境（夜間の検査の Linux の容器。BX-351）の書体で走らせた結果として、一覧（Windows で締めたもの）と比べる:
     * 一覧にあってこの環境の書体では合わないテストは {@code platform-<名>.txt} に書体の指紋つきで明示し（{@code update} はこのファイルだけを
     * 書き直し、合格の一覧と要約は書かない）、そこに無いテストが落ちたら回帰。記録した指紋と今の書体が違えば、比べずに落とす（取り直す）。
     */
    static void ratchet(List<WptTierRun.Row> rows, Map<WptTierRun.Pass, TreeSet<String>> passed, Set<String> suspect, List<String> summary,
                        boolean update, Function<String, Verdict> isolated, String platform) throws IOException {
        Map<WptTierRun.Pass, TreeSet<String>> locked = locked(rows);
        if (!platform.isEmpty()) {
            platformRatchet(locked, passed, update, isolated, platform);
            return;
        }
        List<String> regressed = new ArrayList<>();
        int changed = 0;
        for (WptTierRun.Pass p : WptTierRun.Pass.values()) {
            TreeSet<String> lost = new TreeSet<>(locked.get(p));
            lost.removeAll(passed.get(p));
            TreeSet<String> gained = new TreeSet<>(passed.get(p));
            gained.removeAll(locked.get(p));
            System.out.println("WPT-TIERS " + p + " 一覧 " + locked.get(p).size() + " → " + passed.get(p).size() + "（落ちた " + lost.size()
                    + " 本・新しい合格 " + gained.size() + " 本）");
            changed += lost.size() + gained.size();
            if (p == WptTierRun.Pass.SCRIPT) {
                lost.stream().limit(20).forEach(t -> System.out.println("  印の合格が外れた（回帰にしない）" + t));
            } else {
                regressed.addAll(lost);
            }
        }
        TreeSet<String> lockedSuspect = WptReftestRatchetTest.readList(PASSING_SUSPECT);
        TreeSet<String> newSuspect = new TreeSet<>(suspect);
        newSuspect.removeAll(lockedSuspect);
        System.out.println("WPT-TIERS 参照が描き損ねて合った組（合格に数えない） " + suspect.size() + " 本（新しく " + newSuspect.size() + " 本）");
        changed += newSuspect.size() + lockedSuspect.size() - suspect.size();
        if (update) {
            for (WptTierRun.Pass p : WptTierRun.Pass.values()) write(listOf(p), header(p), passed.get(p));
            write(PASSING_SUSPECT, "# 生成物（WptTierRun。-Pwpt.update で締める）。印: 合ったが参照が描くはずの箱（地の色）を描いていない組"
                    + "（説明の文だけで合った疑い。合格に数えない。WptReftestRatchetTest#paintedAsRequested）", suspect);
            Files.write(WptTierRun.SUMMARY, summary, StandardCharsets.UTF_8);
            System.out.println("WPT-TIERS 一覧と要約を更新: 真合格 " + passed.get(WptTierRun.Pass.STATIC).size());
            return;
        }
        failOnRegressions(regressed, isolated);
        if (changed != 0) System.out.println("  新しい合格・印の変化は -Pwpt.update で一覧を締める");
    }

    private static void failOnRegressions(List<String> regressed, Function<String, Verdict> isolated) {
        if (regressed.isEmpty()) return;
        for (String t : regressed.stream().limit(50).toList()) {
            boolean alone = regressed.size() <= 200 && isolated.apply(t) == Verdict.PASS;
            System.out.println("  回帰 " + t + (alone ? "（1 本ずつなら合格: 文書をまたいで残る状態か実時間の疑い。直すか unstable.txt に明示する）" : ""));
        }
        throw new AssertionError("WPT の段で合格していたテストが落ちた: " + regressed.size() + " 本");
    }

    /** 環境ごとの「一覧にあるがこの環境の書体では合わない」テストの一覧。 */
    static Path platformList(String platform) {
        return WptTierRun.TIERS.resolve("platform-" + platform + ".txt");
    }

    private static void platformRatchet(Map<WptTierRun.Pass, TreeSet<String>> locked, Map<WptTierRun.Pass, TreeSet<String>> passed, boolean update,
                                        Function<String, Verdict> isolated, String platform) throws IOException {
        Path file = platformList(platform);
        String fonts = io.github.bulixengine.test_support.FontEnvironment.fingerprint();
        TreeSet<String> differs = new TreeSet<>(); // 回帰に数える数え方（真合格・crashtest）で、一覧にあるがこの環境で合わないもの
        for (WptTierRun.Pass p : List.of(WptTierRun.Pass.STATIC, WptTierRun.Pass.CRASH)) {
            TreeSet<String> lost = new TreeSet<>(locked.get(p));
            lost.removeAll(passed.get(p));
            differs.addAll(lost);
        }
        if (update) {
            List<String> out = new ArrayList<>();
            out.add("# 生成物（WptTierRun。-Pwpt.platform=" + platform + " -Pwpt.update で締める）。合格の一覧（passing.txt・passing-crash.txt）に"
                    + "あるが、この環境の書体では合わないテスト。夜間の検査（scripts/web-platform-tests/wpt-nightly.sh）はここに無いテストが落ちたら回帰にする");
            out.add(io.github.bulixengine.test_support.FontEnvironment.HEADER + fonts);
            out.addAll(differs);
            Files.write(file, out, StandardCharsets.UTF_8);
            System.out.println("WPT-TIERS " + platform + " で合わない一覧のテストを " + differs.size() + " 本として書いた（書体 " + fonts + "）");
            return;
        }
        if (!Files.exists(file)) throw new AssertionError(file + " が無い（-Pwpt.platform=" + platform + " -Pwpt.update で作る）");
        String recorded = io.github.bulixengine.test_support.FontEnvironment.recorded(Files.readString(file, StandardCharsets.UTF_8));
        if (!fonts.equals(recorded)) {
            throw new AssertionError("書体の環境が記録と違う（記録 " + recorded + "・今 " + fonts + "）ので比べられない。同じ書体の環境で "
                    + "-Pwpt.platform=" + platform + " -Pwpt.update を走らせて " + file.getFileName() + " を取り直す");
        }
        TreeSet<String> known = WptReftestRatchetTest.readList(file);
        List<String> regressed = new ArrayList<>();
        for (String t : differs) if (!known.contains(t)) regressed.add(t);
        TreeSet<String> healed = new TreeSet<>(known);
        healed.removeAll(differs);
        System.out.println("WPT-TIERS " + platform + ": 一覧のうちこの環境で合わない " + differs.size() + " 本（明示 " + known.size() + " 本・回帰 "
                + regressed.size() + " 本・合うようになった " + healed.size() + " 本）");
        healed.stream().limit(20).forEach(t -> System.out.println("  合うようになった（-Pwpt.update で外す）" + t));
        failOnRegressions(regressed, isolated);
    }

    private static void write(Path file, String header, Set<String> tests) throws IOException {
        List<String> out = new ArrayList<>();
        out.add(header);
        out.addAll(new TreeSet<>(tests));
        Files.write(file, out, StandardCharsets.UTF_8);
    }
}
