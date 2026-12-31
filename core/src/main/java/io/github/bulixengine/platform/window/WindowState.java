package io.github.bulixengine.platform.window;

import org.jetbrains.annotations.ApiStatus;


/**
 * 窓の状態（計画書 §3.8 BX-259 ②）: 表示の状態と、窓が前面で入力を受けているか。頁へは {@code WindowControls} の受け手で届く。
 *
 * @param displayState 通常・最小化・最大化（名前は Web の Additional Windowing Controls の {@code display-state} にそろえた）
 * @param focused      窓が前面で入力を受けているか（OS の窓の活性）
 */
@ApiStatus.AvailableSince("2.0")
public record WindowState(DisplayState displayState, boolean focused) {
    /** 窓を開いた直後（通常の大きさで、前面かは OS の知らせを待つ）。 */
    public static final WindowState INITIAL = new WindowState(DisplayState.NORMAL, false);

    /** 窓の表示の状態。 */
    public enum DisplayState { NORMAL, MINIMIZED, MAXIMIZED }

    public WindowState {
        if (displayState == null) throw new IllegalArgumentException("displayState");
    }

    public WindowState withDisplayState(DisplayState s) {
        return new WindowState(s, focused);
    }

    public WindowState withFocused(boolean on) {
        return new WindowState(displayState, on);
    }
}
