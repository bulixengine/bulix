package com.nishiyu.enderframelib.wpt;

import com.nishiyu.enderframelib.core.css.CssParser;
import com.nishiyu.enderframelib.core.paint.resource.ImageProvider;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.text.font.FontFaceRules;
import com.nishiyu.enderframelib.core.text.font.FontSources;
import com.nishiyu.enderframelib.core.text.font.SystemFonts;
import com.nishiyu.enderframelib.core.text.font.WebFonts;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import com.nishiyu.enderframelib.wpt.WptReftestRatchetTest.Verdict;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * M6g ①: WPT の段 1・段 2 の分母（{@code tiers/denominator.tsv}。{@code scripts/SelectWptTiers.java} の生成物）を WPT の木から
 * エンジンにかけ、合格の一覧と段・仕様・種類ごとの合格数を出す。JS の要らない種類だけを走らせる:
 * <ul>
 *   <li>{@code reftest}: 参照をたどって画素で比べる（wptrunner と同じ: 同じ段の参照は「どれか 1 つ」、参照がさらに参照を持てば続けて比べる）。
 *       {@code <script>} は走らせない（エンジンに JS は無い）</li>
 *   <li>{@code crashtest}: {@code <script>} を持たないものを描き、例外も時間切れも無ければ合格</li>
 *   <li>{@code parsing}: 走らせず、{@code parsing/} の合格の一覧（{@link WptParsingRatchetTest}）から数える: 抜き出した件数が wpt.fyi の
 *       小テストの数と同じで、全て合格したファイルだけ合格</li>
 *   <li>{@code layout}: {@code check-layout-th.js} を呼ぶだけのものを {@link WptLayoutCheck} で判定する（DOM を組むスクリプトのものは
 *       {@link Verdict#UNJUDGED}）</li>
 * </ul>
 * {@code script} は走らせない（不合格に数える）。
 *
 * <p>書体はシステムの書体に WPT の木の Ahem（{@code fonts/Ahem.ttf}。wptrunner が OS に入れるのと同じ）を足し、{@code @font-face}・画像は
 * 木の根を基準に読む（{@link WptTreeDocument}）。1 本ずつ子の JVM に渡し、時間切れ（{@link #TIMEOUT_S} 秒）なら子を止めて
 * {@link Verdict#HANG} に数え、新しい子で続ける。</p>
 *
 * <pre>
 *   ./gradlew :core:wptTiers -Pwpt.root=&lt;WPT の木&gt; [-Pwpt.jobs=6] [-Pwpt.only=css-flexbox] [-Pwpt.update]
 * </pre>
 * 結果は {@code build/wpt-tiers/results.tsv}（1 本 1 行）と、段・仕様ごとの {@code core/src/test/resources/wpt/tiers/summary.tsv}
 * （{@code -Pwpt.update} のとき。合格の一覧 {@code reftest-passing-v3.txt} も締める）。一覧は 1 つで、作業中の速い組
 * （{@link WptV3BaselineTest} の 300 組）は同じ一覧の部分集合として回す。
 */
public final class WptTierRun {
    private WptTierRun() {}

    static final Path TIERS = Path.of("core/src/test/resources/wpt/tiers");
    static final Path DENOMINATOR = TIERS.resolve("denominator.tsv");
    static final Path SUMMARY = TIERS.resolve("summary.tsv");
    /** 結果が走らせるたびに変わるテスト（合格に数えない。M6g ② で直して外す）。 */
    static final Path UNSTABLE = TIERS.resolve("unstable.txt");
    static final Path PASSING = WptReftestRatchetTest.DIR.resolve("reftest-passing-v3.txt");
    private static final long TIMEOUT_S = 60;
    private static final Pattern LINK = Pattern.compile("(?is)<(?:\\w+:)?link\\b[^>]*>");
    private static final Pattern REL = Pattern.compile("(?i)\\brel\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>/]+))");
    private static final Pattern HREF = Pattern.compile("(?i)\\bhref\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");

    /** 分母の 1 行。 */
    record Row(String tier, String spec, String kind, String test, int subtests, String flags) {
        boolean runnable() {
            return kind.equals("reftest") || kind.equals("layout") || (kind.equals("crashtest") && !flags.contains("s"));
        }
    }

    static List<Row> denominator() throws IOException {
        List<Row> out = new ArrayList<>();
        for (String line : Files.readAllLines(DENOMINATOR, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] p = line.split("\t");
            out.add(new Row(p[0], p[1], p[2], p[3], Integer.parseInt(p[4]), p[5]));
        }
        return out;
    }

    public static void main(String[] args) throws Exception {
        if (args.length >= 2 && args[0].equals("--child")) {
            child(Path.of(args[1]));
            return;
        }
        String root = System.getProperty("wpt.root");
        if (root == null || root.isBlank()) throw new IllegalArgumentException("-Dwpt.root=<WPT の木> を渡す");
        String diag = System.getProperty("wpt.diag", "");
        if (!diag.isEmpty()) {
            diagnose(Path.of(root), diag.split(","));
            return;
        }
        int jobs = Integer.getInteger("wpt.jobs", Math.max(1, Runtime.getRuntime().availableProcessors() / 4));
        String only = System.getProperty("wpt.only", "");
        List<Row> rows = denominator();
        List<Row> run = rows.stream().filter(Row::runnable).filter(r -> only.isEmpty() || r.test.contains(only)).toList();
        Map<String, Verdict> verdicts = runAll(Path.of(root), run, jobs);
        Path out = Path.of("build/wpt-tiers");
        Files.createDirectories(out);
        List<String> lines = new ArrayList<>();
        // 3 列目は同じ子の JVM で直前に描いた文書（文書をまたいで残る状態で結果が変わるときの手がかり）
        for (Row r : run) lines.add(verdicts.getOrDefault(r.test, Verdict.ERROR) + "\t" + r.test + "\t" + PREVIOUS.getOrDefault(r.test, "-"));
        Files.write(out.resolve("results.tsv"), lines, StandardCharsets.UTF_8);
        if (!only.isEmpty()) {
            Map<Verdict, Integer> tally = new TreeMap<>();
            verdicts.values().forEach(v -> tally.merge(v, 1, Integer::sum));
            System.out.println("WPT-TIERS（絞り込み " + only + "）" + tally + " → " + out.toAbsolutePath());
            return;
        }
        Set<String> passed = new java.util.TreeSet<>();
        verdicts.forEach((k, v) -> { if (v == Verdict.PASS) passed.add(k); });
        passed.removeAll(WptReftestRatchetTest.readList(UNSTABLE));
        Set<String> parsing = parsingFilesPassing(rows);
        List<String> summary = summarize(rows, passed, parsing, verdicts);
        summary.forEach(System.out::println);
        Map<String, String> kinds = new java.util.HashMap<>();
        rows.forEach(r -> kinds.put(r.test, r.kind.equals("layout") ? "layout:" + r.subtests : r.kind));
        ratchet(rows, passed, summary, Boolean.getBoolean("wpt.update"), test -> isolated(Path.of(root), kinds.get(test), test));
    }

    /** 1 本だけを新しい子の JVM で判定する（前に描いた文書と負荷の影響を除く）。 */
    private static Verdict isolated(Path root, String kind, String test) {
        Child child = null;
        try {
            child = new Child(root);
            Verdict v = child.run(kind, test);
            return v == null ? Verdict.HANG : v;
        } catch (IOException e) {
            return Verdict.ERROR;
        } finally {
            if (child != null) child.kill();
        }
    }

    /** 調べる用（{@code -Pwpt.diag=<テスト>[,...]}）: テストと最初の参照を描いて {@code build/wpt-tiers/diag/} へ PNG で書き、判定を出す。 */
    private static void diagnose(Path root, String[] tests) throws IOException {
        Path out = Path.of("build/wpt-tiers/diag");
        Files.createDirectories(out);
        Resources res = new Resources(root);
        for (String test : tests) {
            String file = test.trim().replaceAll("[?#].*$", "");
            List<String[]> refs = refs(Files.readString(res.root.resolve(file), StandardCharsets.UTF_8), file);
            String base = file.replaceAll("[^A-Za-z0-9.-]", "_");
            WptReftestRatchetTest.writePng(res.render(file), out.resolve(base + ".test.png"));
            if (!refs.isEmpty()) WptReftestRatchetTest.writePng(res.render(refs.get(0)[0]), out.resolve(base + ".ref.png"));
            System.out.println("WPT-TIERS-DIAG " + judge(res, refs.isEmpty() ? "crashtest" : "reftest", file) + " " + file
                    + (refs.isEmpty() ? "" : " 参照 " + refs.get(0)[1] + " " + refs.get(0)[0]) + " → " + out.toAbsolutePath());
        }
    }

    // ---- 親: 子の JVM に 1 本ずつ渡す ----

    /** テスト → 同じ子の JVM で直前に判定したテスト。 */
    private static final Map<String, String> PREVIOUS = new ConcurrentHashMap<>();

    private static Map<String, Verdict> runAll(Path root, List<Row> run, int jobs) throws InterruptedException {
        ConcurrentLinkedQueue<Row> queue = new ConcurrentLinkedQueue<>(run);
        Map<String, Verdict> out = new ConcurrentHashMap<>();
        int total = queue.size();
        long t0 = System.nanoTime();
        List<Thread> workers = new ArrayList<>();
        for (int i = 0; i < jobs; i++) {
            Thread t = new Thread(() -> drive(root, queue, out, total, t0), "wpt-tiers-" + i);
            t.start();
            workers.add(t);
        }
        for (Thread t : workers) t.join();
        return out;
    }

    private static void drive(Path root, ConcurrentLinkedQueue<Row> queue, Map<String, Verdict> out, int total, long t0) {
        Child child = null;
        try {
            Row row;
            while ((row = queue.poll()) != null) {
                String test = row.test;
                if (child == null) child = new Child(root);
                if (child.last != null) PREVIOUS.put(test, child.last);
                child.last = test;
                Verdict v = child.run(row.kind.equals("layout") ? "layout:" + row.subtests : row.kind, test);
                if (v == null) { // 時間切れか子が落ちた
                    child.kill();
                    child = null;
                    v = Verdict.HANG;
                }
                out.put(test, v);
                int done = out.size();
                if (done % 500 == 0) {
                    System.out.printf(Locale.ROOT, "WPT-TIERS %d/%d %.0f s%n", done, total, (System.nanoTime() - t0) / 1e9);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            if (child != null) child.kill();
        }
    }

    /** 子の JVM 1 つ。標準入力に 1 行 1 本の {@code 種類\tテスト} を渡し、標準出力の {@code RESULT\t判定\tテスト} を待つ。 */
    private static final class Child {
        private final Process process;
        private final BufferedWriter in;
        private final java.util.concurrent.BlockingQueue<String> lines = new java.util.concurrent.LinkedBlockingQueue<>();
        String last;

        Child(Path root) throws IOException {
            String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
            process = new ProcessBuilder(java, "-Xmx1g", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Denderframe.threads=1",
                    "-cp", System.getProperty("java.class.path"), WptTierRun.class.getName(), "--child", root.toString())
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            in = new BufferedWriter(new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
            Thread reader = new Thread(() -> {
                try (BufferedReader r = new BufferedReader(new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                    String l;
                    while ((l = r.readLine()) != null) if (l.startsWith("RESULT\t")) lines.add(l);
                } catch (IOException ignored) {
                    // 子を止めたとき
                }
            }, "wpt-tiers-read");
            reader.setDaemon(true);
            reader.start();
        }

        Verdict run(String kind, String test) throws IOException {
            try {
                in.write(kind + "\t" + test);
                in.newLine();
                in.flush();
                String l = lines.poll(TIMEOUT_S, TimeUnit.SECONDS);
                if (l == null) return null;
                String[] p = l.split("\t", 3);
                return p[2].equals(test) ? Verdict.valueOf(p[1]) : null;
            } catch (IOException | InterruptedException e) {
                return null;
            }
        }

        void kill() {
            process.destroyForcibly();
        }
    }

    // ---- 子: 1 本ずつ判定する ----

    private static void child(Path root) throws IOException {
        PrintStream stdout = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
        System.setOut(new PrintStream(java.io.OutputStream.nullOutputStream())); // エンジンの出力で結果の行が崩れないように
        Resources res = new Resources(root);
        BufferedReader r = new BufferedReader(new InputStreamReader(System.in, StandardCharsets.UTF_8));
        String line;
        while ((line = r.readLine()) != null) {
            int tab = line.indexOf('\t');
            String kind = line.substring(0, tab), test = line.substring(tab + 1);
            Verdict v;
            try {
                v = judge(res, kind, test);
            } catch (Throwable e) {
                v = Verdict.ERROR;
            }
            stdout.println("RESULT\t" + v + "\t" + test);
        }
    }

    /** 子の中の資源: Ahem を足した書体・木の根の下の画像・{@code @font-face} の読み手。 */
    static final class Resources {
        final Path root;
        final FontResolver fonts;
        final ImageProvider images;
        final FontSources fontSources;

        Resources(Path root) {
            this.root = root.toAbsolutePath().normalize();
            Path ahem = this.root.resolve("fonts/Ahem.ttf");
            SystemFonts base = SystemFonts.system();
            fonts = Files.isRegularFile(ahem)
                    ? base.withFaces(List.of(new SystemFonts.Face(ahem, 0, Set.of("ahem"), "Ahem", 400, false, 5))) : base;
            images = ImageProvider.standard(this.root);
            fontSources = new FontSources(null).setBase(this.root.toString());
            // 描画の側は文脈の書体の解決で字を引く（レイアウトに渡す書体と同じものを入れないと Ahem で描かれない）
            com.nishiyu.enderframelib.core.EngineContext.current().updateHost(h -> h.withFontReader(fontSources).withFontResolver(fonts).withPixelSizeFallback(src -> {
                ImageProvider.Image img = images.load(src, 0, 0);
                return img == null || img.pixmap().width() <= 0 ? null : new int[]{img.pixmap().width(), img.pixmap().height()};
            }));
            CssParser.fontFaceCallback = css -> FontFaceRules.extractAndRegister(css, null);
        }

        /** 木の根からの相対のパスの文書を描く（前の文書の {@code @font-face} は消してから）。 */
        Pixmap render(String rel) throws IOException {
            WebFonts.clear();
            return WptReftestRatchetTest.render(WptTreeDocument.load(root, rel), fonts, images);
        }
    }

    static Verdict judge(Resources res, String kind, String test) throws IOException {
        String file = test.replaceAll("[?#].*$", "");
        if (kind.startsWith("layout")) return WptLayoutCheck.judge(res, file, Integer.parseInt(kind.substring(kind.indexOf(':') + 1)));
        if (kind.equals("crashtest")) {
            res.render(file);
            return Verdict.PASS;
        }
        return reftest(res, file);
    }

    /** 文書 {@code file} の参照（{@code [参照の木の根からのパス, "==" か "!="]}。文書の順）。 */
    static List<String[]> refs(String src, String file) {
        List<String[]> out = new ArrayList<>();
        Matcher m = LINK.matcher(src);
        while (m.find()) {
            String rel = attr(REL, m.group()), href = attr(HREF, m.group());
            if (rel == null || href == null) continue;
            String relation = null;
            for (String token : rel.trim().toLowerCase(Locale.ROOT).split("\\s+")) {
                if (token.equals("match")) relation = "==";
                else if (token.equals("mismatch")) relation = "!=";
            }
            String path = relation == null ? null : WptTreeDocument.resolve("/" + file, href);
            if (path != null) out.add(new String[]{path.replaceAll("[?#].*$", ""), relation});
        }
        return out;
    }

    private static String attr(Pattern p, String tag) {
        Matcher m = p.matcher(tag);
        if (!m.find()) return null;
        return m.group(1) != null ? m.group(1) : m.group(2) != null ? m.group(2) : m.group(3);
    }

    /**
     * wptrunner の {@code RefTestImplementation} と同じ: 積んだ (文書, 参照, 関係) を 1 つずつ比べ、合えば参照の参照を積み、参照に参照が
     * 無ければ合格。合わなければ次の候補へ。描いた画素は文書ごとに覚える。
     */
    private static Verdict reftest(Resources res, String test) throws IOException {
        Map<String, Pixmap> drawn = new java.util.HashMap<>();
        Map<String, String> sources = new java.util.HashMap<>();
        Deque<String[]> stack = new ArrayDeque<>();
        List<String[]> top = refs(source(res, test, sources), test);
        for (int i = top.size() - 1; i >= 0; i--) stack.push(new String[]{test, top.get(i)[0], top.get(i)[1]});
        Verdict last = Verdict.MISMATCH;
        int steps = 0;
        while (!stack.isEmpty() && steps++ < 32) {
            String[] s = stack.pop();
            if (!Files.isRegularFile(res.root.resolve(s[1]))) continue;
            Pixmap a = drawn.computeIfAbsent(s[0], k -> renderUnchecked(res, k));
            Pixmap b = drawn.computeIfAbsent(s[1], k -> renderUnchecked(res, k));
            Verdict v = s[2].equals("==")
                    ? WptReftestRatchetTest.compare(a, b, fuzzy(res, test, s, sources))
                    : WptReftestRatchetTest.compareMismatch(a, b);
            last = v;
            if (v != Verdict.PASS) continue;
            List<String[]> next = refs(source(res, s[1], sources), s[1]);
            if (next.isEmpty()) return Verdict.PASS;
            for (int i = next.size() - 1; i >= 0; i--) stack.push(new String[]{s[1], next.get(i)[0], next.get(i)[1]});
        }
        return last == Verdict.PASS ? Verdict.MISMATCH : last;
    }

    /** 許容の範囲: テストの文書にあればそれ、無ければ比べる 2 つの文書の {@code <meta name=fuzzy>}。 */
    private static WptReftestRatchetTest.Fuzzy fuzzy(Resources res, String test, String[] pair, Map<String, String> sources) throws IOException {
        WptReftestRatchetTest.Fuzzy f = WptReftestRatchetTest.fuzzy(source(res, test, sources), pair[1]);
        if (f != WptReftestRatchetTest.Fuzzy.NONE) return f;
        f = WptReftestRatchetTest.fuzzy(source(res, pair[0], sources), pair[1]);
        return f != WptReftestRatchetTest.Fuzzy.NONE ? f : WptReftestRatchetTest.fuzzy(source(res, pair[1], sources), pair[1]);
    }

    private static String source(Resources res, String rel, Map<String, String> sources) throws IOException {
        String s = sources.get(rel);
        if (s == null) {
            s = Files.readString(res.root.resolve(rel), StandardCharsets.UTF_8);
            sources.put(rel, s);
        }
        return s;
    }

    private static Pixmap renderUnchecked(Resources res, String rel) {
        try {
            return res.render(rel);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    // ---- 集計とラチェット ----

    /**
     * {@code parsing} の行のうち合格のファイル: {@code cases.tsv} の件数が小テストの数と同じで、全ての件が {@code parsing-passing.txt} にある。
     */
    static Set<String> parsingFilesPassing(List<Row> rows) throws IOException {
        Map<String, Integer> cases = new java.util.HashMap<>();
        Map<String, Integer> passing = new java.util.HashMap<>();
        Set<String> passed = WptReftestRatchetTest.readList(WptParsingRatchetTest.DIR.resolve("parsing-passing.txt"));
        for (WptParsingRatchetTest.Case c : WptParsingRatchetTest.cases()) {
            cases.merge(c.file(), 1, Integer::sum);
            if (passed.contains(c.id())) passing.merge(c.file(), 1, Integer::sum);
        }
        Set<String> out = new java.util.TreeSet<>();
        for (Row r : rows) {
            if (!r.kind.equals("parsing")) continue;
            Integer n = cases.get(r.test);
            if (n != null && n == r.subtests && n.equals(passing.get(r.test))) out.add(r.test);
        }
        return out;
    }

    /** 段・仕様ごとの {@code 段 \t 仕様 \t 分母 \t 合格 \t 種類ごとの 合格/分母}（先頭は段ごとの計）。 */
    static List<String> summarize(List<Row> rows, Set<String> passed, Set<String> parsing, Map<String, Verdict> verdicts) {
        Map<String, Map<String, int[]>> bySpec = new TreeMap<>();
        Map<String, Map<String, int[]>> byTier = new TreeMap<>();
        for (Row r : rows) {
            boolean ok = passed.contains(r.test) || parsing.contains(r.test);
            for (var m : List.of(bySpec.computeIfAbsent(r.tier + "\t" + r.spec, k -> new TreeMap<>()),
                    byTier.computeIfAbsent(r.tier + "\t(計)", k -> new TreeMap<>()))) {
                for (String k : List.of("*", r.kind)) {
                    int[] c = m.computeIfAbsent(k, x -> new int[2]);
                    c[1]++;
                    if (ok) c[0]++;
                }
            }
        }
        List<String> out = new ArrayList<>();
        out.add("# 生成物（WptTierRun。手で直さない）。段\t仕様\t合格\t分母\t種類ごとの 合格/分母（reftest・crashtest は走らせた結果、parsing は"
                + " parsing-passing.txt から、layout は JS なしで判定できるものだけ、script は走らせない）");
        for (var e : List.of(byTier, bySpec)) {
            for (var s : e.entrySet()) {
                int[] all = s.getValue().get("*");
                StringBuilder sb = new StringBuilder(s.getKey() + "\t" + all[0] + "\t" + all[1]);
                for (var k : s.getValue().entrySet()) if (!k.getKey().equals("*")) sb.append('\t').append(k.getKey()).append(' ').append(k.getValue()[0]).append('/').append(k.getValue()[1]);
                out.add(sb.toString());
            }
        }
        Map<Verdict, Integer> tally = new TreeMap<>();
        verdicts.values().forEach(v -> tally.merge(v, 1, Integer::sum));
        System.out.println("WPT-TIERS 走らせた " + verdicts.size() + " 本の判定 " + tally);
        return out;
    }

    /**
     * 合格の一覧（{@code reftest-passing-v3.txt}）のうち分母にあるものと、今回の合格を比べる。{@code update} なら一覧と要約を書き直す
     * （分母に無い行〈300 組だけの行〉は残す）。そうでなければ回帰と新しい合格を報告し、回帰があれば落ちる。回帰に見えたテストは
     * 1 本ずつ新しい子の JVM で判定し直し（{@code isolated}）、そこで合格するものは回帰に数えず、結果が変わるテストとして
     * {@code unstable.txt} に足す候補を出す（同じ版・同じエンジンで決定的に落ちるものだけを回帰にする）。
     */
    static void ratchet(List<Row> rows, Set<String> passed, List<String> summary, boolean update,
                        java.util.function.Function<String, Verdict> isolated) throws IOException {
        Set<String> inDenominator = new java.util.HashSet<>();
        rows.forEach(r -> inDenominator.add(r.test));
        java.util.TreeSet<String> locked = WptReftestRatchetTest.readList(PASSING);
        java.util.TreeSet<String> lockedHere = new java.util.TreeSet<>(locked);
        lockedHere.retainAll(inDenominator);
        java.util.TreeSet<String> regressed = new java.util.TreeSet<>(lockedHere);
        regressed.removeAll(passed);
        java.util.TreeSet<String> gained = new java.util.TreeSet<>(passed);
        gained.removeAll(lockedHere);
        System.out.println("WPT-TIERS 回帰 " + regressed.size() + " 本・新しい合格 " + gained.size() + " 本");
        if (update) {
            java.util.TreeSet<String> next = new java.util.TreeSet<>(locked);
            next.removeAll(inDenominator);
            next.addAll(passed);
            List<String> out = new ArrayList<>();
            out.add("# 合格している reftest・crashtest・layout（WPT の段の分母〈WptTierRun〉と作業中の 300 組〈WptV3BaselineTest〉。どちらも同じ版の WPT）");
            out.addAll(next);
            Files.write(PASSING, out, StandardCharsets.UTF_8);
            Files.write(SUMMARY, summary, StandardCharsets.UTF_8);
            System.out.println("WPT-TIERS 一覧と要約を更新: " + next.size());
            return;
        }
        java.util.TreeSet<String> unstable = new java.util.TreeSet<>();
        if (regressed.size() <= 200) {
            for (String t : regressed) if (isolated.apply(t) == Verdict.PASS) unstable.add(t);
            regressed.removeAll(unstable);
        }
        unstable.forEach(t -> System.out.println("  結果が変わる（1 本ずつなら合格。unstable.txt に足して M6g ② で直す）" + t));
        if (!regressed.isEmpty()) {
            regressed.stream().limit(50).forEach(t -> System.out.println("  回帰 " + t));
            throw new AssertionError("WPT の段で合格していたテストが落ちた: " + regressed.size() + " 本");
        }
        if (!gained.isEmpty()) System.out.println("  新しい合格は -Pwpt.update で一覧を締める");
    }
}
