package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l1_base.primitives.CompactList;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * 子の並び。外（{@link HtmlNode#children()}）へは読み取り専用で渡し、{@code List} の変える操作は
 * {@code UnsupportedOperationException} にする（BX-221 ①。表現を替えられるよう、変更の入口をこのパッケージに閉じる）。
 * 変更は DOM の木の操作（{@link TreeOps}）と知らせない構築の口（{@link NodeBuild}）が下の
 * パッケージの中の操作で行い、id 索引・番号・セレクタの索引へ反映する。
 *
 * <p>子の並びが木の形の唯一の正本で、各子の位置（{@link HtmlNode#siblingIndex}）も変更のたびにここで保つ
 * （BX-198。前後の兄弟・{@link #indexOf} が O(1) になる）。変更は {@link CompactList} の基本の操作へ直接降ろし、
 * 自分の上書きを二重に通らないようにする（以前は {@code remove(Object)}・{@code removeIf} が節を 2 回外していた）。</p>
 *
 * <p>外す子が既に別の親へ結ばれていれば（パーサの adoption agency は子を新しい親へ足してから古い並びを空にする）、
 * この並びから抜くだけにする。位置・並びに載っている印・id 索引・番号は新しい親の側のもの（BX-199）。</p>
 */
final class ChildList extends CompactList<HtmlNode> {

    /** 子の並びの持ち主（BX-102 で {@code HtmlNode} の内部クラスから分けた。以前の暗黙の外側参照と同じ 1 欄）。 */
    private final HtmlNode owner;
    /**
     * 先頭から何個の子の {@link HtmlNode#elementIndex} が正しいか（BX-265）。変更は位置を付け直す代わりにこれを下げるだけにし、
     * 読むときに下げた所から読む子まで数え直す（1 個ずつ外す・足すたびに残り全部を数え直すと、千個の子を外す手が数を数える分だけ遅くなった）。
     */
    private int elementsValid;
    /** 数える要素（{@link HtmlNode#countsAsSiblingElement}）の子の数。{@link #elementsValid} が並びの長さのときだけ正しい。 */
    private int elementCount;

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
        DocumentLink.detached(owner, n);
    }

    /** {@code from} 以降の子の位置を付け直し、数える要素の中の位置は {@code from} から古いとする。 */
    private void reindexFrom(int from) {
        int start = Math.max(0, from);
        for (int i = start, n = size(); i < n; i++) get(i).siblingIndex = i;
        // 1 個前から数え直す（末尾を外したときも、読むときに数え直しが走って要素の数が付け直る）
        elementsValid = Math.min(elementsValid, Math.max(0, start - 1));
    }

    /** 位置 {@code i} の子までにある数える要素の数（{@code i} は数えてある子。-1 なら 0）。 */
    private int elementsAfter(int i) {
        if (i < 0) return 0;
        HtmlNode prev = get(i);
        return prev.elementIndex + (prev.countsAsSiblingElement() ? 1 : 0);
    }

    /** 並びの中の {@code c} の、数える要素の中の 0 始まりの位置（{@code fromEnd} なら末尾から）。古い所から読む所まで数え直す。 */
    int elementPosition(HtmlNode c, boolean fromEnd) {
        int upTo = fromEnd ? size() : c.siblingIndex + 1;
        if (elementsValid < upTo) {
            int e = elementsAfter(elementsValid - 1);
            for (int i = elementsValid; i < upTo; i++) {
                HtmlNode n = get(i);
                n.elementIndex = e;
                if (n.countsAsSiblingElement()) e++;
            }
            elementsValid = upTo;
            if (upTo == size()) elementCount = e;
        }
        return fromEnd ? elementCount - 1 - c.elementIndex : c.elementIndex;
    }

    @Override
    public int indexOf(Object o) {
        return o instanceof HtmlNode n && holds(n) ? n.siblingIndex : super.indexOf(o);
    }

    @Override
    public boolean contains(Object o) {
        return indexOf(o) >= 0;
    }

    // ---- パッケージの中の変更 ----

    void append(HtmlNode node) {
        super.add(node);
        node.siblingIndex = size() - 1;
        if (elementsValid == size() - 1) { // 前が全て数えてあれば続けて数える（末尾へ足すだけの構築で数え直さない）
            node.elementIndex = elementsAfter(size() - 2);
            elementCount = node.elementIndex + (node.countsAsSiblingElement() ? 1 : 0);
            elementsValid = size();
        }
        DocumentLink.attached(owner, node);
    }

    void insert(int index, HtmlNode node) {
        super.add(index, node);
        reindexFrom(index);
        DocumentLink.attached(owner, node);
    }

    void insertAll(int index, Collection<? extends HtmlNode> nodes) {
        List<HtmlNode> added = new ArrayList<>(nodes);
        if (added.isEmpty()) return;
        put(index, added);
        for (HtmlNode n : added) DocumentLink.attached(owner, n);
    }

    /** 載せて位置を付け直すだけ（加わった知らせは呼ぶ側）。 */
    private void put(int index, List<HtmlNode> nodes) {
        if (nodes.size() == 1) super.add(index, nodes.getFirst());
        else super.addAll(index, nodes);
        reindexFrom(index);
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

    void removeEvery() {
        List<HtmlNode> removed = new ArrayList<>(this);
        super.clear();
        elementsValid = 0;
        elementCount = 0;
        removed.forEach(this::detach);
    }

    /**
     * 並びを {@code next} にする。前からいる子は付いたまま（番号・フォーカス・開いた Top Layer を失わない）順だけが替わり、消えた子だけが外れ、
     * 増えた子だけが加わる。
     */
    void arrange(Collection<? extends HtmlNode> next) {
        List<HtmlNode> before = new ArrayList<>(this), now = new ArrayList<>(next), added = new ArrayList<>();
        for (HtmlNode n : now) if (!holds(n)) added.add(n);
        super.clear();
        for (HtmlNode n : before) n.siblingIndex = -1;
        put(0, now);
        for (HtmlNode n : before) {
            if (n.siblingIndex >= 0) continue;
            detach(n);
            n.parent = null;
        }
        for (HtmlNode n : added) {
            n.parent = owner;
            DocumentLink.attached(owner, n);
        }
    }

    /** {@code n} がこの並びに載っているか（探さずに、位置で答える）。 */
    private boolean holds(HtmlNode n) {
        int i = n.siblingIndex;
        return i >= 0 && i < size() && get(i) == n;
    }

    // ---- 外からは変えられない（List の変える操作） ----

    private static UnsupportedOperationException readOnly() {
        return new UnsupportedOperationException("子の並びは読み取り専用。変更は DOM の木の操作か構築の口（NodeBuild）を通す");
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
