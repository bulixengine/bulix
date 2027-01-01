package io.github.bulixengine.api.frame;

import org.jetbrains.annotations.ApiStatus;

/** GPU 描画で使うグラフィックス API の選び方（{@code View.Builder#gpu}）。実装は別モジュール（{@code core-gl} / {@code core-vulkan}）が提供する。 */
@ApiStatus.AvailableSince("2.0")
public enum GpuApi {
    /** 見つかった実装のうち、優先度の高いものから試し、作れた最初のもの（GL → Vulkan）。 */
    AUTO,
    /** OpenGL 3.2 Core（{@code core-gl}）。 */
    GL,
    /** Vulkan 1.1（{@code core-vulkan}）。 */
    VULKAN,
    /** ホストが渡した装置（{@link HostGpu#device}）。{@code hostDevice} に添えるときだけ選べる。 */
    HOST
}
