package io.github.bulixengine.core.l3_layout.inline_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LineCut;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.AlignedSubtrees;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 今の行の文字の片（{@link InlineLineBuilder} の作業域。BX-308 ② で行を組む側から分けた）。片ごとの値を並列のプリミティブの配列に持ち、行を
 * 閉じるときに不変の {@link LinePiece} の列にする（{@link #build}）。添字は行に足した順（論理の順）。
 */
final class LinePieces {
    final List<BoxNode> box = new ArrayList<>();
    int[] start = new int[8], end = new int[8];
    float[] x = new float[8], w = new float[8];
    /** 片の前の空白の始まりの x（両端揃えの機会の位置。前に空白が無ければ NaN）。 */
    float[] gapAt = new float[8];
    /** その空白の幅（{@code gapAt} が NaN なら読まない。あふれた行を切る容器の行だけが覚え、ほかは null。BX-345 ㉒）。 */
    private float[] gapW;
    /** 行の末にハイフンで割って描く文字列と、それを付けた片（無ければ null。BX-308 ②。付くのは論理の順の最後の片だけ）。 */
    private String hyphen;
    private int hyphenPiece;
    /** 行を終えた改行（{@link LineFragment.Marks#end()}。改行で終わらない行は null）。 */
    private BoxNode breakBox;
    private int breakAt;
    // 縦の揃え（vertical-align）: 持ち上げ量・揃え・揃えの部分木（AlignedSubtrees の添字。無ければ -1）・並びの上端から行に揃えるベースライン・
    // 並びの高さ・並びの上端から字を描くベースライン・字の下
    float[] raise = new float[8], above = new float[8], height = new float[8], base = new float[8], descent = new float[8];
    byte[] align = new byte[8];
    /** 揃えの部分木の添字（top / bottom の片が出るまで null で、無い片は -1）。 */
    private int[] tree;

    /** {@code cuts} は、あふれた行を切る容器（{@code text-overflow}）の行か。 */
    LinePieces(boolean cuts) {
        if (cuts) gapW = new float[8];
    }

    int size() {
        return box.size();
    }

    boolean isEmpty() {
        return box.isEmpty();
    }

    /** 片を足し、その添字を返す。 */
    int add(BoxNode b, int s, int e, float px, float pw, float gap, float space, byte va, float r, int t, TextRun.Metrics run) {
        int k = box.size();
        if (k == start.length) grow(k * 2);
        box.add(b);
        start[k] = s;
        end[k] = e;
        x[k] = px;
        w[k] = pw;
        gap(k, gap, space);
        raise[k] = r;
        align[k] = va;
        if (t >= 0 && tree == null) {
            tree = new int[start.length];
            Arrays.fill(tree, -1);
        }
        if (tree != null) tree[k] = t;
        above[k] = run.ascent();
        height[k] = run.ascent() + run.descent();
        base[k] = run.glyphBase();
        descent[k] = run.glyphDescent();
        return k;
    }

    /** 片 {@code k} の前の空白の始まり {@code at}（無ければ NaN）と幅を置く。 */
    void gap(int k, float at, float width) {
        gapAt[k] = at;
        if (gapW != null) gapW[k] = width;
    }

    /** 片 {@code k} の前の空白の幅（{@link LineEllipsis} だけが読む）。 */
    float gapWidth(int k) {
        return gapW[k];
    }

    /** 節 {@code b} の {@code start} からの片を、空白だけを挟んで続く直前の片へまとめられるなら、その添字（できなければ -1。タブはまとめない）。 */
    int joinable(BoxNode b, int s) {
        int k = box.size() - 1;
        if (k < 0 || box.get(k) != b || end[k] > s) return -1;
        for (int i = end[k]; i < s; i++) if (b.text.charAt(i) != ' ') return -1;
        return k;
    }

    /** 片 {@code k} を {@code e} まで延ばし、右の端を {@code right} にする（{@link #joinable}）。 */
    void join(int k, int e, float right) {
        end[k] = e;
        w[k] = right - x[k];
    }

    /** 片 {@code k} の末の空白 {@code [at, end)} を別の片にし（並びの最後に足す。視覚の順は {@link BidiLine} が持つ）、その添字を返す。 */
    int split(int k, int at, TextRun.Metrics m) {
        float tail = Math.min(w[k], m.advance(at, end[k]));
        int added = add(box.get(k), at, end[k], x[k] + w[k] - tail, tail, Float.NaN, 0, align[k], raise[k], tree == null ? -1 : tree[k], m);
        end[k] = at;
        w[k] -= tail;
        return added;
    }

    private void grow(int c) {
        start = Arrays.copyOf(start, c);
        end = Arrays.copyOf(end, c);
        x = Arrays.copyOf(x, c);
        w = Arrays.copyOf(w, c);
        gapAt = Arrays.copyOf(gapAt, c);
        if (gapW != null) gapW = Arrays.copyOf(gapW, c);
        raise = Arrays.copyOf(raise, c);
        above = Arrays.copyOf(above, c);
        height = Arrays.copyOf(height, c);
        base = Arrays.copyOf(base, c);
        descent = Arrays.copyOf(descent, c);
        align = Arrays.copyOf(align, c);
        if (tree != null) tree = Arrays.copyOf(tree, c);
    }

    /**
     * 行の片を、視覚の順 {@code order}（null なら足した順）の不変の片にする。縦は文字の並びのベースラインの行のベースラインからのずれ（格子に
     * 丸める）から並びの上端を決めて記録する（描画はそれを読む。BX-308 ④）。top / bottom の片は揃えの部分木 {@code trees} の上端・下端へ寄せる。
     */
    LinePiece[] build(int[] order, float lineH, float asc, AlignedSubtrees trees) {
        int k = box.size();
        LinePiece[] pieces = new LinePiece[k];
        float lineBase = LayoutUnit.snap(asc);
        for (int j = 0; j < k; j++) {
            int i = order == null ? j : order[j];
            int t = tree == null ? -1 : tree[i];
            float ta = t < 0 ? above[i] : trees.above(t), th = t < 0 ? height[i] : trees.height(t);
            float dy = LayoutUnit.snap(Baselines.baselineY(align[i], raise[i], ta, th, lineH, asc) - asc);
            pieces[j] = new LinePiece(box.get(i), start[i], end[i], x[i], w[i], lineBase - above[i] + dy, height[i], base[i],
                    descent[i]);
        }
        return pieces;
    }

    /** 片 {@code k} の最後の字が {@code &shy;} か。 */
    boolean endsWithSoftHyphen(int k) {
        return end[k] > start[k] && box.get(k).text.charAt(end[k] - 1) == TextRun.SOFT_HYPHEN;
    }

    /** 片 {@code k} が {@code &shy;} の後ろで終わるなら、行の末に描くハイフンを付けて広げ、足した幅を返す（付けなければ 0。BX-308 ②）。 */
    float hyphenate(int k, TextRun.Metrics m) {
        if (!m.hyphenAfter(start[k], end[k])) return 0;
        String h = m.hyphen();
        if (h.isEmpty()) return 0;
        float hw = m.hyphenWidth();
        hyphen = h;
        hyphenPiece = k;
        w[k] += hw;
        return hw;
    }

    /** 片の前の空白の始まりを視覚の順 {@code order}（null なら足した順）に並べた列（両端揃えへ渡す。BX-308 ①）。 */
    float[] gaps(int[] order) {
        if (order == null) return gapAt;
        float[] out = new float[order.length];
        for (int j = 0; j < order.length; j++) out[j] = gapAt[order[j]];
        return out;
    }

    /** 片の印 {@code marks}（足した順。null ならどれも無い）を視覚の順 {@code order} に並べた列（1 つも無ければ null）。 */
    boolean[] marksIn(int[] order, boolean[] marks) {
        boolean[] out = null;
        for (int j = 0, k = box.size(); marks != null && j < k; j++) {
            if (!marks[order[j]]) continue;
            if (out == null) out = new boolean[k];
            out[j] = true;
        }
        return out;
    }

    /** この行は箱 {@code box} の改行（{@code <br>} か、改行を保った文字の {@code at} 番目）で終わる。 */
    void endsAt(BoxNode box, int at) {
        breakBox = box;
        breakAt = at;
    }

    /**
     * 行の印（{@link LineFragment.Marks}）。{@code pieces} は行の最後の片（両端揃えで語に割った後も、ハイフンの片は終わりが同じ）、{@code atoms} は
     * 行に置いた原子の数、{@code cut} はあふれた行の切り方（{@link LineEllipsis}。切らなければ null）、{@code hangs} は箱の中の空白がぶら下がるか。
     */
    LineFragment.Marks marks(boolean[] rtl, boolean[] atomRtl, LinePiece[] pieces, int atoms, LineCut cut, boolean hangs) {
        int at = -1;
        if (hyphen != null) {
            BoxNode b = box.get(hyphenPiece);
            for (int j = pieces.length - 1; j >= 0 && at < 0; j--) if (pieces[j].text() == b && pieces[j].end() == end[hyphenPiece]) at = j;
        }
        return LineFragment.Marks.of(joined(rtl, pieces.length, atomRtl), at < 0 ? null : hyphen, at, pieces.length == 0 && atoms == 0 ? breakBox : null, breakAt, cut, hangs);
    }

    /** 片の印（どの片も左から右なら null）の後ろへ、原子の印を続けたもの（どれも左から右なら null）。 */
    private static boolean[] joined(boolean[] rtl, int pieces, boolean[] atomRtl) {
        boolean[] out = rtl;
        for (int i = 0; atomRtl != null && i < atomRtl.length; i++) {
            if (out == rtl) out = rtl == null ? null : java.util.Arrays.copyOf(rtl, pieces + atomRtl.length);
            if (!atomRtl[i]) continue;
            if (out == null) out = new boolean[pieces + atomRtl.length];
            out[pieces + i] = true;
        }
        return out;
    }

    void clear() {
        hyphen = null;
        breakBox = null;
        box.clear();
        tree = null;
    }
}
