package io.github.bulixengine.core.l3_layout.inline;

import io.github.bulixengine.core.l2_document.css.style.Style;
import io.github.bulixengine.core.l3_layout.fragment.Baselines;
import io.github.bulixengine.core.l3_layout.fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.fragment.VerticalAlign;
import io.github.bulixengine.core.l3_layout.inline.InlineSpans.Open;

/**
 * 組んでいる行の高さと、項目の縦の揃え（{@link InlineLineBuilder} の作業域。CSS 2.2 §10.8.1）。行の高さはベースラインより上の最大 ＋ 下の
 * 最大で、{@code vertical-align} の持ち上げはインラインの祖先の分を足し合わせ、top / bottom の部分木は行を閉じるときに寄せる
 * （{@link AlignedSubtrees}）。BX-345 ⑱ で行を組む側から分けた。
 */
final class LineExtent {
    private final Style container;
    private final LayoutSession s;
    private final float strutAsc, strutDesc;
    /** 今の行のベースラインより上と下。 */
    private float asc, desc;
    /** top / bottom の項目を寄せる揃えの部分木（最初の top / bottom の項目で作る）。 */
    AlignedSubtrees trees;
    /**
     * 今の項目の揃え（{@link VerticalAlign}）・持ち上げ量（top / bottom なら揃えの部分木の根のベースラインから）と、部分木の根の箱（自分が根の原子は
     * null で、部分木は {@code tree}）。
     */
    byte align;
    float raise;
    private Open root;
    private int tree = -1;

    LineExtent(Style container, Style firstLine, LayoutSession s) {
        this.container = container;
        this.s = s;
        strutAsc = Baselines.alignBaseline(container, s, s.writingMode());
        strutDesc = Baselines.lineHeight(container, s.face(container)) - strutAsc;
        asc = strutAsc;
        desc = strutDesc;
        if (firstLine == null) return;
        // 最初の行の根の箱の支柱は ::first-line の書体と line-height（CSS Pseudo 4 §2.2.1。BX-345 ⑭。以前は要素のままで、空の行が低かった）
        asc = Baselines.alignBaseline(firstLine, s, s.writingMode());
        desc = Baselines.lineHeight(firstLine, s.face(firstLine)) - asc;
    }

    /** 最初の行は、外側のマーカー {@code marker}（ベースラインを行に揃える。無ければ null）の箱も収める（{@code OutsideMarker}）。 */
    void first(LayoutFragment marker) {
        if (marker == null || Float.isNaN(marker.firstBaseline)) return;
        asc = Math.max(asc, marker.firstBaseline);
        desc = Math.max(desc, marker.height - marker.firstBaseline);
    }

    /** 支柱（容器の書体と line-height の箱）だけの行の高さ。 */
    float strut() {
        return strutAsc + strutDesc;
    }

    /** 開いている箱 {@code in}（無ければ容器）の中の項目の親のスタイル。 */
    Style parent(Open in) {
        return in == null ? container : in.box.style;
    }

    /**
     * 箱 {@code in}（無ければ容器）の中の項目の揃えと持ち上げ量。文字（{@code self} が null）は箱のもの、原子と開く箱（{@code self}。高さ {@code h}・
     * ベースラインより上 {@code above} の箱。インライン要素は自分の line-height の箱）はそれに自分の {@code vertical-align} を足す。top / bottom なら
     * 自分が揃えの部分木の根で、持ち上げはそこから（CSS 2.2 §10.8.1。BX-308 ②）。箱の持ち上げは箱を開くときに 1 回だけ決め、中身に依らない
     * （BX-345 ㉓。以前は中の項目ごとにその項目の高さで決め直し、text-top・text-bottom・middle の要素の背景・書体の違う中身が別々の高さに出た）。
     */
    void align(Style self, float h, float above, Open in) {
        align = in == null ? VerticalAlign.BASELINE : in.align;
        raise = in == null ? 0 : in.raise;
        root = in == null ? null : in.alignRoot;
        tree = -1;
        if (self == null || VerticalAlign.isBaseline(self)) return;
        byte k = VerticalAlign.kind(self);
        if (k == VerticalAlign.BASELINE) {
            raise += VerticalAlign.raise(self, parent(in), h, above, s);
            return;
        }
        align = k;
        raise = 0;
        root = null;
    }

    /** 今の項目を開く箱 {@code ob} の揃えの根: 自分が top / bottom なら、外側の根か自分。 */
    void rootOf(Open ob) {
        if (align != VerticalAlign.BASELINE) ob.alignRoot = root != null ? root : ob;
    }

    /** 今の項目の揃えの部分木（この行の。ベースラインに揃える項目は -1）。根の箱の部分木は行ごとに 1 つ作る。 */
    int tree() {
        if (align == VerticalAlign.BASELINE) return -1;
        if (root == null) {
            if (tree < 0) tree = trees().add(align == VerticalAlign.BOTTOM); // 自分が top / bottom の原子: 原子 1 つの部分木
            return tree;
        }
        if (root.lineTree < 0) root.lineTree = trees().add(align == VerticalAlign.BOTTOM);
        return root.lineTree;
    }

    private AlignedSubtrees trees() {
        if (trees == null) trees = new AlignedSubtrees();
        return trees;
    }

    /** 今の項目（ベースラインより上 {@code a}・下 {@code d}）で行の高さか、top / bottom の項目なら揃えの部分木の広がりを広げる。 */
    void grow(float a, float d) {
        if (align == VerticalAlign.BASELINE) {
            asc = Math.max(asc, a + raise);
            desc = Math.max(desc, d - raise);
        } else {
            int t = tree(); // 部分木を作ってから広げる（trees は最初の部分木で作る）
            trees.grow(t, a + raise, d - raise);
        }
    }

    /**
     * 今の行に分のある箱 {@code ob} は、中身が無くても自分の line-height の箱（字と同じ組み方）で行を広げる（CSS 2 §10.8。BX-345 ⑭。開始端ごと
     * 次の行へ移る箱は今の行を広げない。⑱）。今の項目の揃えは変えない。
     */
    void strut(Open ob) {
        byte a = align;
        float r = raise;
        Open t = root;
        align = ob.align;
        raise = ob.raise;
        root = ob.alignRoot;
        grow(ob.strutAsc, ob.lineHeight - ob.strutAsc);
        align = a;
        raise = r;
        root = t;
    }

    /** 今の行の高さ。 */
    float height() {
        return Math.max(asc + desc, trees == null ? 0 : trees.maxHeight());
    }

    /** 今の項目（ベースラインより上 {@code a}・下 {@code d}）を置いたときの行の高さ。 */
    float with(float a, float d) {
        float h = align == VerticalAlign.BASELINE ? Math.max(asc, a + raise) + Math.max(desc, d - raise) : Math.max(asc + desc, a + d);
        return trees == null ? h : Math.max(h, trees.maxHeight());
    }

    /** 閉じる行の、上端からベースラインまで（bottom の高い部分木は行を上へ伸ばす。{@link AlignedSubtrees#ascent}）。 */
    float baseline() {
        return trees == null ? asc : trees.ascent(asc, desc);
    }

    /** 次の行へ（支柱だけの高さから）。 */
    void nextLine() {
        if (trees != null) trees.clear();
        asc = strutAsc;
        desc = strutDesc;
    }
}
