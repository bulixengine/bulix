package io.github.bulixengine.host;


import org.jetbrains.annotations.ApiStatus;

/** {@link View} の生存期間の通知。必要なものだけ上書きする。 */
@ApiStatus.AvailableSince("1.0")
public interface ViewLifecycleListener {

    /** 文書を（再）読み込みした直後（最初の読み込みは {@code addLifecycleListener} の前に終わっているので来ない）。 */
    default void onLoaded() {}
    /**
     * {@link View#load(String, DocumentTransform)} の変換が失敗し、文書を替えなかった（{@code error} は変換が投げた例外。論理の側で呼ぶ）。
     */
    @ApiStatus.AvailableSince("2.0")
    default void onLoadFailed(Throwable error) {}

    /** {@link View#frame} が 1 回終わった。{@code drew} は描いたか。 */
    default void onFrame(long nowMs, boolean drew) {}

    /** 大きさが変わった（CSS px）。 */
    default void onResized(int width, int height) {}

    /** {@link View#close} が呼ばれた（資源を解放する直前）。 */
    default void onClosed() {}
}
