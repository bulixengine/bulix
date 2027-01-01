package io.github.bulixengine.api.input;

import org.jetbrains.annotations.ApiStatus;

/**
 * 窓のポインタの形（CSS の {@code cursor} のキーワード。計画書 §3.8 BX-259 ②、BX-365A で装置の契約にした）。エンジンが確定したフレームで
 * ポインタの下の箱から決め、窓の系が OS の形へ写す（{@link io.github.bulixengine.spi.window.PlatformWindow#cursor PlatformWindow#cursor}）。画像のカーソル（{@code url(...)}）は読まず、
 * 後ろの予備のキーワードを使う。
 */
@ApiStatus.AvailableSince("2.0")
public enum CursorShape {
    DEFAULT, NONE, POINTER, TEXT, VERTICAL_TEXT, WAIT, PROGRESS, CROSSHAIR, MOVE, NOT_ALLOWED, NO_DROP, HELP, CONTEXT_MENU,
    CELL, ALIAS, COPY, GRAB, GRABBING, ALL_SCROLL, ZOOM_IN, ZOOM_OUT, EW_RESIZE, NS_RESIZE, NESW_RESIZE, NWSE_RESIZE,
    COL_RESIZE, ROW_RESIZE
}
