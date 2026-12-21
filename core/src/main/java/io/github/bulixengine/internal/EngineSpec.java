package io.github.bulixengine.internal;

import io.github.bulixengine.platform.media.VideoDecoder;
import org.jetbrains.annotations.ApiStatus;

/**
 * エンジンの作り方（{@link io.github.bulixengine.host.BulixEngine.Builder} の値。起動用の橋 {@link EnginePlatform#createEngine} へ渡す。
 * モジュールの外へ出さない。M6f-7H-4）。
 *
 * @param workerThreads 作業スレッドの数（0 は既定 = 論理コア数 − 1。1 は呼んだスレッドだけ）
 * @param cpuBytes      全てのビューの CPU の画素の資源の上限
 * @param gpuBytes      全てのビューの GPU の論理容量の上限
 * @param videoDecoder  全てのビューが共有する動画の復号の口（{@code null} はクラスパスにある口か、OS の呼び出しの口から組む既定）
 */
@ApiStatus.Internal
public record EngineSpec(int workerThreads, long cpuBytes, long gpuBytes, VideoDecoder videoDecoder) {}
