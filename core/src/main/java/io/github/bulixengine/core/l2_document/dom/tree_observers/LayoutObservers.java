package io.github.bulixengine.core.l2_document.dom.tree_observers;

import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;
import io.github.bulixengine.host.ErrorReport;

import java.lang.ref.WeakReference;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 文書のレイアウトの観測者（{@code ResizeObserver}・{@code IntersectionObserver}）の列。文書がビューに入っている間だけ要り、寿命の終わりに観測ごと
 * 終える（{@link #end}。BX-382。もうレイアウトされないので、知らせは二度と起きない）。観測者は弱く指す（生かすのは対象の節。{@link Observations}）。この文書に対象の
 * 無くなった観測者は、次の知らせで抜く。
 */
public final class LayoutObservers {
    private static final NodeSlot<LayoutObservers> OF_DOCUMENT = NodeSlot.lasting();

    private final DocumentContext document;
    private final List<WeakReference<LayoutObserver>> observers = new CopyOnWriteArrayList<>();
    /** 最初の知らせを待つ観測者がいるか。 */
    private boolean added;
    private boolean delivering;

    private LayoutObservers(DocumentContext document) { this.document = document; }

    /** 文書 {@code document} の観測者の列（無ければ作る）。 */
    static LayoutObservers of(DocumentContext document) {
        return OF_DOCUMENT.getOrCreate(document.asNode(), () -> new LayoutObservers(document));
    }

    /** 文書 {@code document} に、最初の知らせを待つ観測者がいるか（{@link #add} の後、まだ {@link #deliver} していない）。 */
    public static boolean waiting(DocumentContext document) {
        LayoutObservers o = OF_DOCUMENT.get(document.asNode());
        return o != null && o.added;
    }

    /** レイアウトの後に、大きさや見え方の変わった対象を、文書 {@code document} の観測者へ知らせる。 */
    public static void deliver(DocumentContext document) {
        LayoutObservers o = OF_DOCUMENT.get(document.asNode());
        if (o != null) o.deliver();
    }

    /** 文書 {@code document} の節の観測を全て終える: 持ち続けられた節から、利用者のコールバックへ届かないようにする。 */
    public static void end(DocumentContext document) {
        LayoutObservers o = OF_DOCUMENT.get(document.asNode());
        if (o != null) o.end();
    }

    /**
     * 監視を始めた（観測者を足した、または観測者が新しい対象を足した）: 次のフレームで、レイアウトが変わらなくても観測者へ知らせる
     * （監視の最初の 1 回。Intersection Observer §3.2.5・Resize Observer §3.4）。
     */
    void add(LayoutObserver observer) {
        if (document.ended()) return;
        added = true;
        for (WeakReference<LayoutObserver> o : observers) if (o.get() == observer) return;
        observers.add(new WeakReference<>(observer));
    }

    private void end() {
        for (WeakReference<LayoutObserver> ref : observers) {
            LayoutObserver observer = ref.get();
            if (observer != null) Observations.endAll(observer.observations().in(document));
        }
        observers.clear();
        added = false;
    }

    private void deliver() {
        if (delivering) return;
        added = false;
        if (observers.isEmpty()) return;
        delivering = true;
        try {
            for (WeakReference<LayoutObserver> ref : observers) {
                LayoutObserver observer = ref.get();
                List<Observations.Observation> here = observer == null ? List.of() : observer.observations().in(document);
                if (here.isEmpty()) {
                    observers.remove(ref);
                    continue;
                }
                try {
                    document.microtasks().runCallback(() -> observer.layoutUpdated(here)); // 観測者のコールバックごとに checkpoint
                } catch (RuntimeException e) { // 他の観測や描画は止めない
                    document.microtasks().errors().report(ErrorReport.Source.OBSERVER, observer.kind(), e);
                }
            }
        } finally {
            delivering = false;
        }
    }
}
