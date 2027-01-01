package io.github.bulixengine.benchmark.regression_gates.start_up;

import io.github.bulixengine.benchmark.Median;
import io.github.bulixengine.benchmark.ChildJvm;
import io.github.bulixengine.benchmark.regression_gates.start_up.StartupLimits.Row;
import io.github.bulixengine.benchmark.regression_gates.start_up.StartupVerdict.State;
import io.github.bulixengine.benchmark.workloads.Workloads;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 基準の版 {@code base} と今の版 {@code now} を 1 組ずつ起動し、比の並びが決まるまで続ける（決め方は {@link StartupVerdict}）。 */
public final class StartupComparison {
    private static final Path WORK = Path.of("core/build/startup");

    private final String version;
    private final Path base, now;
    private final String built = System.getProperty("startup.probe"), old;
    private final List<String> failures = new ArrayList<>(), unsure = new ArrayList<>();

    public StartupComparison(String version, Path base, Path now) throws IOException {
        this.version = version;
        this.base = base;
        this.now = now;
        this.old = ProbeForBase.classpath(base, built, WORK.resolve("probe-for-base"));
    }

    /** 文書 {@code doc} を、全ての項目の合否が決まるまで交互に起動する。 */
    public void compare(String doc, List<Row> rows) throws IOException, InterruptedException {
        Files.createDirectories(WORK);
        Path html = Files.writeString(WORK.resolve(doc + ".html"), Workloads.html(doc));
        run(base, html, "base"); // 書体の目録を作らせ、ファイルを OS のキャッシュに載せる
        run(now, html, "now");
        Map<Row, List<Double>> ratios = new LinkedHashMap<>(), before = new LinkedHashMap<>(), after = new LinkedHashMap<>();
        for (Row r : rows) for (var m : List.of(ratios, before, after)) m.put(r, new ArrayList<>());
        Map<Row, State> states = new LinkedHashMap<>();
        for (int round = 0; states.size() < rows.size(); round++) {
            boolean baseFirst = round % 2 == 0; // 先に動かした側だけが得や損をしないよう、順も交互に
            Map<String, Double> a = baseFirst ? run(base, html, "base") : null;
            Map<String, Double> b = run(now, html, "now");
            if (a == null) a = run(base, html, "base");
            for (Row r : rows) {
                if (states.containsKey(r)) continue;
                double x = Objects.requireNonNull(a.get(r.metric()), r.metric()), y = Objects.requireNonNull(b.get(r.metric()), r.metric());
                before.get(r).add(x);
                after.get(r).add(y);
                ratios.get(r).add(y / x);
                State s = StartupVerdict.judge(ratios.get(r), r.limit());
                if (s == State.MORE) continue;
                states.put(r, s);
                String line = String.format("%s %s: %s %.0f ms → 今 %.0f ms、比の中央値 %.3f（上限 %.2f、%d 組）", doc, r.metric(), version,
                        Median.of(before.get(r)), Median.of(after.get(r)), Median.of(ratios.get(r)), r.limit(), ratios.get(r).size());
                System.out.println(s + " " + line);
                if (s == State.FAIL) failures.add(line);
                if (s == State.UNSURE) unsure.add(line);
            }
        }
    }

    /** エンジンの JAR {@code engine} で {@link StartupProbe} を 1 回動かし、測った項目を返す。 */
    private Map<String, Double> run(Path engine, Path html, String side) throws IOException, InterruptedException {
        ProcessBuilder child = new ProcessBuilder(ChildJvm.command(List.of("-Xmx1g"),
                String.join(File.pathSeparator, engine.equals(base) ? old : built, engine.toString(), System.getProperty("startup.libs")), StartupProbe.class, html.toString()));
        // 書体の目録は版ごとに分ける（形式の違う版どうしが書き換え合うと、毎回全ての書体を読み直す）
        String cache = Files.createDirectories(WORK.resolve(side)).toAbsolutePath().toString();
        child.environment().put("LOCALAPPDATA", cache);
        child.environment().put("XDG_CACHE_HOME", cache);
        Map<String, Double> fields = new LinkedHashMap<>();
        ChildJvm.fields(ChildJvm.result(child, "STARTUP ", line -> { })).forEach((name, value) -> fields.put(name, Double.parseDouble(value)));
        return fields;
    }

    /** 結果を知らせる。遅いと言い切れる行が無ければ true。 */
    public boolean report() {
        if (!unsure.isEmpty()) System.out.println("STARTUPGATE UNSURE（上限を超えたが、揺れが大きく遅いと言い切れない。機械を空けて測り直す）: " + String.join("、", unsure));
        if (failures.isEmpty()) {
            System.out.println("STARTUPGATE OK（基準 " + version + "）");
            return true;
        }
        System.out.println("STARTUPGATE FAILED（基準 " + version + " より遅い）");
        for (String f : failures) System.out.println("  " + f);
        return false;
    }
}
