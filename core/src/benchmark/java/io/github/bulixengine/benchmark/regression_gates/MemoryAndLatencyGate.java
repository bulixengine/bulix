package io.github.bulixengine.benchmark.regression_gates;

import io.github.bulixengine.benchmark.regression_gates.memory_and_latency.GateBaseline;
import io.github.bulixengine.benchmark.regression_gates.memory_and_latency.GateMeasurement;
import io.github.bulixengine.benchmark.regression_gates.memory_and_latency.GateResults;
import io.github.bulixengine.benchmark.regression_gates.memory_and_latency.GateVerdict;
import io.github.bulixengine.benchmark.regression_gates.memory_and_latency.VersionComparison;

import java.util.List;

/**
 * Engine v3 メモリ・レイテンシ回帰ゲート（計画書 §3.1 段 BX-165）。
 *
 * <p>内部カウンタ（{@code memo*}）を一切参照せず、外から観測できる「保持ヒープ（MB）」と「交互 A/B 実行時間（ms）」のみを監視する。</p>
 * <p><b>latency は基準の仕事との比で判定する</b>（計画書 §1.6 決定 T。BX-173A）: 場面の子 JVM は場面を測る前に同じ JVM で
 * {@code ReferenceWork}（エンジンに依らない決まった計算）を測り、場面の 1 フレーム ÷ 基準の仕事 1 回の比を出す。基準の表の
 * {@code latency:*} の行は比と上限の比を持ち（絶対値の ms は記録の欄）、判定は比で毎回行う。セッションの差（±40%）は分子と
 * 分母に同じく掛かるので消える。</p>
 * <ul>
 *   <li>{@code ./gradlew :core:memoryAndLatencyGate}: 全再計算・差分シナリオのヒープ保持量・交互 A/B・latency の比を検査する。</li>
 *   <li>{@code ./gradlew :core:memoryAndLatencyGate -Pgate.update}: 現在の実測値で基準値ファイルを更新する。</li>
 *   <li>{@code ./gradlew :core:memoryAndLatencyGate -Pgate.base=HEAD~1}: 指定コミットと作業ツリーの交互 A/B 比較を行う。</li>
 *   <li>{@code -Pgate.stages}: latency の行ごとに 1 フレームの段の内訳（箱の木・レイアウト・シーン・描画）も出す（BX-173A の測り直し）。
 *       {@code -Pgate.backend=gl} は描画器を GL（見えない窓）にする。{@code -Pgate.categories} は 1 フレームの仕事の種類（走査・描き直す
 *       範囲・ラスタ・GPU の記録・GPU の API・段）の標本の割合を出す（{@code PaintSampleCategories}。BX-294）。どれも内訳を見るためのもので、
 *       判定には使わない。</li>
 * </ul>
 */
public final class MemoryAndLatencyGate {
    private MemoryAndLatencyGate() { }

    public static void main(String[] args) throws Exception {
        String only = System.getProperty("gate.only", "").trim(), baseCommit = System.getProperty("gate.base", "").trim();
        boolean update = Boolean.getBoolean("gate.update");
        if (update && !only.isEmpty()) throw new IllegalArgumentException("gate.only と gate.update は併用できない（基準値の行が欠ける）");

        GateResults measured = GateMeasurement.of(only);
        if (!baseCommit.isEmpty()) VersionComparison.run(baseCommit, only);
        if (update) {
            GateBaseline.rewrite(measured);
            return;
        }
        List<String> failures = GateVerdict.failures(measured, GateBaseline.read());
        if (failures.isEmpty()) {
            System.out.println("MEMORY_AND_LATENCY_GATE OK");
            return;
        }
        System.out.println("MEMORY_AND_LATENCY_GATE FAILED (" + failures.size() + ")");
        failures.forEach(f -> System.out.println("  " + f));
        System.exit(1);
    }
}
