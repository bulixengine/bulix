package io.github.bulixengine.api.input;

import org.jetbrains.annotations.ApiStatus;

/**
 * ポインターのボタン（{@link HostInput.PointerButton}）。DOM の {@code MouseEvent#button} の番号で並べる: 主（左）が {@code 0}
 * （{@code click}）、補助（中）が {@code 1}、副（右）が {@code 2}（{@code contextmenu}）。右と中は押した要素の上で離すと
 * {@code auxclick} として届く。窓の API の番号への変換はアダプターが行う。
 */
@ApiStatus.AvailableSince("2.0")
public enum MouseButton {
    LEFT, MIDDLE, RIGHT;

    /** DOM の {@code MouseEvent#button} の値（0=主・1=補助・2=副）。 */
    public int button() {
        return ordinal();
    }
}
