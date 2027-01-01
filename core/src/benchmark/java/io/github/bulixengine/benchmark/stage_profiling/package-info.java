/**
 * 1 フレームの時間と確保量を段ごとに分ける計測。合否は出さない（どこを直すかを調べるときに使う）。
 *
 * <p><b>入口</b>: {@link FineProfileMain}・{@link PipelineProfileMain}・{@link CatalogProfileMain}・{@link LogicWorkerProbeMain}。<b>次に読む</b>: {@code benchmark.workloads}。</p>
 */
package io.github.bulixengine.benchmark.stage_profiling;
