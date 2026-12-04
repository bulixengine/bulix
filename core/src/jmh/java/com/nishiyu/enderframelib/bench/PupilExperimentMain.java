package com.nishiyu.enderframelib.bench;

import com.nishiyu.enderframelib.api.EnderEngine;
import com.nishiyu.enderframelib.api.PupilScenario;
import com.nishiyu.enderframelib.api.WebViewSurface;
import com.nishiyu.enderframelib.api.dom.DOMRect;
import com.nishiyu.enderframelib.api.dom.Document;
import com.nishiyu.enderframelib.api.testing.InputScript;
import com.nishiyu.enderframelib.api.testing.Sampling;
import com.nishiyu.enderframelib.api.testing.UiDiff;
import com.nishiyu.enderframelib.api.testing.UiSweep;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * PX/27 の瞳孔の頁（{@link PupilScenario}）の実測。Chrome 側は {@code core/src/bench-crossengine/px27/}（{@code replay.js}・{@code run-vrt.js}、{@code PAGE=pupil}）。
 * <pre>
 *   ./gradlew :core:profile -Pprofile.main=com.nishiyu.enderframelib.bench.PupilExperimentMain -Pprofile.args="curve 1 1500 base motion"
 * </pre>
 * <ul>
 *   <li>{@code curve <stepMs> <endMs> <版…>}: 中心の例の台本で、瞳孔の拡大率（{@code #pupil} の境界の矩形の幅 / 60px）を刻みごとに出す（図 1 のデータ）</li>
 *   <li>{@code vrt <R> <D> <threads>}: 評価の台本で base どうしを R 回・4 つの版を D 回 {@link UiDiff} で比べる（Playwright の run-vrt.js の対）</li>
 *   <li>{@code det <eval|central> <stepMs> <endMs> <runs> <threads> <burners>}: 同じ版を並列で流し、画素と状態の軌跡がいくつに分かれたか</li>
 *   <li>{@code marks <dir>}: 中心の例（base と motion・31 標本）と評価の台本（4 つの版・51 標本）の報告を {@code <dir>/<版>} に書き、層ごと・標本ごとの差の有無を
 *       {@code MARKS <台本> <版> <層> 0101…} の行で、報告の文を {@code REPORT} の後に出す（図 4・図 5 のデータ）</li>
 *   <li>{@code resolve <刻み,…> <版,…>}: 中心の例の台本で base と各版を刻みごとに {@link UiDiff} で比べ、層ごとの最初の差の時刻と標本の数を出す</li>
 *   <li>{@code hold <刻み,…>}: 止めるボタンの台本（{@link PupilScenario#holdScript}）で hold と holdbug、hold どうしを刻みごとに比べ、50 ms おきの
 *       瞳孔の拡大率（{@code CURVE} 行）を出す。{@code det hold …} は hold の版の軌跡の分かれ方</li>
 * </ul>
 */
public final class PupilExperimentMain {
    private PupilExperimentMain() {}

    public static void main(String[] args) throws Exception {
        switch (args.length > 0 ? args[0] : "curve") {
            case "curve" -> curve(Integer.parseInt(args[1]), Integer.parseInt(args[2]), Arrays.copyOfRange(args, 3, args.length));
            case "vrt" -> vrt(Integer.parseInt(args[1]), Integer.parseInt(args[2]), Integer.parseInt(args[3]));
            case "det" -> det(args[1], Integer.parseInt(args[2]), Integer.parseInt(args[3]), Integer.parseInt(args[4]),
                    Integer.parseInt(args[5]), Integer.parseInt(args[6]));
            case "resolve" -> resolve(args[1].split(","), args[2].split(","));
            case "hold" -> hold(args[1].split(","));
            case "marks" -> marks(java.nio.file.Path.of(args[1]));
            case "sweep" -> sweep(args[1], Long.parseLong(args[2]), Long.parseLong(args[3]), Long.parseLong(args[4]), Integer.parseInt(args[5]));
            default -> throw new IllegalArgumentException(args[0]);
        }
        System.exit(0);
    }

    static Sampling sampling(int stepMs, int endMs) {
        return new Sampling(stepMs, endMs, Math.min(16, stepMs)); // 刻みが 16 ms より細かければ、標本ごとに 1 フレーム
    }

    // ---- curve ----

    private static void curve(int stepMs, int endMs, String[] variants) {
        List<List<String>> cols = new ArrayList<>();
        for (String v : variants) cols.add(trajectory(v, PupilScenario.centralScript(), sampling(stepMs, endMs), false).pupil());
        System.out.println("t," + String.join(",", variants));
        for (int i = 0; i < cols.get(0).size(); i++) {
            StringBuilder sb = new StringBuilder().append((long) i * stepMs);
            for (List<String> c : cols) sb.append(',').append(c.get(i));
            System.out.println(sb);
        }
    }

    // ---- sweep ----

    /**
     * 入力の時刻の掃引（光を消す時刻を from〜to ms・step ms おき。標本は sampleStep ms おき・0〜2500 ms）: base と版、base どうし（空のはず）を流し、
     * 違いが出た入力の時刻の範囲・かかった時間と、入力の時刻ごとの層の印（MAP 行。図の元）を出す。
     */
    private static void sweep(String variant, long from, long to, long step, int sampleStep) {
        Sampling s = Sampling.every(sampleStep, 2500);
        UiSweep.between(PupilScenario.uiCase("base"), PupilScenario.uiCase(variant), PupilScenario::toggleScript, from, from + 23 * step, step, s); // 温める
        for (String v : List.of(variant, "base")) {
            long t0 = System.nanoTime();
            UiSweep sw = UiSweep.between(PupilScenario.uiCase("base"), PupilScenario.uiCase(v), PupilScenario::toggleScript, from, to, step, s);
            double wall = (System.nanoTime() - t0) / 1e6;
            StringBuilder ranges = new StringBuilder();
            for (UiSweep.Range r : sw.ranges(UiDiff.Layer.PIXELS)) ranges.append(ranges.isEmpty() ? "" : ",").append('"').append(r.fromMs()).append('-').append(r.toMs()).append('"');
            long differing = sw.cells().stream().filter(c -> !c.diff().isEmpty()).count();
            System.out.printf(Locale.ROOT, "RESULT {\"sweep\":\"base-vs-%s\",\"inputTimes\":%d,\"samplesEach\":%d,\"differing\":%d,\"pixelRanges\":[%s],\"wallMs\":%.0f,\"threads\":%d}%n",
                    v, sw.cells().size(), s.count(), differing, ranges, wall, Runtime.getRuntime().availableProcessors());
            if (v.equals("base")) continue;
            for (UiSweep.Cell c : sw.cells()) {
                StringBuilder sb = new StringBuilder("MAP ").append(c.inputAtMs());
                for (UiDiff.Layer layer : List.of(UiDiff.Layer.STYLE, UiDiff.Layer.GEOMETRY, UiDiff.Layer.PIXELS)) {
                    List<Long> t = c.diff().differingAtMs(layer);
                    sb.append(' ').append(layer).append(' ').append(t.isEmpty() ? "-" : t.get(0) + ".." + t.get(t.size() - 1) + "x" + t.size());
                }
                System.out.println(sb);
            }
            System.out.println("REPORT\n" + sw.report());
        }
    }

    // ---- vrt ----

    private static void vrt(int r, int d, int threads) throws Exception {
        InputScript script = PupilScenario.evalScript();
        Sampling s = Sampling.every(50, 2500);
        UiDiff.between(PupilScenario.uiCase("base"), PupilScenario.uiCase("base"), script, s); // 温める
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            for (String v : List.of("base", "layout", "motion", "text", "refactor")) {
                int n = "base".equals(v) ? r : d;
                List<Future<UiDiff>> fs = new ArrayList<>();
                long t0 = System.nanoTime();
                for (int i = 0; i < n; i++) fs.add(pool.submit(() -> UiDiff.between(PupilScenario.uiCase("base"), PupilScenario.uiCase(v), script, s)));
                List<UiDiff> diffs = new ArrayList<>();
                for (Future<UiDiff> f : fs) diffs.add(f.get());
                double msPerRun = (System.nanoTime() - t0) / 1e6 * threads / n;
                long differing = diffs.stream().filter(x -> !x.isEmpty()).count();
                long pixel = diffs.stream().filter(x -> x.finding(UiDiff.Layer.PIXELS).isPresent()).count();
                long distinct = diffs.stream().map(UiDiff::report).distinct().count();
                UiDiff one = diffs.get(0);
                System.out.printf(Locale.ROOT, "RESULT {\"variant\":\"%s\",\"runs\":%d,\"anyLayer\":%d,\"pixels\":%d,\"distinctReports\":%d,\"msPerRun\":%.0f,\"summary\":\"%s\"}%n",
                        v, n, differing, pixel, distinct, msPerRun, String.join(" ", one.summary()));
                if (!one.isEmpty()) System.out.println("REPORT " + v + "\n" + one.report());
            }
        } finally {
            pool.shutdownNow();
        }
    }

    // ---- det ----

    private static void det(String which, int stepMs, int endMs, int runs, int threads, int burners) throws Exception {
        InputScript script = switch (which) {
            case "central" -> PupilScenario.centralScript();
            case "hold" -> PupilScenario.holdScript();
            default -> PupilScenario.evalScript();
        };
        String variant = "hold".equals(which) ? "hold" : "base";
        Sampling s = sampling(stepMs, endMs);
        trajectory(variant, script, s, true); // 温める
        List<Thread> burn = new ArrayList<>();
        for (int i = 0; i < burners; i++) {
            Thread t = new Thread(() -> { long x = 0; while (!Thread.currentThread().isInterrupted()) x += x * 31 + 7; });
            t.setDaemon(true);
            t.start();
            burn.add(t);
        }
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<Trajectory>> fs = new ArrayList<>();
        long t0 = System.nanoTime();
        for (int i = 0; i < runs; i++) fs.add(pool.submit(() -> trajectory(variant, script, s, true)));
        Map<String, Integer> groups = new LinkedHashMap<>();
        for (Future<Trajectory> f : fs) groups.merge(f.get().key(), 1, Integer::sum);
        double ms = (System.nanoTime() - t0) / 1e6;
        pool.shutdown();
        burn.forEach(Thread::interrupt);
        System.out.printf(Locale.ROOT, "RESULT {\"script\":\"%s\",\"stepMs\":%d,\"endMs\":%d,\"samples\":%d,\"runs\":%d,\"threads\":%d,\"burners\":%d,"
                        + "\"trajectories\":%d,\"groups\":%s,\"wallMs\":%.0f,\"cores\":%d}%n",
                which, stepMs, endMs, s.count(), runs, threads, burners, groups.size(), groups.values(), ms, Runtime.getRuntime().availableProcessors());
    }

    // ---- marks ----

    private static void marks(java.nio.file.Path dir) throws Exception {
        marks(dir, "central", "motion", PupilScenario.centralScript(), Sampling.every(50, 1500));
        for (String v : List.of("layout", "motion", "text", "refactor")) marks(dir, "eval", v, PupilScenario.evalScript(), Sampling.every(50, 2500));
    }

    private static void marks(java.nio.file.Path dir, String which, String v, InputScript script, Sampling s) throws Exception {
        java.nio.file.Path out = dir.resolve(which + "-" + v);
        UiDiff d = com.nishiyu.enderframelib.api.testing.UiReport.write(out, PupilScenario.uiCase("base"), PupilScenario.uiCase(v), script, s);
        String html = java.nio.file.Files.readString(out.resolve("index.html"));
        String strip = html.substring(html.indexOf("<table class=\"strip\">"), html.indexOf("</table>"));
        for (UiDiff.Layer layer : UiDiff.Layer.values()) {
            String row = strip.substring(strip.indexOf("<tr><th>" + layer.title() + "</th>"));
            row = row.substring(0, row.indexOf("</tr>"));
            StringBuilder bits = new StringBuilder();
            for (String cell : row.split("<td style=\"background:")) if (cell.startsWith("#")) bits.append(cell.startsWith("#eee") ? '0' : '1');
            System.out.println("MARKS " + which + " " + v + " " + layer.name() + " " + bits);
        }
        System.out.println("REPORT " + which + " " + v + "\n" + d.report() + "\nEND");
    }

    // ---- resolve ----

    private static void resolve(String[] steps, String[] variants) {
        InputScript script = PupilScenario.centralScript();
        for (String st : steps) {
            int step = Integer.parseInt(st);
            Sampling s = sampling(step, 1500);
            for (String v : variants) {
                UiDiff d = UiDiff.between(PupilScenario.uiCase("base"), PupilScenario.uiCase(v), script, s);
                StringBuilder sb = new StringBuilder();
                for (UiDiff.Layer layer : UiDiff.Layer.values()) {
                    var f = d.finding(layer);
                    sb.append(sb.isEmpty() ? "" : ",").append('"').append(layer.name()).append("\":")
                            .append(f.map(x -> "{\"first\":" + x.firstAtMs() + ",\"samples\":" + x.samples() + "}").orElse("null"));
                }
                System.out.printf(Locale.ROOT, "RESULT {\"stepMs\":%d,\"variant\":\"%s\",\"samples\":%d,%s}%n", step, v, s.count(), sb);
            }
        }
    }

    // ---- hold ----

    private static void hold(String[] steps) {
        InputScript script = PupilScenario.holdScript();
        for (String st : steps) {
            int step = Integer.parseInt(st);
            Sampling s = sampling(step, 2500);
            for (String v : List.of("holdbug", "hold")) {
                UiDiff d = UiDiff.between(PupilScenario.uiCase("hold"), PupilScenario.uiCase(v), script, s);
                StringBuilder sb = new StringBuilder();
                for (UiDiff.Layer layer : UiDiff.Layer.values()) {
                    var f = d.finding(layer);
                    sb.append(sb.isEmpty() ? "" : ",").append('"').append(layer.name()).append("\":")
                            .append(f.map(x -> "{\"first\":" + x.firstAtMs() + ",\"samples\":" + x.samples() + "}").orElse("null"));
                }
                System.out.printf(Locale.ROOT, "RESULT {\"stepMs\":%d,\"compare\":\"hold-vs-%s\",\"samples\":%d,%s}%n", step, v, s.count(), sb);
                if (step == 50 && v.equals("holdbug")) System.out.println("REPORT\n" + d.report());
            }
        }
        List<String> a = trajectory("hold", script, sampling(50, 2500), false).pupil();
        List<String> b = trajectory("holdbug", script, sampling(50, 2500), false).pupil();
        System.out.println("CURVE t,hold,holdbug");
        for (int i = 0; i < a.size(); i++) System.out.println("CURVE " + (i * 50) + "," + a.get(i) + "," + b.get(i));
    }

    // ---- 1 回の再生 ----

    private static String rect(DOMRect r) {
        return String.format(Locale.ROOT, "%.3f,%.3f,%.3f,%.3f", r.x(), r.y(), r.width(), r.height());
    }

    /** 1 回の再生の軌跡: 標本ごとの画素のハッシュと状態をまとめた鍵、瞳孔の拡大率（境界の矩形の幅 / 60px）の列。 */
    record Trajectory(String key, List<String> pupil) {}

    static Trajectory trajectory(String variant, InputScript script, Sampling sampling, boolean pixels) {
        PupilScenario.Version v = PupilScenario.Version.parse(variant);
        List<InputScript.Step> steps = script.steps();
        List<String> pupil = new ArrayList<>();
        long h = 0xcbf29ce484222325L;
        try (WebViewSurface s = EnderEngine.html(v.html()).size(800, 600).systemFonts(false).clearColor(0xFFFFFFFF).manualTime().build()) {
            PupilScenario.wire(s, v.latencyMs(), v.cancels());
            Document dom = s.dom();
            int next = 0;
            for (long t = 0; t <= sampling.endMs(); t += sampling.stepMs()) {
                for (long f = t == 0 ? 0 : t - sampling.stepMs() + sampling.frameMs(); ; f += sampling.frameMs()) {
                    boolean sample = f >= t;
                    long now = sample ? t : f;
                    s.frame(now, sample && pixels);
                    if (sample) {
                        // 本エンジンの getComputedStyle は動いている値を返さない（transform は算出値のまま）ので、動きは境界の矩形で読む
                        DOMRect pr = dom.getElementById("pupil").getBoundingClientRect();
                        String state = rect(pr) + "|" + rect(dom.getElementById("dil").getBoundingClientRect())
                                + "|" + rect(dom.getElementById("lid").getBoundingClientRect())
                                + "|" + dom.getElementById("iris").getAttribute("style")
                                + "|" + dom.getElementById("log").getScrollTop();
                        pupil.add(String.format(Locale.ROOT, "%.4f", pr.width() / 60.0));
                        h = (h ^ state.hashCode()) * 0x100000001b3L;
                        if (pixels) for (int p : s.pixels()) h = (h ^ p) * 0x100000001b3L;
                    }
                    while (next < steps.size() && steps.get(next).atMs() <= now) steps.get(next++).action().accept(s);
                    if (sample) break;
                }
            }
        }
        return new Trajectory(Long.toHexString(h), pupil);
    }
}
