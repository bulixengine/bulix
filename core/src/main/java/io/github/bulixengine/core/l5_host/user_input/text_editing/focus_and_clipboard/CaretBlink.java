package io.github.bulixengine.core.l5_host.user_input.text_editing.focus_and_clipboard;

import io.github.bulixengine.core.l5_host.live_view.EngineView;

/**
 * キャレットの点滅（入力欄と {@code contenteditable} で共有。BX-361E）。
 *
 * <p>時刻はビューに注入された {@link io.github.bulixengine.core.l1_base.primitives.Clock}（{@code UiTimers#setTimeout}）だけを使う。
 * フォーカスが無く選択が折りたたまれていない・IME 変換中・文書を差し替えた間はタイマーを持たない。</p>
 */
public final class CaretBlink {
    /** 点滅の半周期（ms）。 */
    static final long PERIOD_MS = 530;

    private final EngineView view;
    private final Runnable redraw;
    /** 点滅しているか（どの対象かは {@code TextEditController} が持つ）。 */
    private boolean running;
    private int timerId;
    private boolean visible = true;

    public CaretBlink(EngineView view, Runnable redraw) {
        this.view = view;
        this.redraw = redraw;
    }

    /**
     * フォーカス・選択・変換の状態に合わせて点滅を更新する。
     *
     * @param moved       編集の対象が替わったか（点滅を始めから数え直す）
     * @param shouldBlink 点滅させるか（フォーカス中・選択が折りたたみ済み・変換中でない）
     */
    public void sync(boolean moved, boolean shouldBlink) {
        if (!shouldBlink) {
            stop();
        } else if (moved || timerId == 0) {
            cancelTimer();
            running = true;
            visible = true;
            schedule();
        }
    }

    /** 編集・移動・押下の直後にキャレットを表示状態へ戻し、次の点滅を予約し直す。 */
    public void resetVisible() {
        if (!running) return;
        boolean wasHidden = !visible;
        visible = true;
        cancelTimer();
        schedule();
        if (wasHidden) redraw.run();
    }

    /** 点滅を止めてキャレットを初期状態（表示）へ戻す。 */
    public void stop() {
        cancelTimer();
        boolean changed = running || !visible;
        running = false;
        visible = true;
        if (changed) redraw.run();
    }

    /** 今キャレットを描くか。 */
    public boolean isVisible() {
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
        visible = !visible;
        schedule();
        redraw.run();
    }
}
