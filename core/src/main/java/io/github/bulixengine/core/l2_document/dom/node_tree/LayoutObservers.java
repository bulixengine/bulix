package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.host.ErrorReport;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 文書のレイアウトの観測者（{@code ResizeObserver}・{@code IntersectionObserver}）の列。文書がビューに入っている間だけ要り、寿命の終わりに観測ごと
 * 終える（{@link #end}。BX-382。もうレイアウトされないので、知らせは二度と起きない）。観測者は弱く指す（生かすのは対象の節。{@link Observations}）。この文書に対象の
 * 無くなった観測者は、次の知らせで抜く。
 */
final class LayoutObservers {
    private final List<WeakReference<LayoutObserver>> observers = new CopyOnWriteArrayList<>();
    /** 最初の知らせを待つ観測者がいるか。 */
    boolean added;
    private boolean delivering;

    void add(LayoutObserver observer) {
        added = true;
        for (WeakReference<LayoutObserver> o : observers) if (o.get() == observer) return;
        observers.add(new WeakReference<>(observer));
    }

    /** 文書 {@code doc} の節の観測を全て終える: 持ち続けられた節から、利用者のコールバックへ届かないようにする。 */
    void end(HtmlDocument doc) {
        for (WeakReference<LayoutObserver> ref : observers) {
            LayoutObserver observer = ref.get();
            if (observer != null) Observations.endAll(observer.observations().in(doc));
        }
        observers.clear();
        added = false;
    }

    void deliver(HtmlDocument doc, DomWindow window) {
        if (delivering) return;
        added = false;
        if (observers.isEmpty()) return;
        delivering = true;
        try {
            for (WeakReference<LayoutObserver> ref : observers) {
                LayoutObserver observer = ref.get();
                List<Observations.Observation> here = observer == null ? List.of() : observer.observations().in(doc);
                if (here.isEmpty()) {
                    observers.remove(ref);
                    continue;
                }
                try {
                    window.runCallback(() -> observer.layoutUpdated(here)); // 観測者のコールバックごとに checkpoint
                } catch (RuntimeException e) { // 他の観測や描画は止めない
                    window.errors().report(ErrorReport.Source.OBSERVER, observer.kind(), e);
                }
            }
        } finally {
            delivering = false;
        }
    }
}
