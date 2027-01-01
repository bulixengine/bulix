package io.github.bulixengine.api.frame;

import org.jetbrains.annotations.ApiStatus;

/** 枠を自分で描く窓の、中の点の役（{@link FrameSnapshot#regionAt}）。掴んで動かす所は CSS の {@code app-region: drag} で決まる。 */
@ApiStatus.AvailableSince("2.0")
public enum WindowRegion {
    /** 頁の中（頁が入力を受ける）。 */
    CLIENT,
    /** 題の棒（掴んで窓を動かす。ダブルクリックで最大化）。 */
    CAPTION,
    /** 最大化のボタン（押す・離すは頁の入力として届く）。 */
    MAXIMIZE_BUTTON
}
