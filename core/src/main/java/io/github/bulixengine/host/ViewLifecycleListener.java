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

    /**
     * 文書 {@code document} を結んだ（論理の側で、最初の {@code <script>} より前。M6f-7G-4）。{@link View#load} のたびに 1 度、
     * {@link #onDocumentDetached}（前の文書）の後・{@link #onLoaded} の前に来る。最初の文書は {@link View.Builder#lifecycleListener} で
     * 登録したときだけ来る。文書にリスナーを付け、文書ごとの状態を作る所。
     */
    @ApiStatus.AvailableSince("2.0")
    default void onDocumentAttached(io.github.bulixengine.web.Document document) {}

    /**
     * 結んでいた文書 {@code document} を外した（論理の側。次の文書を結ぶ前と、{@link View#close} で {@link #onClosed} の後に 1 度ずつ。M6f-7G-4）。
     * 文書のタイマー・{@code requestAnimationFrame}・購読・要素の状態はもう捨ててある。{@link #onDocumentAttached} で作った状態を捨てる所。
     * 同じ文書について 2 度は来ず、{@link View#close} が戻った後は来ない。
     */
    @ApiStatus.AvailableSince("2.0")
    default void onDocumentDetached(io.github.bulixengine.web.Document document) {}

    /** {@link View#frame} が 1 回終わった。{@code drew} は描いたか。 */
    default void onFrame(long nowMs, boolean drew) {}

    /** 大きさが変わった（CSS px）。 */
    default void onResized(int width, int height) {}

    /** {@link View#close} が呼ばれた（資源を解放する直前。文書はこの後に {@link #onDocumentDetached} で外す）。 */
    default void onClosed() {}
}
