import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.Stream;

/**
 * WPT の全ての頁（{@code css/} の下の試験と参照の両方）を、前の版と今の作業ツリーで 1 枚ずつ描き、画素・配置・当たり判定が違う頁を挙げる
 * （計画書 §2.3 の「機能を足したら、必ず鍵を見直す」の、全件の取り直し）。
 *
 * <p>実行（リポジトリ直下から。WPT の木の用意は {@code scripts/web-platform-tests/SelectWptTiers.java} の説明）:</p>
 * <pre>
 *   java scripts/web-platform-tests/wpt-page-diff/WptPageDiff.java &lt;WPT の木&gt; [--base &lt;コミット&gt;] [--jobs 9] [--every 1] [--only css/css-flexbox] [--keep]
 * </pre>
 * <ul>
 *   <li>{@code --base}: 比べる前の版（既定は {@code HEAD}。コミットの前に、作業ツリーの変更だけを見る）</li>
 *   <li>{@code --jobs}: 版ごとの JVM の数。既定の 9 は、前と今で合わせて 18 本</li>
 *   <li>{@code --every N}: N 頁に 1 頁だけ描く（手早い下見）。{@code --only}: このパスで始まる頁だけ</li>
 *   <li>{@code --keep}: 前の版の worktree と出力を残す。同じ版・同じ頁の 2 回目からは、今の側だけを描く</li>
 * </ul>
 *
 * <p>違う頁があれば終了コード 1（後退とは限らない。1 頁ずつ理由と結びつける）。前と今の要約は、作業フォルダの {@code diff.tsv} に書く。
 * 今の側のクラスは初めに写しを取るので、描いている間に作業ツリーを変えてもよい。</p>
 *
 * <p>分かること: 1 度だけ描いた結果の違い。<b>変更の後に古い結果が残る誤り（鍵の漏れ）は、ここでは見つからない。</b></p>
 */
public final class WptPageDiff {
    private static final int HUNG = 3;
    private static final boolean WINDOWS = System.getProperty("os.name").toLowerCase(Locale.ROOT).contains("win");

