package io.github.bulixengine.bench;

import io.github.bulixengine.core.CostBaseline;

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
 * 時間に依らない量（1 フレームのヒープ確保と、経路の回数）で退行を判定する回帰ゲート（ENGINE_REARCHITECTURE_PLAN BX-165）。
 *
 * <p>時間は同じマシンでも ±10〜15% 揺れるので合否に使えない。シナリオごとに {@link FineProfileMain} を別の JVM で走らせ、
 * その {@code COST} 行を基準値ファイルと比べる（ワーカー 1 本・内蔵の簡易書体・描画なし。{@code cpu} の行だけソフトウェア描画）。
 * 比べ方は {@link CostBaseline}: 経路の回数は完全一致、確保量（と {@code cold} の行の読み込んだクラスの数）は {@code costgate.tolerance}（既定 1%）を超えて増えたら赤、
 * 減ったら緑のまま基準値を下げる。</p>
 *
 * <p>子の JVM は C1 だけで動かす（{@code -XX:TieredStopAtLevel=1}）。C2 は脱出解析で一時オブジェクトの確保を消すが、どこまで消えるかが
 * コンパイルの時期で変わり、同じコードの確保量が最大 9% 揺れて、何もしていない変更が落ちていた。C1 は確保を消さないので、測るのは
 * ソースのとおりの確保量で、実行ごと・並べる本数ごとの差は 0.1% に収まる。温まる前の確保量にも近い。暖機は {@value #WARMUP} フレーム
 * だけで、開いた直後の 1 回きりの仕事を除くために置く（最適化を待つためではない）。C2 が消し損ねたことによる増加は、ここには出ない。
 * 調べるときは {@code -Pcostgate.jvmArgs=-XX:TieredStopAtLevel=4} を足す。</p>
 *
 * <pre>
 * ./gradlew :core:costGate                        判定（赤なら終了コード 1）。全行が緑で、減った行があれば基準値を下げる
 * ./gradlew :core:costGate -Pcostgate.readonly    判定だけ（CI。基準値は書き換えず、減った行を出す）
 * ./gradlew :core:costGate -Pcostgate.update      許容を外れた行と新しい行の基準値を取り直す（git diff を目で確認してからコミット）
 * ./gradlew :core:costGate -Pcostgate.jvmArgs="-Dprofile.disable=..."   子 JVM へ引数を足す（ゲートが効くことの確認用。基準値は書き換えない）
 * </pre>
 */
public final class CostGateMain {
    private CostGateMain() { }

    static final Path BASELINE = Path.of("core/src/bench-crossengine/costgate-baseline.txt");
    private static final int WARMUP = 60, FRAMES = 120;

    /** 文書・シナリオ［・バックエンド］。バックエンドの既定は null（パイプラインだけ）。cpu 行は名前に {@code " cpu"} が付く。 */
    private static final String[][] RUNS = {
            {"showcase", "idle"}, {"showcase", "hover"}, {"showcase", "text"}, {"showcase", "style"},
            {"showcase", "scroll"}, {"showcase", "inherited"}, {"showcase", "resizeexact"}, {"showcase", "open"},
            {"large-list", "hover"}, {"large-list", "text"}, {"large-list", "style"}, {"large-list", "scroll"},
            {"large-list", "child"}, {"large-list", "fontsize"},
            // 文書の全体（ビューポート）のスクロール（BX-356）: large-list と同じ行を body の直下に置く。内側の箱のスクロール（large-list scroll）と
            // 同じ桁で、行の数（500・4,000）に比例しない
            {"page-list-500", "scroll"}, {"page-list-4000", "scroll"},
            // BX-132: 行ごとに見た目が違う 500 行（B8a で 2,000 行を調べた問題の再現。同じ仕組みなので子 JVM が速い 500 行で回る）
            {"varied-list-500", "inherited"}, {"varied-list-500", "child"}, {"varied-list-500", "fontsize"},
            // 大量の流れの外の箱（計画書 §4.2。BX-313B）: 幅を変えるたびに 1,000 個を兄弟の層へ通し・子の並びへ差し込み直す（以前は兄弟の数の二乗）
            {"oof-siblings-1000", "resizeexact"},
            // ソフトウェア描画（cpu バックエンド。損傷範囲・タイルのラスタ）。確保量は実行ごとに ±0.1% 以内で安定する
            {"showcase", "hover", "cpu"}, {"showcase", "text", "cpu"}, {"showcase", "style", "cpu"},
            {"showcase", "scroll", "cpu"}, {"large-list", "hover", "cpu"},
            {"large-list", "scroll", "cpu"}, {"page-list-500", "scroll", "cpu"}, {"page-list-4000", "scroll", "cpu"},
            // BX-133: 同梱の実文書（BX-100 で差分の経路に乗せたもの）。変化の起きない組み合わせ（hover の規則が無い・(50,50) にスクロールする箱が無い）は除く。
            // 描画なし: 経路の回数と確保量。voidwave の 3 行は BX-100（部分木の組み直し・sticky を含むスクロールの節）、ほかは文字・ホバーの局所パッチ
            {"voidwave.html", "hover"}, {"voidwave.html", "scroll"}, {"voidwave.html", "text"},
            {"surface_test.html", "hover"}, {"surface_test.html", "scroll"}, {"surface_test.html", "text"},
            {"animation_test.html", "hover"}, {"animation_test.html", "text"},
            {"media_test.html", "text"}, {"hud_test.html", "text"}, {"item_block_test.html", "text"},
            {"machine_ui.html", "scroll"}, {"machine_ui.html", "text"}, {"guidebook", "text"},
            // 開く（解析 + 初回フレーム。BX-110 の確保量）
            {"voidwave.html", "open"}, {"surface_test.html", "open"}, {"animation_test.html", "open"}, {"media_test.html", "open"},
            {"hud_test.html", "open"}, {"item_block_test.html", "open"}, {"machine_ui.html", "open"}, {"guidebook", "open"},
            // 起動: 新しい JVM で最初に開いて 1 フレーム組むまで（暖機なし。確保量と、読み込んだクラスの数）。起動の時間は startupGate が測る
            {"showcase", "cold"}, {"voidwave.html", "cold"}, {"large-list", "cold"},
            // ソフトウェア描画（損傷範囲・タイルのラスタ）。voidwave は常時アニメーションで毎フレーム全面（BX-098 の残り②）なので、時間の掛かる 3 行のうち 1 行だけ
            {"voidwave.html", "hover", "cpu"},
            {"surface_test.html", "hover", "cpu"}, {"surface_test.html", "scroll", "cpu"}, {"surface_test.html", "text", "cpu"},
            {"animation_test.html", "hover", "cpu"}, {"animation_test.html", "text", "cpu"},
            {"media_test.html", "text", "cpu"}, {"hud_test.html", "text", "cpu"}, {"item_block_test.html", "text", "cpu"},
            {"machine_ui.html", "scroll", "cpu"}, {"machine_ui.html", "text", "cpu"}, {"guidebook", "text", "cpu"},
    };

    public static void main(String[] args) throws Exception {
        boolean update = Boolean.getBoolean("costgate.update");
        double tolerance = Double.parseDouble(System.getProperty("costgate.tolerance", "0.01"));
        String extra = System.getProperty("costgate.jvmArgs", "").trim();
        // -Pcostgate.only=voidwave: 名前にこの文字列を含むシナリオだけ回す（手元の確認用。基準値の書き換えとは併用できない）
        String only = System.getProperty("costgate.only", "").trim();
        if (update && !only.isEmpty()) throw new IllegalArgumentException("costgate.only と costgate.update は併用できない（基準値の行が欠ける）");

        // 子 JVM を同時に何本走らせるか（-Pcostgate.parallel=N）。確保量は JIT の進み方に依らないので、並べても値は変わらない
        int parallel = Math.max(1, Integer.getInteger("costgate.parallel", Math.min(6, Runtime.getRuntime().availableProcessors() / 2)));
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
                System.out.printf("measured %s (%.1f s) %s%n", key, (System.nanoTime() - t0) / 1e9, CostBaseline.format(m));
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

        String text = Files.exists(BASELINE) ? Files.readString(BASELINE, StandardCharsets.UTF_8) : "";
        CostBaseline baseline = CostBaseline.parse(text);
        if (update) {
            StringBuilder sb = new StringBuilder();
            sb.append("# CostGateMain の基準値。./gradlew :core:costGate -Pcostgate.update で書き換える（差分を目で確認してからコミット）。\n");
            sb.append("# 条件: 新しい JVM・C1 だけ・ワーカー 1 本・FontResolver.FALLBACK・null バックエンド（cpu の行だけソフトウェア描画）・ウォームアップ ")
                    .append(WARMUP).append(" + 計測 ").append(FRAMES).append(" フレーム。\n");
            sb.append("# allocBytes と classes は 1% を超えて増えたら赤、同じだけ減ったら costGate がその行を下げる。ほかの項目は完全一致で比べる。cold の行は新しい JVM の最初の 1 回。\n");
            measured.forEach((key, m) -> sb.append(key).append(" | ").append(CostBaseline.format(baseline.updated(key, m, tolerance))).append('\n'));
            Files.writeString(BASELINE, sb.toString(), StandardCharsets.UTF_8);
            System.out.println("COSTGATE baseline updated: " + BASELINE + " (" + measured.size() + " scenarios)");
            return;
        }

        CostBaseline.Verdict verdict = baseline.judge(measured, tolerance, only.isEmpty());
        List<String> failures = verdict.failures();
        if (failures.isEmpty()) {
            System.out.println("COSTGATE OK (" + measured.size() + " scenarios)");
            if (verdict.lowered().isEmpty()) return;
            // 引数を足した実行の値は、既定の条件の基準値にしない
            boolean write = !Boolean.getBoolean("costgate.readonly") && extra.isEmpty();
            if (write) Files.writeString(BASELINE, CostBaseline.lower(text, verdict.lowered()), StandardCharsets.UTF_8);
            System.out.println(write ? "量が減ったので基準値を下げた（" + BASELINE + "。変更と一緒にコミットする）:" : "量が基準値より少ない行（基準値は書き換えていない）:");
            verdict.lowered().forEach((key, less) -> System.out.println("  " + key + ": " + CostBaseline.format(less)));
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
        System.out.println("増えた分を削る。測る場面を足した・変えたときだけ ./gradlew :core:costGate -Pcostgate.update で、外れた行の基準値を取り直す。");
        System.exit(1);
    }

    /** 新しい JVM で 1 シナリオを走らせて COST 行を読む。 */
    private static Map<String, Long> measure(String doc, String scenario, String backend, String extraJvmArgs) throws IOException, InterruptedException {
        List<String> cmd = new ArrayList<>();
        cmd.add(Path.of(System.getProperty("java.home"), "bin", "java").toString());
        cmd.add("-Dfile.encoding=UTF-8");
        cmd.add("-Dstdout.encoding=UTF-8");
        cmd.add("-Dbulix.threads=1");
        cmd.add("-Xmx1g");
        cmd.add("-XX:TieredStopAtLevel=1");
        cmd.add("-Dprofile.warmup=" + WARMUP);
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
        return CostBaseline.fields(cost);
    }
}
