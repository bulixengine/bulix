package io.github.bulixengine.api.devtools;

import org.jetbrains.annotations.ApiStatus;

/**
 * 確定したフレームと組み直した量（{@link Inspector#work}。数はビューを作ってからの合計。2 つの時点の差が、その間に組み直した範囲）。
 *
 * @param frame         確定したフレームの番号（{@code FrameSnapshot#frameNumber}）
 * @param restyledNodes スタイルを解き直した節の数
 * @param laidOutBoxes  置き直した箱の数
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public record FrameWork(long frame, long restyledNodes, long laidOutBoxes) {}
