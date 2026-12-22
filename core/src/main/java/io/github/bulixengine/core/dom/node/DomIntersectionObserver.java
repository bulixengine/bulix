package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.IntersectionObserver;
import io.github.bulixengine.web.IntersectionObserverCallback;
import io.github.bulixengine.web.IntersectionObserverEntry;
import io.github.bulixengine.web.IntersectionObserverInit;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * {@link IntersectionObserver} の実装（{@code Window#newIntersectionObserver}）。見えている割合が境目（{@code threshold}）をまたいだ
 * とき、と観測を始めた後の最初のレイアウトで知らせる。知らせは文書のレイアウトが確定した後（{@link HtmlDocument#notifyLayoutObservers}）。
 */
final class DomIntersectionObserver implements IntersectionObserver, LayoutObserver {

    private record Entry(Element target, boolean intersecting, double ratio, DOMRect bounds, DOMRect visible)
            implements IntersectionObserverEntry {
        @Override public Element getTarget() { return target; }

        @Override public boolean isIntersecting() { return intersecting; }

        @Override public double getIntersectionRatio() { return ratio; }

        @Override public DOMRect getBoundingClientRect() { return bounds; }

        @Override public DOMRect getIntersectionRect() { return visible; }
    }

    private final IntersectionObserverCallback callback;
    private final @Nullable Element root;
    private final List<Double> thresholds;
    /** 対象 → 前に知らせた段（境目の何番目を越えたか。未通知は -1）。 */
    private final Map<HtmlElement, Integer> observed = new LinkedHashMap<>();
    private final Map<HtmlElement, HtmlDocument> owners = new LinkedHashMap<>();

    DomIntersectionObserver(IntersectionObserverCallback callback, IntersectionObserverInit init) {
        this.callback = Objects.requireNonNull(callback, "callback");
        this.root = init.getRoot();
        List<Double> sorted = new ArrayList<>(init.getThreshold());
        sorted.sort(null);
        this.thresholds = List.copyOf(sorted);
    }

    @Nullable
    @Override
    public Element getRoot() {
        return root;
    }

    @Override
    public List<Double> getThresholds() {
        return thresholds;
    }

    @Override
    public void observe(Element target) {
        if (!(target instanceof HtmlElement el) || observed.containsKey(el)) return;
        observed.put(el, -1);
        if (el.getOwnerDocument() instanceof HtmlDocument doc) {
            owners.put(el, doc);
            doc.addLayoutObserver(this);
        }
    }

    @Override
    public void unobserve(Element target) {
        observed.remove(target);
        owners.remove(target);
    }

    @Override
    public void disconnect() {
        for (HtmlDocument doc : new ArrayList<>(owners.values())) doc.removeLayoutObserver(this);
        observed.clear();
        owners.clear();
    }

    @Override
    public String kind() {
        return "IntersectionObserver";
    }

    @Override
    public void layoutUpdated() {
        List<IntersectionObserverEntry> changed = new ArrayList<>();
        for (Map.Entry<HtmlElement, Integer> e : observed.entrySet()) {
            HtmlElement target = e.getKey();
            DOMRect bounding = target.getBoundingClientRect();
            DOMRect visible = target.visibleClientRect(root instanceof HtmlElement r ? r : null);
            double area = bounding.getWidth() * bounding.getHeight();
            boolean intersecting = visible.getWidth() > 0 && visible.getHeight() > 0;
            double ratio = area > 0 ? (visible.getWidth() * visible.getHeight()) / area : 0;
            int stage = 0;
            if (intersecting) {
                stage = 1;
                for (int i = 0; i < thresholds.size(); i++) {
                    double t = thresholds.get(i);
                    if (ratio >= t && t > 0) stage = i + 1;
                }
            }
            if (e.getValue() != stage) {
                e.setValue(stage);
                changed.add(new Entry(target, intersecting, ratio, bounding, visible));
            }
        }
        if (!changed.isEmpty()) callback.call(List.copyOf(changed), this);
    }
}
