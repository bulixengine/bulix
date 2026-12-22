package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.core.dom.node.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * キャレットの点滅（入力欄と {@code contenteditable} で共有。M6f-3E）。
 *
 * <p>時刻はビューに注入された {@link io.github.bulixengine.core.kernel.Clock}（{@code UiTimers#setTimeout}）だけを使う。
 * フォーカスが無く選択が折りたたまれていない・IME 変換中・文書を差し替えた間はタイマーを持たない。</p>
 */
final class CaretBlink {
    /** 点滅の半周期（ms）。 */
    static final long PERIOD_MS = 530;

    private final EngineView view;
    private final Runnable redraw;
    @Nullable
    private HtmlNode activeTarget;
    private int timerId;
    private boolean visible = true;

    CaretBlink(EngineView view, Runnable redraw) {
        this.view = view;
        this.redraw = redraw;
    }

    /**
     * フォーカス・選択・変換の状態に合わせて点滅を更新する。
     *
     * @param target      今の編集対象（無ければ null）
     * @param shouldBlink 点滅させるか（フォーカス中・選択が折りたたみ済み・変換中でない）
     */
    void sync(@Nullable HtmlNode target, boolean shouldBlink) {
        if (!shouldBlink || target == null) {
            stop();
            return;
        }
        if (target != activeTarget || timerId == 0) {
            cancelTimer();
            activeTarget = target;
            visible = true;
            schedule();
        }
    }

    /** 編集・移動・押下の直後にキャレットを表示状態へ戻し、次の点滅を予約し直す。 */
    void resetVisible() {
        if (activeTarget == null) return;
        boolean wasHidden = !visible;
        visible = true;
        cancelTimer();
        schedule();
        if (wasHidden) redraw.run();
    }

    /** 点滅を止めてキャレットを初期状態（表示）へ戻す。 */
    void stop() {
        cancelTimer();
        boolean changed = activeTarget != null || !visible;
        activeTarget = null;
        visible = true;
        if (changed) redraw.run();
    }

    /** 今キャレットを描くか。 */
    boolean isVisible() {
        return visible;
    }

    private void schedule() {
        timerId = view.timers().setTimeout(this::toggle, PERIOD_MS);
    }

    private void cancelTimer() {
        if (timerId != 0) {
            view.timers().clearTimeout(timerId);
            timerId = 0;
        }
    }

    private void toggle() {
        timerId = 0;
        if (activeTarget == null || !activeTarget.isConnected()) {
            activeTarget = null;
            visible = true;
            return;
        }
        visible = !visible;
        schedule();
        redraw.run();
    }
}
