package io.github.bulixengine.api.input;

import org.jetbrains.annotations.ApiStatus;

/**
 * キーとポインターの入力の修飾キーのビット（{@link HostInput.Key#modifiers}。DOM の {@code shiftKey}・{@code ctrlKey}・{@code altKey}・
 * {@code metaKey} に当たる）。
 */
@ApiStatus.AvailableSince("2.0")
public final class KeyMods {
    private KeyMods() {}

    public static final int SHIFT = 1;
    public static final int CONTROL = 2;
    public static final int ALT = 4;
    /** Windows キー・Command キー（DOM の {@code metaKey}）。 */
    public static final int META = 8;
}
