package io.github.bulixengine.api.selection;

import org.jetbrains.annotations.ApiStatus;

/**
 * DOM の変更に追従しない静的な範囲（WHATWG DOM Standard §5.4 {@code StaticRange}）。
 * {@link io.github.bulixengine.api.transfer.InputEvent#getTargetRanges() InputEvent#getTargetRanges()} が {@code beforeinput} の対象の範囲として返す。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface StaticRange extends AbstractRange {
}
