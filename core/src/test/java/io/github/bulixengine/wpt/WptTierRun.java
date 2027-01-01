package io.github.bulixengine.wpt;

import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l1_base.text.font.FontFaceRules;
import io.github.bulixengine.core.l1_base.text.font.FontSources;
import io.github.bulixengine.core.l1_base.text.font.SystemFonts;
import io.github.bulixengine.core.l1_base.text.font.WebFonts;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.wpt.WptReftestRatchetTest.Verdict;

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
 * M6g ①: WPT の段 1・段 2 の分母（{@code tiers/denominator.tsv}。{@code scripts/web-platform-tests/SelectWptTiers.java} の生成物）を WPT の木から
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
 * （{@code -Pwpt.update} のとき。合格の一覧も締める）。合格は数え方ごとに別の一覧に持つ（真合格・crashtest・JS を走らせずに合った印。
 * {@link WptTierLists}。BX-324）。常時回す組は、この分母から選んで複製した {@link WptSmokeTest}。
 */
public final class WptTierRun {
    private WptTierRun() {}

    static final Path TIERS = Path.of("core/src/test/resources/wpt/tiers");
    static final Path DENOMINATOR = TIERS.resolve("denominator.tsv");
    static final Path SUMMARY = TIERS.resolve("summary.tsv");
    /** 結果が走らせるたびに変わるテスト（合格に数えない。M6g ② で直して外す）。 */
    static final Path UNSTABLE = TIERS.resolve("unstable.txt");
    static final Path PASSING = WptTierLists.PASSING;
    private static final long TIMEOUT_S = 60;
    private static final Pattern LINK = Pattern.compile("(?is)<(?:\\w+:)?link\\b[^>]*>");
    private static final Pattern REL = Pattern.compile("(?i)\\brel\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>/]+))");
    private static final Pattern HREF = Pattern.compile("(?i)\\bhref\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)'|([^\\s>]+))");

    /**
     * 合格の数え方（BX-324）: 真合格（{@code <script>} を持たない reftest・JS なしで判定できる layout）・crashtest（落ちず止まらずに描けた。
     * 絵の正しさは見ない）・印（{@code <script>} を持つ reftest。JS を走らせずに合ったので偶然の合格を含む）。
     */
    enum Pass { STATIC, CRASH, SCRIPT }

    /** 分母の 1 行。 */
    record Row(String tier, String spec, String kind, String test, int subtests, String flags) {
        boolean runnable() {
            return kind.equals("reftest") || kind.equals("layout") || (kind.equals("crashtest") && !flags.contains("s"));
        }

        /** 走らせる行の合格の数え方（走らせない行は null。parsing は {@link WptTierLists#parsingFilesPassing} が数える）。 */
        Pass pass() {
            if (!runnable()) return null;
            if (kind.equals("crashtest")) return Pass.CRASH;
            return kind.equals("reftest") && flags.contains("s") ? Pass.SCRIPT : Pass.STATIC;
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
        Map<Verdict, Integer> tally = new TreeMap<>();
        verdicts.values().forEach(v -> tally.merge(v, 1, Integer::sum));
        System.out.println("WPT-TIERS 走らせた " + verdicts.size() + " 本の判定 " + tally);
        Set<String> unstable = WptReftestRatchetTest.readList(UNSTABLE);
        var passed = WptTierLists.passed(rows, verdicts, unstable);
        Set<String> suspect = new java.util.TreeSet<>();
        verdicts.forEach((k, v) -> { if (v == Verdict.SUSPECT && !unstable.contains(k)) suspect.add(k); });
        List<String> summary = WptTierLists.summarize(rows, passed, WptTierLists.parsingFilesPassing(rows));
        summary.forEach(System.out::println);
        Map<String, String> kinds = new java.util.HashMap<>();
        rows.forEach(r -> kinds.put(r.test, r.kind.equals("layout") ? "layout:" + r.subtests : r.kind));
        WptTierLists.ratchet(rows, passed, suspect, summary, Boolean.getBoolean("wpt.update"),
                test -> isolated(Path.of(root), kinds.get(test), test), System.getProperty("wpt.platform", ""));
    }

