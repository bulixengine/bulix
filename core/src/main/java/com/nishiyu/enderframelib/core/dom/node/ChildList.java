package com.nishiyu.enderframelib.core.dom.node;

import com.nishiyu.enderframelib.core.kernel.CompactList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * 子の並び。外（{@link NodeState#children()}）へは読み取り専用で渡し、{@code List} の変える操作は
 * {@link UnsupportedOperationException} にする（M5-4 ①。表現を替えられるよう、変更の入口をこのパッケージに閉じる）。
 * 変更は DOM の木の操作（{@link TreeOps}）と構築の口（{@link NodeState#appendChildQuiet} ほか）が下の
 * パッケージの中の操作で行い、id 索引・番号・セレクタの索引へ反映する。
 *
 * <p>子の並びが木の形の唯一の正本で、各子の位置（{@link HtmlNode#siblingIndex}）も変更のたびにここで保つ
 * （M5-1。前後の兄弟・{@link #indexOf} が O(1) になる）。変更は {@link CompactList} の基本の操作へ直接降ろし、
 * 自分の上書きを二重に通らないようにする（以前は {@code remove(Object)}・{@code removeIf} が節を 2 回外していた）。</p>
 *
 * <p>外す子が既に別の親へ結ばれていれば（パーサの adoption agency は子を新しい親へ足してから古い並びを空にする）、
 * この並びから抜くだけにする。位置・並びに載っている印・id 索引・番号は新しい親の側のもの（M5-2）。</p>
 */
final class ChildList extends CompactList<HtmlNode> {

    /** 子の並びの持ち主（A8 で {@code HtmlNode} の内部クラスから分けた。以前の暗黙の外側参照と同じ 1 欄）。 */
    private final HtmlNode owner;

    ChildList(HtmlNode owner) {
        this.owner = owner;
    }

    /** 外す子がまだこの並びの持ち主の子か（別の親へ移った子は抜くだけで、外れた扱いにしない）。 */
    private boolean stillOurs(HtmlNode n) {
        return n.parent == null || n.parent == owner;
    }

    /** 並びから抜いた子を外れた扱いにする（別の親へ移っていなければ）。 */
    private void detach(HtmlNode n) {
        if (!stillOurs(n)) return;
        n.siblingIndex = -1;
        owner.childDetached(n);
    }

    /** {@code from} 以降の子の位置を付け直す。 */
    private void reindexFrom(int from) {
        for (int i = Math.max(0, from), n = size(); i < n; i++) get(i).siblingIndex = i;
    }

    @Override
    public int indexOf(Object o) {
        if (o instanceof HtmlNode n) {
            int i = n.siblingIndex;
            if (i >= 0 && i < size() && get(i) == n) return i;
        }
        return super.indexOf(o);
    }

    @Override
    public boolean contains(Object o) {
        return indexOf(o) >= 0;
    }

    // ---- パッケージの中の変更 ----

    void append(HtmlNode node) {
        super.add(node);
        node.siblingIndex = size() - 1;
        owner.childAttached(node);
    }

    void insert(int index, HtmlNode node) {
        super.add(index, node);
        reindexFrom(index);
        owner.childAttached(node);
    }

    void insertAll(int index, Collection<? extends HtmlNode> nodes) {
        List<HtmlNode> added = new ArrayList<>(nodes);
        if (added.isEmpty()) return;
        if (added.size() == 1) super.add(index, added.get(0));
        else super.addAll(index, added);
        reindexFrom(index);
        for (HtmlNode n : added) owner.childAttached(n);
    }

    HtmlNode removeAt(int index) {
        HtmlNode removed = super.remove(index);
        reindexFrom(index);
        detach(removed);
        return removed;
    }

    boolean removeNode(HtmlNode node) {
        int i = indexOf(node);
        if (i < 0) return false;
        removeAt(i);
        return true;
    }

    boolean removeWhere(Predicate<? super HtmlNode> filter) {
        List<HtmlNode> removed = new ArrayList<>();
        int first = -1;
        for (int i = size() - 1; i >= 0; i--) {
            HtmlNode n = get(i);
            if (!filter.test(n)) continue;
            super.remove(i);
            removed.add(n);
            first = i;
        }
        if (removed.isEmpty()) return false;
        reindexFrom(first);
        for (int i = removed.size() - 1; i >= 0; i--) detach(removed.get(i)); // 文書順に外す
        return true;
    }

    void removeEvery() {
        List<HtmlNode> removed = new ArrayList<>(this);
        super.clear();
        removed.forEach(this::detach);
    }

    // ---- 外からは変えられない（List の変える操作） ----

    private static UnsupportedOperationException readOnly() {
        return new UnsupportedOperationException("子の並びは読み取り専用。変更は DOM の木の操作か構築の口（appendChildQuiet ほか）を通す");
    }

    @Override
    public boolean add(HtmlNode node) {
        throw readOnly();
    }

    @Override
    public void add(int index, HtmlNode node) {
        throw readOnly();
    }

    @Override
    public boolean addAll(Collection<? extends HtmlNode> nodes) {
        throw readOnly();
    }

    @Override
    public boolean addAll(int index, Collection<? extends HtmlNode> nodes) {
        throw readOnly();
    }

    @Override
    public HtmlNode set(int index, HtmlNode node) {
        throw readOnly();
    }

    @Override
    public HtmlNode remove(int index) {
        throw readOnly();
    }

    @Override
    public boolean remove(Object node) {
        throw readOnly();
    }

    @Override
    public boolean removeIf(Predicate<? super HtmlNode> filter) {
        throw readOnly();
    }

    @Override
    public boolean removeAll(Collection<?> nodes) {
        throw readOnly();
    }

    @Override
    public boolean retainAll(Collection<?> nodes) {
        throw readOnly();
    }

    @Override
    public void clear() {
        throw readOnly();
    }

    @Override
    protected void removeRange(int fromIndex, int toIndex) {
        throw readOnly();
    }

    @Override
    public void replaceAll(UnaryOperator<HtmlNode> operator) {
        throw readOnly();
    }

    @Override
    public void sort(Comparator<? super HtmlNode> c) {
        throw readOnly();
    }
}
