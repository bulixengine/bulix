package io.github.bulixengine.api.input;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * 出ている {@code title} のツールチップ（{@link ViewInput#tooltip}。BX-361D）。エンジンは重ね描きで描くので、自前で描くホストはこれを読んで
 * 同じ文字を出してよい。
 *
 * @param text 文字（{@code title} の値。改行は行の区切り）
 * @param x    出す位置（ビューポートの CSS px。ポインターの下）
 * @param y    出す位置
 */
@ApiStatus.AvailableSince("2.0")
public record Tooltip(String text, double x, double y) {
    public Tooltip {
        Objects.requireNonNull(text, "text");
    }
}
