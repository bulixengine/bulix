package io.github.bulixengine.benchmark.regression_gates;

import io.github.bulixengine.benchmark.regression_gates.cost_per_frame.CostBaseline;
import io.github.bulixengine.benchmark.regression_gates.cost_per_frame.CostBaselineFile;
import io.github.bulixengine.benchmark.regression_gates.cost_per_frame.CostGateOptions;
import io.github.bulixengine.benchmark.regression_gates.cost_per_frame.CostMeasurement;
import io.github.bulixengine.benchmark.regression_gates.cost_per_frame.CostReport;
import io.github.bulixengine.benchmark.regression_gates.cost_per_frame.CostScenario;

import java.util.Map;

/**
 * 時間に依らない量（1 フレームのヒープ確保と、経路の回数）で退行を判定する回帰ゲート（ENGINE_REARCHITECTURE_PLAN BX-165）。
 *
 * <p>時間は同じマシンでも ±10〜15% 揺れるので合否に使えない。シナリオごとに {@code FineProfileMain} を別の JVM で走らせ、
 * その {@code COST} 行を基準値ファイルと比べる（ワーカー 1 本・内蔵の簡易書体・描画なし。{@code cpu} の行だけソフトウェア描画）。
 * 比べ方は {@link CostBaseline}: 経路の回数は完全一致、確保量（と {@code cold} の行の読み込んだクラスの数）は {@code costgate.tolerance}（既定 1%）を超えて増えたら赤、
 * 減ったら緑のまま基準値を下げる。</p>
 *
 * <p>子の JVM は C1 だけで動かす（{@code -XX:TieredStopAtLevel=1}）。C2 は脱出解析で一時オブジェクトの確保を消すが、どこまで消えるかが
 * コンパイルの時期で変わり、同じコードの確保量が最大 9% 揺れて、何もしていない変更が落ちていた。C1 は確保を消さないので、測るのは
 * ソースのとおりの確保量で、実行ごと・並べる本数ごとの差は 0.1% に収まる。温まる前の確保量にも近い。暖機は 60 フレーム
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

    public static void main(String[] args) throws Exception {
        CostGateOptions options = CostGateOptions.fromProperties();
        Map<String, Map<String, Long>> measured = CostMeasurement.of(CostScenario.matching(options.only()), options);
        if (options.update()) {
            CostBaselineFile.rewrite(measured, options.tolerance());
            return;
        }
        CostBaseline.Verdict verdict = CostBaselineFile.read().judge(measured, options.tolerance(), options.only().isEmpty());
        if (!verdict.failures().isEmpty()) {
            CostReport.failed(verdict.failures());
            System.exit(1);
        }
        CostReport.passed(measured.size());
        if (options.mayLowerTheBaseline()) CostBaselineFile.lower(verdict.lowered());
        CostReport.lowered(verdict.lowered(), options.mayLowerTheBaseline());
    }
}
