package io.github.bulixengine.core.l2_document.dom.tree_observers;

import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.observer.IntersectionObserver;
import io.github.bulixengine.api.observer.IntersectionObserverCallback;
import io.github.bulixengine.api.observer.IntersectionObserverEntry;
import io.github.bulixengine.api.observer.IntersectionObserverInit;
import io.github.bulixengine.core.l2_document.dom.document_context.CssomView;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * {@link IntersectionObserver} の実装（{@code Window#newIntersectionObserver}）。見えている割合が境目（{@code threshold}）をまたいだ
 * とき、と観測を始めた後の最初のレイアウトで知らせる。知らせは文書のレイアウトが確定した後（{@link LayoutObservers#deliver}）。
 */
public final class DomIntersectionObserver implements IntersectionObserver, LayoutObserver {

    private record Entry(Element target, boolean intersecting, double ratio, DOMRect bounds, DOMRect visible)
            implements IntersectionObserverEntry {
        @Override public Element getTarget() { return target; }

        @Override public boolean isIntersecting() { return intersecting; }

        @Override public double getIntersectionRatio() { return ratio; }

        @Override public DOMRect getBoundingClientRect() { return bounds; }

        @Override public DOMRect getIntersectionRect() { return visible; }
    }

    private final IntersectionObserverCallback callback;
    /** 見える範囲の要素（ビューポートなら null）。弱く指し、もう無ければ何も交わらない（Intersection Observer §3.2.1）。 */
    private final @Nullable WeakReference<Element> root;
    private final List<Double> thresholds;
    /** 観測（覚える値は、前に知らせた段。境目の何番目を越えたか）。 */
    private final Observations observed = new Observations(this);

    public DomIntersectionObserver(IntersectionObserverCallback callback, IntersectionObserverInit init) {
        this.callback = Objects.requireNonNull(callback, "callback");
        this.root = init.getRoot() == null ? null : new WeakReference<>(init.getRoot());
        List<Double> sorted = new ArrayList<>(init.getThreshold());
        sorted.sort(null);
        this.thresholds = List.copyOf(sorted);
    }

    @Nullable
    @Override
    public Element getRoot() {
        return root == null ? null : root.get();
    }

    @Override
    public List<Double> getThresholds() {
        return thresholds;
    }

    @Override
    public void observe(Element target) {
        if (target instanceof HtmlNode el) observed.add(el);
    }

    @Override
    public void unobserve(Element target) {
        if (target instanceof HtmlNode el) observed.remove(el);
    }

    @Override
    public void disconnect() {
        observed.clear();
    }

    @Override
    public Observations observations() {
        return observed;
    }

    @Override
    public String kind() {
        return "IntersectionObserver";
    }

    @Override
    public void layoutUpdated(List<Observations.Observation> here) {
        Element within = getRoot();
        if (root != null && within == null) return;
        List<IntersectionObserverEntry> changed = new ArrayList<>();
        for (Observations.Observation o : here) {
            HtmlNode target = o.target();
            if (target == null) continue;
            DOMRect bounding = CssomView.boundingClientRect(target);
            DOMRect visible = CssomView.visibleClientRect(target, within instanceof HtmlNode r ? r : null);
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
            if (o.seenA != stage) {
                o.seenA = stage;
                changed.add(new Entry((Element) target, intersecting, ratio, bounding, visible));
            }
        }
        if (!changed.isEmpty()) callback.call(List.copyOf(changed), this);
    }
}
