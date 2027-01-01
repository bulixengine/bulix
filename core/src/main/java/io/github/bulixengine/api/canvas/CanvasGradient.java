package io.github.bulixengine.api.canvas;

import org.jetbrains.annotations.ApiStatus;

/** 描く文脈のグラデーション（HTML §4.12.5.1.10 CanvasGradient）。{@link CanvasRenderingContext2D#createLinearGradient} ほかが作る。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CanvasGradient {

    /**
     * 位置 {@code offset}（0〜1）に色 {@code color}（CSS の色）を足す。範囲の外の位置は {@code IndexSizeError}、色として読めない文字は
     * {@code SyntaxError} の {@link io.github.bulixengine.api.dom.DOMException DOMException}。
     */
    void addColorStop(double offset, String color);
}
