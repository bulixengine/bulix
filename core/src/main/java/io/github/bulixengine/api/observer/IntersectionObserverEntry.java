package io.github.bulixengine.api.observer;

import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import org.jetbrains.annotations.ApiStatus;

/** {@link IntersectionObserver} の通知 1 件（Intersection Observer §3.3 IntersectionObserverEntry）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface IntersectionObserverEntry {

    Element getTarget();

    /** 見えている部分があるか（{@code isIntersecting}）。 */
    boolean isIntersecting();

    /** 見えている面積の割合（0〜1）。 */
    double getIntersectionRatio();

    DOMRect getBoundingClientRect();

    /** 見えている部分（切り取る祖先と根で切った矩形。見えなければ幅・高さ 0）。 */
    DOMRect getIntersectionRect();
}
