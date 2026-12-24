package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.host.ErrorReport;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 文書のレイアウトの観測者（{@code ResizeObserver}・{@code IntersectionObserver}）の列。文書がビューに入っている間だけ要り、寿命の終わりに文書が丸ごと
 * 手放す（M6a-10。もうレイアウトされないので、知らせは二度と起きない）。
 */
final class LayoutObservers {
    private final List<LayoutObserver> observers = new CopyOnWriteArrayList<>();
    /** 最初の知らせを待つ観測者がいるか。 */
    boolean added;
    private boolean delivering;

    void add(LayoutObserver observer) {
        if (!observers.contains(observer)) observers.add(observer);
        added = true;
    }

    void remove(LayoutObserver observer) { observers.remove(observer); }

    void deliver(DomWindow window) {
        if (delivering) return;
        added = false;
        if (observers.isEmpty()) return;
        delivering = true;
        try {
            for (LayoutObserver observer : observers) {
                try {
                    window.runCallback(observer::layoutUpdated); // 観測者のコールバックごとに checkpoint
                } catch (RuntimeException e) { // 他の観測や描画は止めない
                    window.errors().report(ErrorReport.Source.OBSERVER, observer.kind(), e);
                }
            }
        } finally {
            delivering = false;
        }
    }
}
