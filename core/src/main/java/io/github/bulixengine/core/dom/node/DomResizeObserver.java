package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.DOMRect;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.ResizeObserver;
import io.github.bulixengine.web.ResizeObserverCallback;
import io.github.bulixengine.web.ResizeObserverEntry;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * {@link ResizeObserver} の実装（{@code Window#newResizeObserver}）。観測を始めた後の最初のレイアウトでも 1 回知らせ（ブラウザと同じ）、
 * 以後は content box の幅・高さが変わったときに知らせる。知らせは文書のレイアウトが確定した後（{@link HtmlDocument#notifyLayoutObservers}）。
 */
final class DomResizeObserver implements ResizeObserver, LayoutObserver {

    private record Entry(Element target, DOMRect contentRect) implements ResizeObserverEntry {
        @Override public Element getTarget() { return target; }

        @Override public DOMRect getContentRect() { return contentRect; }
    }

    private final ResizeObserverCallback callback;
    /** 対象 → 前に知らせた幅・高さ（未通知は NaN）。 */
    private final Map<HtmlElement, double[]> observed = new LinkedHashMap<>();
    private final Map<HtmlElement, HtmlDocument> owners = new LinkedHashMap<>();

    DomResizeObserver(ResizeObserverCallback callback) {
        this.callback = Objects.requireNonNull(callback, "callback");
    }

    @Override
    public void observe(Element target) {
        if (!(target instanceof HtmlElement el) || observed.containsKey(el)) return;
        observed.put(el, new double[]{Double.NaN, Double.NaN});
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
        return "ResizeObserver";
    }

    @Override
    public void layoutUpdated() {
        List<ResizeObserverEntry> changed = new ArrayList<>();
        for (Map.Entry<HtmlElement, double[]> e : observed.entrySet()) {
            DOMRect rect = e.getKey().contentRect();
            if (rect == null) rect = new DOMRect();
            double[] last = e.getValue();
            if (Double.compare(last[0], rect.getWidth()) != 0 || Double.compare(last[1], rect.getHeight()) != 0) {
                last[0] = rect.getWidth();
                last[1] = rect.getHeight();
                changed.add(new Entry(e.getKey(), rect));
            }
        }
        if (!changed.isEmpty()) callback.call(List.copyOf(changed), this);
    }
}
