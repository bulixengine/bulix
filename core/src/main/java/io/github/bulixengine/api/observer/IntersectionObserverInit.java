package io.github.bulixengine.api.observer;

import io.github.bulixengine.api.dom.Element;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** {@link io.github.bulixengine.api.dom.Window#newIntersectionObserver Window#newIntersectionObserver} の設定（Intersection Observer §3.2 {@code dictionary IntersectionObserverInit}）。 */
@ApiStatus.AvailableSince("2.0")
public final class IntersectionObserverInit {

    private @Nullable Element root;
    private List<Double> threshold = List.of(0.0);

    public IntersectionObserverInit() {}

    /** 切り取りの根（{@code null} はビューポート）。 */
    @Nullable
    public Element getRoot() {
        return root;
    }

    public IntersectionObserverInit setRoot(@Nullable Element root) {
        this.root = root;
        return this;
    }

    /** 知らせる割合の境目（0〜1。既定は {@code [0]}）。 */
    public List<Double> getThreshold() {
        return threshold;
    }

    public IntersectionObserverInit setThreshold(List<Double> threshold) {
        Objects.requireNonNull(threshold, "threshold");
        for (Double t : threshold) {
            if (t == null || !(t >= 0 && t <= 1)) throw new IllegalArgumentException("threshold は 0〜1（RangeError）: " + t);
        }
        this.threshold = threshold.isEmpty() ? List.of(0.0) : List.copyOf(threshold);
        return this;
    }

    public IntersectionObserverInit setThreshold(double... threshold) {
        Double[] boxed = new Double[threshold.length];
        for (int i = 0; i < threshold.length; i++) boxed[i] = threshold[i];
        return setThreshold(List.of(boxed));
    }
}
