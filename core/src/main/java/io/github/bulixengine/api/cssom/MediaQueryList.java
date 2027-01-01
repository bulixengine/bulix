package io.github.bulixengine.api.cssom;

import org.jetbrains.annotations.ApiStatus;

/**
 * {@link io.github.bulixengine.api.dom.Window#matchMedia Window#matchMedia} の結果（CSSOM View §4.2 MediaQueryList）。{@link #isMatches()} は読むたびに今のメディア環境（ビューポートの
 * 大きさ・{@code prefers-*}・解像度）で評価し直す。変化の通知（{@code change} イベント）は持たない（Web IDL との対応表の「未対応」）。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface MediaQueryList {

    /** 直列化したメディアクエリ（{@code media}）。 */
    String getMedia();

    /** 今のメディア環境で合うか（{@code matches}）。 */
    boolean isMatches();
}
