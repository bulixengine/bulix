/**
 * 保持ヒープと時間の検査の部品。親は場面の表（{@link GateRun}）を上から測って基準の表と比べ、子 JVM（{@link GateChild}）は場面 1 つ（{@link GateScenario}）を進めて 1 行で答える。
 *
 * <p><b>入口</b>: {@link GateMeasurement}・{@link GateVerdict}・{@link GateBaseline}・{@link GateChild}。<b>次に読む</b>: {@code benchmark.workloads}。</p>
 */
package io.github.bulixengine.benchmark.regression_gates.memory_and_latency;
