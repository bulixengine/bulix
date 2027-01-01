package io.github.bulixengine.api.devtools;

import org.jetbrains.annotations.ApiStatus;

/**
 * 勝った宣言（{@link ElementReport#declarations}）。
 *
 * @param value 書いた値（算出値でない。算出値は {@code window.getComputedStyle}）
 * @param rule  その宣言を持つ組の {@link ElementReport#rules} の添字
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public record Declaration(String value, int rule) {}
