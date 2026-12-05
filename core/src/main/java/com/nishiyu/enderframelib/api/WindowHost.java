package com.nishiyu.enderframelib.api;

import org.jetbrains.annotations.ApiStatus;

/**
 * 窓を開いて HTML を表示する実装の SPI（{@link java.util.ServiceLoader}。{@code core-desktop}〈Win32。FFM〉と {@code core-lwjgl}〈GLFW〉が
 * 提供する）。{@link EnderEngine.Builder#openWindow} が、この OS で使える最初の実装を使う。利用者が直接触ることは無い。
 */
@ApiStatus.Internal
public interface WindowHost {
    /** 窓に表示する。閉じるまで戻らない。 */
    void show(String html, int width, int height);

    /** この OS・この JVM で窓を開けるか（使えない実装は飛ばす）。 */
    default boolean available() {
        return true;
    }
}