    /** 1 本だけを新しい子の JVM で判定する（前に描いた文書と負荷の影響を除いた手がかり。回帰の判定は変えない）。 */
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
            if (!refs.isEmpty() && !Files.exists(res.root.resolve(refs.get(0)[0].replaceAll("[?#].*$", "")))) { // 木に無い参照（about:blank など）
                System.out.println("WPT-TIERS-DIAG NOREF " + file);
                continue;
            }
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
            process = new ProcessBuilder(java, "-Xmx1g", "-Dfile.encoding=UTF-8", "-Dstdout.encoding=UTF-8", "-Dbulix.threads=1",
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

    /**
     * 子の中の資源: Ahem を足した書体・木の根の下の画像・{@code @font-face} の読み手。{@link #Resources(Path)} は子の JVM の文脈を
     * 書き換え（今の文脈の差し込み口と {@code @font-face} の受け手）、OS の書体を使う。{@link #fixed} は渡された文脈だけを書き換え、
     * {@code @font-face} を読まず、木の書体だけで描く（OS に依らない。{@link WptSmokeTest}）。
     */
    public static final class Resources {
        final Path root;
        final FontResolver fonts;
        final ImageProvider images;
        final FontSources fontSources;
        private final boolean webFonts;

        Resources(Path root) {
            // 文書の既定の言語は英語（WPT の走らせ手と同じ環境。BX-361H で要素の言語が書体の候補と locl へ届くようになり、日本語の Windows では
            // lang の無い文書だけが日本語の字形になって lang="en" の参照と食い違った）
            this(root, withAhem(root.toAbsolutePath().normalize(), SystemFonts.system().withLocale(Locale.ENGLISH)), io.github.bulixengine.core.l5_host.engine_context.EngineContext.current(), true);
            io.github.bulixengine.core.l5_host.engine_context.EngineContext.current().updateHost(h -> h.base(b -> b.withFontFaceRules(css -> FontFaceRules.extractAndRegister(css, null))));
        }

        private Resources(Path root, FontResolver fonts, io.github.bulixengine.core.l5_host.engine_context.EngineContext ctx, boolean webFonts) {
            this.root = root.toAbsolutePath().normalize();
            this.fonts = fonts;
            this.webFonts = webFonts;
            images = new TreeImages(ImageProvider.standard(this.root));
            fontSources = new FontSources(null).setBase(this.root.toString());
            // 描画の側は文脈の書体の解決で字を引く（レイアウトに渡す書体と同じものを入れないと Ahem で描かれない）
            ctx.updateHost(h -> h.document(d -> d.withResourceTextResolver(name -> WptTreeDocument.sheet(this.root, name))).base(b -> b.withFontReader(fontSources).withFontResolver(fonts)).withPixelSizeFallback(src -> {
                ImageProvider.Image img = images.load(src, 0, 0);
                return img == null || img.pixmap().width() <= 0 ? null : new int[]{img.pixmap().width(), img.pixmap().height()};
            }));
        }

        /**
         * OS に依らない資源（BX-324）: 書体は木の {@code fonts/Ahem.ttf} と {@code fonts/CSSTest/csstest-basic-regular.ttf}（総称ファミリと
         * 既定の書体の名前を全てこれに当てる）だけ。{@code ctx} の差し込み口だけを書き換える（呼び手はその文脈の中で描く）。
         */
        public static Resources fixed(Path root, io.github.bulixengine.core.l5_host.engine_context.EngineContext ctx) {
            Path r = root.toAbsolutePath().normalize();
            Set<String> names = new java.util.HashSet<>(Set.of("csstest basic", "times new roman", "times", "arial", "helvetica", "consolas",
                    "courier new", "segoe ui", "segoe ui symbol", "comic sans ms", "impact", "cambria math", "noto sans", "noto sans jp",
                    "meiryo", "yu gothic", "liberation sans", "liberation serif", "liberation mono", "dejavu sans", "dejavu serif"));
            SystemFonts text = new SystemFonts(List.of(new SystemFonts.Face(r.resolve("fonts/CSSTest/csstest-basic-regular.ttf"), 0, names,
                    "CSSTest Basic", 400, false, 5)), Locale.ENGLISH);
            return new Resources(r, withAhem(r, text), ctx, false);
        }

        private static FontResolver withAhem(Path root, SystemFonts base) {
            Path ahem = root.resolve("fonts/Ahem.ttf");
            return Files.isRegularFile(ahem) ? base.withFaces(List.of(new SystemFonts.Face(ahem, 0, Set.of("ahem"), "Ahem", 400, false, 5))) : base;
        }

        /** 木の根からの相対のパスの文書を描く（前の文書の {@code @font-face} は消してから）。 */
        Pixmap render(String rel) throws IOException {
            return drawn(rel).pixmap();
        }

        WptReftestRatchetTest.Drawn drawn(String rel) throws IOException {
            if (webFonts) WebFonts.shared().clear();
            return WptReftestRatchetTest.drawn(WptTreeDocument.load(root, rel), fonts, images);
        }
    }

    /** 木の画像の読み手 {@code tree} に、別の出所の WPT のサーバーの URL（{@link WptTreeDocument#pathOfOtherOrigin}）を足す（URL は変えずに引く）。 */
    private record TreeImages(ImageProvider tree) implements ImageProvider {
        private static String local(String src) {
            String p = WptTreeDocument.pathOfOtherOrigin(src);
            return p != null ? p : src;
        }

        @Override
        public Image load(String src, int boxW, int boxH) { return tree.load(local(src), boxW, boxH); }

        @Override
        public Image load(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item, int boxW, int boxH) {
            return WptTreeDocument.pathOfOtherOrigin(item.text()) != null ? load(item.text(), boxW, boxH) : tree.load(item, boxW, boxH);
        }

        @Override
        public int[] intrinsicSize(String src) { return tree.intrinsicSize(local(src)); }

        @Override
        public io.github.bulixengine.core.l2_document.svg.SvgImage svg(String src) { return tree.svg(local(src)); }
    }

    public static Verdict judge(Resources res, String kind, String test) throws IOException {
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
     * 無ければ合格。合わなければ次の候補へ。描いた画素は文書ごとに覚える。参照どうしが指し合う輪（{@code a != b != c != a}）は wptrunner の
     * {@code ReftestTest.from_manifest} と同じく、同じ 2 つの文書を同じ関係で比べる組（{@link #comparison}）を 2 度目からは辿らずに断つ
     * （以前は 32 手で打ち切って不合格にし、css-text/text-align の {@code *-last-*} 20 本が全て落ちた。BX-345 ⑫）。
     */
    private static Verdict reftest(Resources res, String test) throws IOException {
        Map<String, WptReftestRatchetTest.Drawn> drawn = new java.util.HashMap<>();
        Map<String, String> sources = new java.util.HashMap<>();
        Deque<String[]> stack = new ArrayDeque<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<String[]> top = unseen(test, refs(source(res, test, sources), test), seen);
        for (int i = top.size() - 1; i >= 0; i--) stack.push(new String[]{test, top.get(i)[0], top.get(i)[1]});
        Verdict last = Verdict.MISMATCH;
        int steps = 0;
        while (!stack.isEmpty() && steps++ < 32) {
            String[] s = stack.pop();
            if (!Files.isRegularFile(res.root.resolve(s[1]))) continue;
            WptReftestRatchetTest.Drawn a = drawn.computeIfAbsent(s[0], k -> renderUnchecked(res, k));
            WptReftestRatchetTest.Drawn b = drawn.computeIfAbsent(s[1], k -> renderUnchecked(res, k));
            Verdict v = s[2].equals("==")
                    ? WptReftestRatchetTest.compare(a.pixmap(), b.pixmap(), fuzzy(res, test, s, sources))
                    : WptReftestRatchetTest.compareMismatch(a.pixmap(), b.pixmap());
            last = v;
            if (v != Verdict.PASS) continue;
            List<String[]> next = unseen(s[1], refs(source(res, s[1], sources), s[1]), seen);
            // 参照が描くはずの箱を描いていなければ当てにならない: 合ったなら説明の文だけで合った疑い、違ったなら空振り（BX-324）
            if (next.isEmpty()) return WptReftestRatchetTest.paintedAsRequested(b) ? Verdict.PASS : Verdict.SUSPECT;
            for (int i = next.size() - 1; i >= 0; i--) stack.push(new String[]{s[1], next.get(i)[0], next.get(i)[1]});
        }
        return last == Verdict.PASS ? Verdict.MISMATCH : last;
    }

    /** {@code from} の参照のうち、まだ辿っていない比べる組のもの（辿ったことにする）。 */
    private static List<String[]> unseen(String from, List<String[]> refs, java.util.Set<String> seen) {
        List<String[]> out = new ArrayList<>(refs.size());
        for (String[] r : refs) if (seen.add(comparison(from, r[0], r[1]))) out.add(r);
        return out;
    }

    /** 比べる組の鍵: 関係と、順に依らない 2 つの文書。 */
    static String comparison(String a, String b, String relation) {
        return a.compareTo(b) <= 0 ? relation + ' ' + a + ' ' + b : relation + ' ' + b + ' ' + a;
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

    private static WptReftestRatchetTest.Drawn renderUnchecked(Resources res, String rel) {
        try {
            return res.drawn(rel);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
