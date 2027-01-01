package io.github.bulixengine.api;

import org.jetbrains.annotations.ApiStatus;

/** {@link View} の生存期間の通知。必要なものだけ上書きする。 */
@ApiStatus.AvailableSince("2.0")
public interface ViewLifecycleListener {

    /** 文書を（再）読み込みした直後（最初の読み込みは {@code addLifecycleListener} の前に終わっているので来ない）。 */
    default void onLoaded() {}
    /**
     * {@link View#load(String, DocumentTransform)} の変換が失敗し、文書を替えなかった（{@code error} は変換が投げた例外。論理の側で呼ぶ）。
     */
    @ApiStatus.AvailableSince("2.0")
    default void onLoadFailed(Throwable error) {}

    /**
     * 文書 {@code document} を結んだ（論理の側で、最初の {@code <script>} より前。BX-366D）。{@link View#load} のたびに 1 度、
     * {@link #onDocumentDetached}（前の文書）の後・{@link #onLoaded} の前に来る。最初の文書は {@link View.Builder#lifecycleListener} で
     * 登録したときだけ来る。文書にリスナーを付け、文書ごとの状態を作る所。
     */
    @ApiStatus.AvailableSince("2.0")
    default void onDocumentAttached(io.github.bulixengine.api.dom.Document document) {}

    /**
     * 結んでいた文書 {@code document} を外した（論理の側。次の文書を結ぶ前と、{@link View#close} で {@link #onClosed} の後に 1 度ずつ。BX-366D）。
     * 文書のタイマー・{@code requestAnimationFrame}・購読・要素の状態はもう捨ててある。{@link #onDocumentAttached} で作った状態を捨てる所。
     * 同じ文書について 2 度は来ず、{@link View#close} が戻った後は来ない。{@link View#close} の最中に論理の側の仕事が動いていても、その仕事が
     * 終わった後・{@code close} が戻る前に来る。
     */
    @ApiStatus.AvailableSince("2.0")
    default void onDocumentDetached(io.github.bulixengine.api.dom.Document document) {}

    /**
     * {@link View#frame} が 1 回終わった。{@code drew} は描いたか。{@link View.Builder#openWindow} の窓に出したビューでは、窓が 1 回描こうとする
     * たびに窓のスレッドで知らせる（{@code nowMs} は窓の実時計。BX-367F）。
     *
     * <p>{@code onFrame} と {@link #onResized} は、1 つの購読が投げても残りの購読へ届き、最初の例外を後で {@link View#frame}・
     * {@link View#render}・{@link View#resize} の呼び手へ投げる。{@link View#close} が始まった後は残りの購読へ出さず、{@code close} は
     * 動いている最中の通知が戻るのを待つ。だから、この中で別のスレッドの {@code close} が終わるのを待たない。</p>
     */
    default void onFrame(double nowMs, boolean drew) {}

    /** 大きさが変わった（CSS px）。 */
    default void onResized(int width, int height) {}

    /**
     * {@link View#close} が呼ばれた（閉じるスレッドで 1 度。資源を解放する前。文書はこの後に {@link #onDocumentDetached} で外す）。
     *
     * <p>文書と終了の通知（{@code onClosed}・{@code onDocumentAttached}・{@code onDocumentDetached}・{@code onLoaded}）では、1 つの購読が
     * 投げた例外は後続の購読への通知と文書の入れ替え・解放を止めない。閉じるときの例外は {@link View#close} が解放を終えた後に投げ、
     * 文書を替えるときの例外は替え終えた後にその仕事（{@link View#load}。呼び手方式では呼び手、ワーカー方式ではスレッドの既定の受け手）へ
     * 投げる。</p>
     */
    default void onClosed() {}
}
