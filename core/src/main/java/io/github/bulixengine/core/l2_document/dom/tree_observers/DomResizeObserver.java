package io.github.bulixengine.core.l2_document.dom.tree_observers;

import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.observer.ResizeObserver;
import io.github.bulixengine.api.observer.ResizeObserverCallback;
import io.github.bulixengine.api.observer.ResizeObserverEntry;
import io.github.bulixengine.core.l2_document.dom.document_context.CssomView;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * {@link ResizeObserver} の実装（{@code Window#newResizeObserver}）。観測を始めた後の最初のレイアウトでも 1 回知らせ（ブラウザと同じ）、
 * 以後は content box の幅・高さが変わったときに知らせる。知らせは文書のレイアウトが確定した後（{@link LayoutObservers#deliver}）。
 */
public final class DomResizeObserver implements ResizeObserver, LayoutObserver {

    private record Entry(Element target, DOMRect contentRect) implements ResizeObserverEntry {
        @Override public Element getTarget() { return target; }

        @Override public DOMRect getContentRect() { return contentRect; }
    }

    private final ResizeObserverCallback callback;
    /** 観測（覚える値は、前に知らせた幅と高さ）。 */
    private final Observations observed = new Observations(this);

    public DomResizeObserver(ResizeObserverCallback callback) {
        this.callback = Objects.requireNonNull(callback, "callback");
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
        return "ResizeObserver";
    }

    @Override
    public void layoutUpdated(List<Observations.Observation> here) {
        List<ResizeObserverEntry> changed = new ArrayList<>();
        for (Observations.Observation o : here) {
            HtmlNode target = o.target();
            if (target == null) continue;
            DOMRect rect = CssomView.contentRect(target);
            if (rect == null) rect = new DOMRect();
            if (Double.compare(o.seenA, rect.getWidth()) != 0 || Double.compare(o.seenB, rect.getHeight()) != 0) {
                o.seenA = rect.getWidth();
                o.seenB = rect.getHeight();
                changed.add(new Entry((Element) target, rect));
            }
        }
        if (!changed.isEmpty()) callback.call(List.copyOf(changed), this);
    }
}
