package io.github.bulixengine.bench;

import io.github.bulixengine.core.StartupVerdict;
import io.github.bulixengine.core.StartupVerdict.State;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 起動の検査: 新しい JVM の起動から初回フレームまでと、続く {@value StartupProbe#FRAMES} フレームの合計が、基準の版より遅くなっていないか。
 *
 * <p>{@code costGate} と {@code memoryAndLatencyGate} は温まった後か、量だけを見るので、起動が遅くなっても気づけない（rc.12 で約 40 ms 増えたのを
 * 見つけられなかった）。ここでは暖機をせず、ワーカーの数・OS の書体・ソフトウェア描画という利用者と同じ既定の条件で {@link StartupProbe} を動かす。</p>
 *
 * <p>時間の絶対値は機械と時間帯で変わるので、公開済みの基準の版の JAR と今の JAR を 1 組ずつ交互に起動し、比だけを見る（決め方は
 * {@link StartupVerdict}）。基準の版は毎回の公開で進めず、表 {@code startup-baseline.txt} に固定する。進めると、少しずつの悪化が積もっても見えない。
 * 今の版が速くなったら、上限の比を下げるか、基準の版を進める。</p>
 *
 * <pre>
 * ./gradlew :core:startupGate                                   判定（赤なら終了コード 1）
 * ./gradlew :core:startupGate -Pstartup.base=2.0.0-rc.12        別の公開版と比べる（同じ上限の比で判定する）
 * </pre>
 */
public final class StartupGateMain {
    private static final Path BASELINE = Path.of("core/src/bench-crossengine/startup-baseline.txt");
    private static final Path WORK = Path.of("core/build/startup");

    private StartupGateMain() { }

    /** 1 行の検査: 文書 {@code doc} の測る項目 {@code metric}（{@link StartupProbe} の出力の名前）と、上限の比。 */
    private record Row(String doc, String metric, double limit) {}

    public static void main(String[] args) throws Exception {
        Path base = Path.of(System.getProperty("startup.baseJar")), now = Path.of(System.getProperty("startup.nowJar"));
        String version = System.getProperty("startup.baseVersion");
        Map<String, List<Row>> rows = new LinkedHashMap<>();
        for (String line : Files.readAllLines(BASELINE)) {
            String[] f = line.trim().split("\\s+");
            if (line.isBlank() || line.startsWith("#")) continue;
            if (f[0].equals("base")) {
                if (f[1].equals(version) && !f[2].equals(sha256(base))) throw new IllegalStateException("基準の JAR が記録と違う: " + base);
            } else {
                rows.computeIfAbsent(f[0], k -> new ArrayList<>()).add(new Row(f[0], f[1], Double.parseDouble(f[2])));
            }
        }
        List<String> failures = new ArrayList<>(), unsure = new ArrayList<>();
        for (var e : rows.entrySet()) check(e.getKey(), e.getValue(), base, now, version, failures, unsure);
        if (!unsure.isEmpty()) System.out.println("STARTUPGATE UNSURE（上限を超えたが、揺れが大きく遅いと言い切れない。機械を空けて測り直す）: " + String.join("、", unsure));
        if (failures.isEmpty()) {
            System.out.println("STARTUPGATE OK（基準 " + version + "）");
            return;
        }
        System.out.println("STARTUPGATE FAILED（基準 " + version + " より遅い）");
        for (String f : failures) System.out.println("  " + f);
        System.exit(1);
    }

    private static void check(String doc, List<Row> rows, Path base, Path now, String version, List<String> failures, List<String> unsure)
            throws IOException, InterruptedException {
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
                        StartupVerdict.median(before.get(r)), StartupVerdict.median(after.get(r)), StartupVerdict.median(ratios.get(r)), r.limit(), ratios.get(r).size());
                System.out.println(s + " " + line);
                if (s == State.FAIL) failures.add(line);
                if (s == State.UNSURE) unsure.add(line);
            }
        }
    }

    /** エンジンの JAR {@code engine} で {@link StartupProbe} を 1 回動かし、測った項目を返す。 */
    private static Map<String, Double> run(Path engine, Path html, String side) throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(Path.of(System.getProperty("java.home"), "bin", "java").toString(), "-Xmx1g", "-cp",
                String.join(File.pathSeparator, System.getProperty("startup.probe"), engine.toString(), System.getProperty("startup.libs")),
                StartupProbe.class.getName(), html.toString());
        // 書体の目録は版ごとに分ける（形式の違う版どうしが書き換え合うと、毎回全ての書体を読み直す）
        String cache = Files.createDirectories(WORK.resolve(side)).toAbsolutePath().toString();
        pb.environment().put("LOCALAPPDATA", cache);
        pb.environment().put("XDG_CACHE_HOME", cache);
        Process p = pb.redirectErrorStream(true).start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int code = p.waitFor();
        String line = out.lines().filter(l -> l.startsWith("STARTUP ")).findFirst().orElse(null);
        if (code != 0 || line == null) throw new IllegalStateException(engine + " の計測に失敗（終了コード " + code + "）:\n" + out);
        Map<String, Double> fields = new LinkedHashMap<>();
        for (String f : line.substring("STARTUP ".length()).split(" ")) fields.put(f.substring(0, f.indexOf('=')), Double.parseDouble(f.substring(f.indexOf('=') + 1)));
        return fields;
    }

    private static String sha256(Path file) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(file)));
    }
}
