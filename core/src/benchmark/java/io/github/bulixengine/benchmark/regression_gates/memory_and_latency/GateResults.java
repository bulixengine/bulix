package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import java.util.Map;

/**
 * 測った値の全て（場面 → 値。順は場面の表の並び）。
 *
 * @param heapMb  保持ヒープ（MB）
 * @param versus  全再計算（base）と増分（current）の時間
 * @param latency 基準の仕事と比べた時間
 */
public record GateResults(Map<GateRun, Double> heapMb, Map<GateRun, Alternating> versus, Map<GateRun, Latency> latency) {

    /** 1 フレームの時間（ms）・基準の仕事 1 回（ms）・その比。どれもラウンドごとの値の中央値。 */
    record Latency(double ms, double refMs, double ratio) { }
}
