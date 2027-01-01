/**
 * 退行の検査。どれも「測る・基準と比べる・知らせる」を呼ぶだけの取りまとめで、合否を終了コードで返す。基準の値は {@code core/src/benchmark/baselines}。
 *
 * <p><b>入口</b>: {@link CostGateMain}・{@link StartupGateMain}・{@link MemoryAndLatencyGate}。<b>次に読む</b>: {@code benchmark.regression_gates.cost_per_frame}・{@code benchmark.regression_gates.start_up}・{@code benchmark.regression_gates.memory_and_latency}。</p>
 */
package io.github.bulixengine.benchmark.regression_gates;
