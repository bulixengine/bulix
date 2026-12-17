package com.nishiyu.enderframelib.bench;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * 時間に依らない量（1 フレームのヒープ確保と、経路の回数）で退行を判定する回帰ゲート（ENGINE_REARCHITECTURE_PLAN M0）。
 *
 * <p>時間は同じマシンでも ±10〜15% 揺れ、CI の機械ではさらに揺れるので合否に使えない。確保量と経路の回数は、
 * 新しい JVM・ワーカー 1 本・内蔵の簡易書体・描画なし（{@code null} バックエンド。{@code cpu} の行だけソフトウェア描画）で測れば実行ごとにほぼ同じ値になる。
 * シナリオごとに {@link FineProfileMain} を別の JVM で走らせ、その {@code COST} 行を基準値ファイルと比べる:
 * 経路の回数は完全一致、確保量は ±{@code costgate.tolerance}（既定 5%。小さい値には {@value #ALLOC_SLACK_BYTES} B の余裕）。</p>
 *
 * <pre>
 * ./gradlew :core:costGate                        判定（赤なら終了コード 1）
 * ./gradlew :core:costGate -Pcostgate.update      基準値を書き換える（git diff を目で確認してからコミット）
 * ./gradlew :core:costGate -Pcostgate.jvmArgs="-Dprofile.disable=..."   子 JVM へ引数を足す（ゲートが効くことの確認用）
 * </pre>
 * 確保量が減った場合も赤にする（基準値を更新して、良くなった値を固定するため）。
 */
public final class CostGateMain {
    private CostGateMain() { }

    static final Path BASELINE = Path.of("core/src/bench-crossengine/costgate-baseline.txt");
    static final long ALLOC_SLACK_BYTES = 256;
    /** 基準値の行ごとの allocBytes の許容（%）。Windows と Linux で JIT の違いから確保量が揺れる行にだけ付ける（経路の回数は完全一致のまま）。 */
    static final String ALLOC_TOL_KEY = "allocTol";
    private static final int FRAMES = 600;

    /** 文書・シナリオ［・バックエンド］。バックエンドの既定は null（パイプラインだけ）。cpu 行は名前に {@code " cpu"} が付く。 */
    private static final String[][] RUNS = {
            {"showcase", "idle"}, {"showcase", "hover"}, {"showcase", "text"}, {"showcase", "style"},
            {"showcase", "scroll"}, {"showcase", "inherited"}, {"showcase", "resizeexact"}, {"showcase", "open"},
            {"large-list", "hover"}, {"large-list", "text"}, {"large-list", "style"}, {"large-list", "scroll"},
            {"large-list", "child"}, {"large-list", "fontsize"},
            // 文書の全体（ビューポート）のスクロール（M8-23）: large-list と同じ行を body の直下に置く。内側の箱のスクロール（large-list scroll）と
            // 同じ桁で、行の数（500・4,000）に比例しない
            {"page-list-500", "scroll"}, {"page-list-4000", "scroll"},
            // T1: 行ごとに見た目が違う 500 行（B8a で 2,000 行を調べた問題の再現。同じ仕組みなので子 JVM が速い 500 行で回る）
            {"varied-list-500", "inherited"}, {"varied-list-500", "child"}, {"varied-list-500", "fontsize"},
            // 大量の流れの外の箱（計画書 §4.2。M9-2B）: 幅を変えるたびに 1,000 個を兄弟の層へ通し・子の並びへ差し込み直す（以前は兄弟の数の二乗）
            {"oof-siblings-1000", "resizeexact"},
            // ソフトウェア描画（cpu バックエンド。損傷範囲・タイルのラスタ）。確保量は実行ごとに ±0.1% 以内で安定する
            {"showcase", "hover", "cpu"}, {"showcase", "text", "cpu"}, {"showcase", "style", "cpu"},
            {"showcase", "scroll", "cpu"}, {"large-list", "hover", "cpu"},
            {"large-list", "scroll", "cpu"}, {"page-list-500", "scroll", "cpu"}, {"page-list-4000", "scroll", "cpu"},
            // T2: 同梱の実文書（B12 で差分の経路に乗せたもの）。変化の起きない組み合わせ（hover の規則が無い・(50,50) にスクロールする箱が無い）は除く。
            // 描画なし: 経路の回数と確保量。voidwave の 3 行は B12（部分木の組み直し・sticky を含むスクロールの節）、ほかは文字・ホバーの局所パッチ
            {"voidwave.html", "hover"}, {"voidwave.html", "scroll"}, {"voidwave.html", "text"},
            {"surface_test.html", "hover"}, {"surface_test.html", "scroll"}, {"surface_test.html", "text"},
            {"animation_test.html", "hover"}, {"animation_test.html", "text"},
            {"media_test.html", "text"}, {"hud_test.html", "text"}, {"item_block_test.html", "text"},
            {"machine_ui.html", "scroll"}, {"machine_ui.html", "text"}, {"guidebook", "text"},
            // 開く（解析 + 初回フレーム。B13 の確保量）
            {"voidwave.html", "open"}, {"surface_test.html", "open"}, {"animation_test.html", "open"}, {"media_test.html", "open"},
            {"hud_test.html", "open"}, {"item_block_test.html", "open"}, {"machine_ui.html", "open"}, {"guidebook", "open"},
            // ソフトウェア描画（損傷範囲・タイルのラスタ）。voidwave は常時アニメーションで毎フレーム全面（B10 の残り②）なので、時間の掛かる 3 行のうち 1 行だけ
            {"voidwave.html", "hover", "cpu"},
            {"surface_test.html", "hover", "cpu"}, {"surface_test.html", "scroll", "cpu"}, {"surface_test.html", "text", "cpu"},
            {"animation_test.html", "hover", "cpu"}, {"animation_test.html", "text", "cpu"},
            {"media_test.html", "text", "cpu"}, {"hud_test.html", "text", "cpu"}, {"item_block_test.html", "text", "cpu"},
            {"machine_ui.html", "scroll", "cpu"}, {"machine_ui.html", "text", "cpu"}, {"guidebook", "text", "cpu"},
    };

    public static void main(String[] args) throws Exception {
        boolean update = Boolean.getBoolean("costgate.update");
        double tolerance = Double.parseDouble(System.getProperty("costgate.tolerance", "0.05"));
        String extra = System.getProperty("costgate.jvmArgs", "").trim();
        // -Pcostgate.only=voidwave: 名前にこの文字列を含むシナリオだけ回す（手元の確認用。基準値の書き換えとは併用できない）
        String only = System.getProperty("costgate.only", "").trim();
        if (update && !only.isEmpty()) throw new IllegalArgumentException("costgate.only と costgate.update は併用できない（基準値の行が欠ける）");

        // 子 JVM を同時に何本走らせるか（-Pcostgate.parallel=N。既定 1 = 直列）。途中の確認用: 24 コアで 4 本にすると 205 → 78 秒。
        // 経路の回数は直列と全行一致するが、確保量は小さい行で最大 -20% ずれる（同時に走る JVM で JIT の進みが変わる。§6-116）。
        // 合否（push 前・CI）は直列で取る
        int parallel = Math.max(1, Integer.getInteger("costgate.parallel", 1));
        Map<String, Future<Map<String, Long>>> pending = new LinkedHashMap<>();
        long started = System.nanoTime();
        ExecutorService pool = Executors.newFixedThreadPool(parallel);
        for (String[] run : RUNS) {
            String backend = run.length > 2 ? run[2] : "null";
            String key = run[0] + " " + run[1] + (backend.equals("null") ? "" : " " + backend);
            if (!only.isEmpty() && !key.contains(only)) continue;
            pending.put(key, pool.submit(() -> {
                long t0 = System.nanoTime();
                Map<String, Long> m = measure(run[0], run[1], backend, extra);
                System.out.printf("measured %s (%.1f s) %s%n", key, (System.nanoTime() - t0) / 1e9, format(m));
                return m;
            }));
        }
        pool.shutdown();
        Map<String, Map<String, Long>> measured = new LinkedHashMap<>();
        try {
            for (var e : pending.entrySet()) {
                try {
                    measured.put(e.getKey(), e.getValue().get());
                } catch (ExecutionException ex) {
                    throw ex.getCause() instanceof Exception c ? c : ex;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        System.out.printf("COSTGATE %d scenarios in %.0f s (parallel %d)%n", measured.size(), (System.nanoTime() - started) / 1e9, parallel);

        if (update) {
            Map<String, Map<String, Long>> old = readBaseline();
            StringBuilder sb = new StringBuilder();
            sb.append("# CostGateMain の基準値。./gradlew :core:costGate -Pcostgate.update で書き換える（差分を目で確認してからコミット）。\n");
            sb.append("# 条件: 新しい JVM・ワーカー 1 本・FontResolver.FALLBACK・null バックエンド（cpu の行だけソフトウェア描画）・ウォームアップ 600 + 計測 ").append(FRAMES).append(" フレーム。\n");
            sb.append("# allocBytes は ±5%（+").append(ALLOC_SLACK_BYTES).append(" B の余裕）、ほかの項目は完全一致で比べる。\n");
            sb.append("# ").append(ALLOC_TOL_KEY).append("=N の行は allocBytes を ±N% で比べる（JIT で確保量が揺れる行。経路の回数は同じ。C2 がどの呼び出しをインライン化して")
                    .append("脱出解析で消すかがコンパイルの時期と OS・JDK で変わる。-XX:-DoEscapeAnalysis で回すと揺れが消えるので、原因の切り分けに使う。")
                    .append("計画書の M3d-9）。更新しても保つ。\n");
            for (var e : measured.entrySet()) {
                sb.append(e.getKey()).append(" | ").append(format(e.getValue()));
                Long tol = old.getOrDefault(e.getKey(), Map.of()).get(ALLOC_TOL_KEY);
                if (tol != null) sb.append(' ').append(ALLOC_TOL_KEY).append('=').append(tol);
                sb.append('\n');
            }
            Files.writeString(BASELINE, sb.toString(), StandardCharsets.UTF_8);
            System.out.println("COSTGATE baseline updated: " + BASELINE + " (" + measured.size() + " scenarios)");
            return;
        }

        Map<String, Map<String, Long>> baseline = readBaseline();
        List<String> failures = new ArrayList<>();
        for (var e : measured.entrySet()) {
            Map<String, Long> base = baseline.get(e.getKey());
            if (base == null) {
                failures.add(e.getKey() + ": 基準値が無い（-Pcostgate.update で足す）");
                continue;
            }
            for (var m : e.getValue().entrySet()) {
                Long want = base.get(m.getKey());
                if (want == null) continue; // 後から足した項目は、基準値を更新するまで比べない
                long got = m.getValue();
                if (m.getKey().equals("allocBytes")) {
                    Long rowTol = base.get(ALLOC_TOL_KEY);
                    // 行ごとの許容は既定より広いときだけ効く（CI は既定を広げて渡す。build.yml の -Pcostgate.tolerance）
                    double pct = rowTol != null ? Math.max(rowTol / 100.0, tolerance) : tolerance;
                    double slack = Math.max(want * pct, ALLOC_SLACK_BYTES);
                    if (Math.abs(got - want) > slack) {
                        failures.add(String.format("%s: allocBytes %d → %d（%+.1f%%、許容 ±%.0f B）", e.getKey(), want, got,
                                want == 0 ? 0.0 : 100.0 * (got - want) / want, slack));
                    }
                } else if (got != want) {
                    failures.add(e.getKey() + ": " + m.getKey() + " " + want + " → " + got);
                }
            }
        }
        if (only.isEmpty()) for (String key : baseline.keySet()) if (!measured.containsKey(key)) failures.add(key + ": 基準値にあるが測っていない");
        if (failures.isEmpty()) {
            System.out.println("COSTGATE OK (" + measured.size() + " scenarios)");
            return;
        }
        System.out.println("COSTGATE FAILED (" + failures.size() + ")");
        for (String f : failures) System.out.println("  " + f);
        // GitHub Actions では、ログを開かなくても（認証なしの annotations API でも）読めるよう、失敗の一覧を 1 つの注記にする
        if ("true".equals(System.getenv("GITHUB_ACTIONS"))) {
            StringBuilder ann = new StringBuilder("::error title=costGate FAILED (" + failures.size() + ")::");
            for (String f : failures) ann.append(f.replace("%", "%25").replace("\r", "").replace("\n", " ")).append("%0A");
            System.out.println(ann);
        }
        System.out.println("意図した変化なら ./gradlew :core:costGate -Pcostgate.update で基準値を更新する。");
        System.exit(1);
    }

    /** 新しい JVM で 1 シナリオを走らせて COST 行を読む。 */
    private static Map<String, Long> measure(String doc, String scenario, String backend, String extraJvmArgs) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        cmd.add("-Dfile.encoding=UTF-8");
        cmd.add("-Dstdout.encoding=UTF-8");
        cmd.add("-Denderframe.threads=1");
        cmd.add("-Xmx1g");
        if (!extraJvmArgs.isEmpty()) cmd.addAll(List.of(extraJvmArgs.split("\\s+")));
        cmd.add("-cp");
        cmd.add(System.getProperty("java.class.path"));
        cmd.add(FineProfileMain.class.getName());
        cmd.addAll(List.of(scenario, doc, String.valueOf(FRAMES), backend));
        Process p = new ProcessBuilder(cmd).redirectErrorStream(true).start();
        String cost = null;
        StringBuilder tail = new StringBuilder();
        try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line; (line = r.readLine()) != null; ) {
                if (line.startsWith("COST ")) cost = line.substring(5);
                else if (line.contains("Exception") || line.startsWith("\tat ")) tail.append(line).append('\n');
            }
        }
        int exit = p.waitFor();
        if (exit != 0 || cost == null) {
            throw new IllegalStateException("計測に失敗: " + doc + " " + scenario + " (exit " + exit + ")\n" + tail);
        }
        return parse(cost);
    }

    private static Map<String, Long> parse(String fields) {
        Map<String, Long> out = new LinkedHashMap<>();
        for (String f : fields.trim().split("\\s+")) {
            int eq = f.indexOf('=');
            if (eq > 0) out.put(f.substring(0, eq), Long.parseLong(f.substring(eq + 1)));
        }
        return out;
    }

    private static String format(Map<String, Long> m) {
        StringBuilder sb = new StringBuilder();
        for (var e : m.entrySet()) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private static Map<String, Map<String, Long>> readBaseline() throws IOException {
        Map<String, Map<String, Long>> out = new LinkedHashMap<>();
        if (!Files.exists(BASELINE)) return out;
        for (String line : Files.readAllLines(BASELINE, StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            int bar = line.indexOf('|');
            if (bar < 0) continue;
            out.put(line.substring(0, bar).trim(), parse(line.substring(bar + 1)));
        }
        return out;
    }
}