    public static void main(String[] args) throws Exception {
        if (args.length == 0) throw new IllegalArgumentException("WPT の木を渡す（使い方はこのファイルの先頭）");
        Path wpt = Path.of(args[0]).toAbsolutePath().normalize(), repo = Path.of("").toAbsolutePath();
        String base = "HEAD", only = "css/";
        int jobs = 9, every = 1;
        boolean keep = false;
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--base" -> base = args[++i];
                case "--jobs" -> jobs = Integer.parseInt(args[++i]);
                case "--every" -> every = Integer.parseInt(args[++i]);
                case "--only" -> only = args[++i];
                case "--keep" -> keep = true;
                default -> throw new IllegalArgumentException("知らない引数: " + args[i]);
            }
        }
        if (!Files.isRegularFile(repo.resolve("core/build.gradle"))) throw new IllegalStateException("リポジトリの直下から実行する");
        String commit = output(repo, "git", "rev-parse", "--short=12", base + "^{commit}").strip();
        List<String> pages = pages(wpt, only, every);
        if (pages.isEmpty()) throw new IllegalStateException("頁が無い: " + wpt + " の " + only);
        int jobs0 = jobs;
        Path work = Path.of(System.getProperty("java.io.tmpdir"), "bulix-page-diff-" + commit);
        Path tree = work.resolve("tree"), old = work.resolve("old"), now = work.resolve("now");
        System.out.println("前の版 " + commit + "・頁 " + pages.size() + "・作業フォルダ " + work);

        String stamp = pages.size() + " " + Integer.toHexString(pages.hashCode()) + " " + wpt + " " + jobs;
        boolean reuse = Files.isRegularFile(old.resolve("done.txt")) && Files.readString(old.resolve("done.txt")).equals(stamp);
        // 2 つの版の木は別なので、ビルドは同時に進める
        List<Callable<List<Callable<Void>>>> sides = new ArrayList<>();
        if (!reuse) {
            if (!Files.isDirectory(tree)) run(repo, "git", "worktree", "add", "--detach", tree.toString(), commit);
            clear(old);
            sides.add(() -> side(old, tree, repo, wpt, pages, jobs0, false));
        }
        clear(now);
        sides.add(() -> side(now, repo, repo, wpt, pages, jobs0, true));

        List<Callable<Void>> runs = new ArrayList<>();
        ExecutorService pool = Executors.newCachedThreadPool();
        long t0;
        try {
            for (Future<List<Callable<Void>>> f : pool.invokeAll(sides)) runs.addAll(f.get());
            t0 = System.currentTimeMillis();
            for (Future<Void> f : pool.invokeAll(runs)) f.get();
        } finally {
            pool.shutdown();
        }
        System.out.println("描いた時間 " + (System.currentTimeMillis() - t0) / 1000 + " 秒" + (reuse ? "（前の版は残してあった出力）" : ""));
        Files.writeString(old.resolve("done.txt"), stamp);

        int different = compare(read(old, jobs), read(now, jobs), pages, work.resolve("diff.tsv"));
        if (!keep) {
            clear(old);
            if (Files.isDirectory(tree)) run(repo, "git", "worktree", "remove", "--force", tree.toString());
        }
        clear(now);
        System.exit(different == 0 ? 0 : 1);
    }

    private static List<String> pages(Path wpt, String only, int every) throws IOException {
        List<String> all;
        try (Stream<Path> s = Files.walk(wpt.resolve("css"))) {
            all = s.filter(Files::isRegularFile).map(p -> wpt.relativize(p).toString().replace(File.separatorChar, '/'))
                    .filter(p -> p.startsWith(only) && p.matches(".*\\.(html|htm|xht|xhtml)")).sorted().toList();
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < all.size(); i += every) out.add(all.get(i));
        return out;
    }

    /** 1 つの版を描く JVM の列。頁は 1 つずつ飛ばして配る（重い頁が 1 本に固まらない）。 */
    private static List<Callable<Void>> side(Path out, Path tree, Path repo, Path wpt, List<String> pages, int jobs, boolean snapshot) throws Exception {
        Files.createDirectories(out);
        Path list = out.resolve("classpath.txt"), init = repo.resolve("scripts/web-platform-tests/wpt-page-diff/classpath.init.gradle");
        run(tree, tree.resolve(WINDOWS ? "gradlew.bat" : "gradlew").toString(), "-q", "-I", init.toString(), ":core:pageDiffClasspath", "-PpageDiff.out=" + list);
        List<String> cp = new ArrayList<>();
        for (String e : Files.readAllLines(list)) if (!e.isBlank()) cp.add(snapshot ? copy(Path.of(e), tree, out.resolve("cp" + cp.size())) : e);
        Path classes = Files.createDirectories(out.resolve("classes"));
        Path own = tree.resolve("scripts/web-platform-tests/wpt-page-diff/PageDump.java");
        Path source = Files.isRegularFile(own) ? own : repo.resolve("scripts/web-platform-tests/wpt-page-diff/PageDump.java");
        Path argFile = out.resolve("javac.txt");
        Files.writeString(argFile, "-encoding UTF-8 -nowarn -proc:none -d " + quote(classes.toString()) + " -cp " + quote(String.join(File.pathSeparator, cp)) + " " + quote(source.toString()));
        run(tree, tool("javac"), "@" + argFile);
        cp.add(0, classes.toString());
        Path javaArgs = out.resolve("java.txt");
        Files.writeString(javaArgs, "-Xmx1g -XX:+UseSerialGC -Dfile.encoding=UTF-8 -Dbulix.threads=1 -cp " + quote(String.join(File.pathSeparator, cp)));
        List<Callable<Void>> runs = new ArrayList<>();
        for (int j = 0; j < jobs; j++) {
            Path mine = out.resolve("pages" + j + ".txt"), tsv = out.resolve("out" + j + ".tsv");
            List<String> share = new ArrayList<>();
            for (int i = j; i < pages.size(); i += jobs) share.add(pages.get(i));
            Files.write(mine, share, StandardCharsets.UTF_8);
            runs.add(() -> {
                int code;
                do {
                    code = start(tree, tool("java"), "@" + javaArgs, "io.github.bulixengine.wpt.PageDump", wpt.toString(), mine.toString(), tsv.toString()).waitFor();
                } while (code == HUNG);
                if (code != 0) throw new IllegalStateException("描く JVM が終了コード " + code + " で終わった: " + tsv);
                return null;
            });
        }
        return runs;
    }

    /** ビルドの出力だけを写す（依存の JAR はそのまま使う）。 */
    private static String copy(Path entry, Path tree, Path to) throws IOException {
        if (!entry.startsWith(tree)) return entry.toString();
        if (Files.isRegularFile(entry)) to = to.resolveSibling(to.getFileName() + ".jar");
        Path target = to;
        try (Stream<Path> s = Files.walk(entry)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                Path q = p.equals(entry) ? target : target.resolve(entry.relativize(p).toString());
                if (Files.isDirectory(p)) Files.createDirectories(q);
                else Files.copy(p, q, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return target.toString();
    }

    private static Map<String, String[]> read(Path dir, int jobs) throws IOException {
        Map<String, String[]> m = new HashMap<>();
        for (int j = 0; j < jobs; j++) {
            for (String l : Files.readAllLines(dir.resolve("out" + j + ".tsv"))) {
                String[] p = l.split("\t", -1);
                m.put(p[0], p);
            }
        }
        return m;
    }

    private static int compare(Map<String, String[]> a, Map<String, String[]> b, List<String> pages, Path report) throws IOException {
        String[] what = {"", "画素", "配置", "当たり判定"};
        Map<String, List<String>> diff = new LinkedHashMap<>();
        for (int k = 1; k < what.length; k++) diff.put(what[k], new ArrayList<>());
        List<String> lines = new ArrayList<>(List.of("頁\t違い\t前\t今")), missing = new ArrayList<>();
        int errA = 0, errB = 0, different = 0;
        for (String p : pages) {
            String[] x = a.get(p), y = b.get(p);
            if (x == null || y == null) {
                missing.add(p);
                continue;
            }
            if (failed(x)) errA++;
            if (failed(y)) errB++;
            List<String> kinds = new ArrayList<>();
            for (int k = 1; k < what.length; k++) {
                if (x[k].equals(y[k])) continue;
                kinds.add(what[k]);
                diff.get(what[k]).add(p);
            }
            if (kinds.isEmpty()) continue;
            different++;
            lines.add(p + "\t" + String.join("・", kinds) + "\t" + String.join(" ", List.of(x).subList(1, 4)) + "\t" + String.join(" ", List.of(y).subList(1, 4)));
        }
        if (!missing.isEmpty()) throw new IllegalStateException("描かれなかった頁が " + missing.size() + " ある: " + missing.subList(0, Math.min(5, missing.size())));
        Files.write(report, lines, StandardCharsets.UTF_8);
        diff.forEach((k, v) -> System.out.println(k + "の違い " + v.size() + (v.isEmpty() ? "" : " " + v.subList(0, Math.min(20, v.size())))));
        System.out.println("描けなかった頁（例外か 25 秒超）: 前 " + errA + "・今 " + errB);
        System.out.println("違う頁 " + different + " / " + pages.size() + "（一覧 " + report + "）");
        return different;
    }

    private static boolean failed(String[] row) {
        return row[1].startsWith("ERR") || row[1].equals("HANG");
    }

    private static String tool(String name) {
        return Path.of(System.getProperty("java.home"), "bin", name).toString();
    }

    private static String quote(String s) {
        return '"' + s.replace("\\", "\\\\") + '"';
    }

    private static Process start(Path dir, String... cmd) throws IOException {
        return new ProcessBuilder(cmd).directory(dir.toFile()).inheritIO().start();
    }

    private static void run(Path dir, String... cmd) throws Exception {
        int code = start(dir, cmd).waitFor();
        if (code != 0) throw new IllegalStateException("終了コード " + code + ": " + String.join(" ", cmd));
    }

    private static String output(Path dir, String... cmd) throws Exception {
        Process p = new ProcessBuilder(cmd).directory(dir.toFile()).redirectError(ProcessBuilder.Redirect.INHERIT).start();
        String s = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != 0) throw new IllegalStateException("終了コードが 0 でない: " + String.join(" ", cmd));
        return s;
    }

    /** 自分の作業フォルダの中だけを消す。 */
    private static void clear(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return;
        if (!dir.getParent().getFileName().toString().startsWith("bulix-page-diff-")) throw new IllegalStateException("作業フォルダの外: " + dir);
        try (Stream<Path> s = Files.walk(dir)) {
            for (Path p : s.sorted(java.util.Comparator.reverseOrder()).toList()) Files.delete(p);
        }
    }
}
