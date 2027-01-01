package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;

import io.github.bulixengine.benchmark.ChildJvm;

import java.util.List;

/**
 * 子 JVM 1 つの時間: 場面の 1 フレームの平均・中央値・99% 点（ms）と、同じ JVM の基準の仕事（ms。古い版の子は出さないので NaN）。
 *
 * @param notes 段や仕事の種類の内訳の行（{@code -Pgate.stages}・{@code -Pgate.categories}）
 */
record LatencySample(double meanMs, double p50Ms, double p99Ms, double refMs, List<String> notes) {

    static LatencySample parse(String line, List<String> notes) {
        var fields = ChildJvm.fields(line);
        if (!fields.containsKey("meanMs")) throw new IllegalStateException("LATENCY 出力不正: " + line);
        return new LatencySample(ms(fields.get("meanMs")), ms(fields.get("p50Ms")), ms(fields.get("p99Ms")), ms(fields.get("refMs")), notes);
    }

    private static double ms(String value) { return value == null ? Double.NaN : Double.parseDouble(value); }
}
