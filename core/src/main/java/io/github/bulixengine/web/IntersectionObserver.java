package io.github.bulixengine.web;

import java.util.List;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 要素が根（既定はビューポート）の中で見えているかの変化を知らせる（Intersection Observer §3.2 IntersectionObserver）。
 * {@link Window#newIntersectionObserver} で作る。境目（{@code threshold}）をまたいだときに、レイアウトが確定した後の論理の側で知らせる。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface IntersectionObserver {

    @Nullable
    Element getRoot();

    List<Double> getThresholds();

    void observe(Element target);

    void unobserve(Element target);

    void disconnect();
}
