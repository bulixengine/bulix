package io.github.bulixengine.core.l2_document.dom.node_tree;

import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.function.Supplier;

/**
 * 節ごとの状態の置き場（BX-386）: 持ち主（ビューの対話状態・スクロール量）がこれを 1 つ持ち、値は節の側（{@link NodeRare}）に置く。文書やビューに
 * 節を鍵にした表は無いので、消し忘れる所も、弱い参照の表も要らない。
 *
 * <ul>
 *   <li>文書から外れた部分木の値は、外すときに 1 度に捨てる（{@link #dropAll}）。戻した節は前の状態を持たない。</li>
 *   <li>1 つの DOM を複数の持ち主が読んでも混ざらない（値は置き場の印ごと）。持ち主が手放された値は、次に値を置くときに除く。</li>
 *   <li>番号を持たない節（描画が作る仮想の節）にも置ける。</li>
 * </ul>
 *
 * <p>読むのは確保も同期もしない。値を作る口だけを節で同期する。値から持ち主を強く指さないこと（節が生きる間、持ち主が残る）。</p>
 */
public final class NodeSlot<T> {
    /** 節に置く値 1 つ（不変の並び）。 */
    static final class Entry {
        private final WeakReference<?> slot;
        private final Object value;
        @Nullable
        private final Entry next;

        private Entry(WeakReference<?> slot, Object value, @Nullable Entry next) {
            this.slot = slot;
            this.value = value;
            this.next = next;
        }

        /** 持ち主が残っている値だけの並び（{@code drop} の値は除く）。 */
        @Nullable
        private static Entry live(@Nullable Entry e, @Nullable WeakReference<?> drop) {
            if (e == null) return null;
            Entry rest = live(e.next, drop);
            if (e.slot == drop || e.slot.get() == null) return rest;
            return rest == e.next ? e : new Entry(e.slot, e.value, rest);
        }
    }

    /** 節に書く印（節から置き場を生かさない）。 */
    private final WeakReference<NodeSlot<T>> mark = new WeakReference<>(this);

    /** 節 {@code n} の値（無ければ null）。 */
    @Nullable
    @SuppressWarnings("unchecked")
    public T get(HtmlNode n) {
        NodeRare r = n.rare;
        if (r == null) return null;
        for (Entry e = r.slots; e != null; e = e.next) if (e.slot == mark) return (T) e.value;
        return null;
    }

    /** 節 {@code n} の値（無ければ {@code make} で作って置く）。 */
    public T getOrCreate(HtmlNode n, Supplier<? extends T> make) {
        T found = get(n);
        if (found != null) return found;
        synchronized (n) {
            found = get(n);
            if (found != null) return found;
            T made = make.get();
            NodeRare r = n.rare();
            r.slots = new Entry(mark, made, Entry.live(r.slots, null));
            return made;
        }
    }

    /** 節 {@code n} の値を捨てる。 */
    public void remove(HtmlNode n) {
        if (get(n) == null) return;
        synchronized (n) {
            n.rare.slots = Entry.live(n.rare.slots, mark);
        }
    }

    /** 部分木 {@code subtree} の節の値を、どの持ち主のものも捨てる（文書から外れた）。 */
    static void dropAll(HtmlNode subtree) {
        if (subtree.rare != null) subtree.rare.slots = null;
        for (HtmlNode c : subtree.children) dropAll(c);
    }
}
