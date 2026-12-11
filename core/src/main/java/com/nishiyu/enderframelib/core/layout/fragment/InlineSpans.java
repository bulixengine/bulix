package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.List;

/**
 * 行を組む間に開いているインライン要素の箱と、行に出したその分（{@link InlineLineBuilder} の作業域。M2c ④ で行数の上限のため分けた）。
 */
final class InlineSpans {
    private InlineSpans() { }

    /** 開いているインライン要素の箱（1 回の整形の間だけの作業域。旧 {@code BlockLayoutEngine.OpenBox}）。 */
    static final class Open {
        final BoxNode box;
        /** 開始の項目の添字（{@link InlineItems}。段落の段を引く）。 */
        final int item;
        /** 外側で開いている箱（無ければ null。行の並べ替えが中身の項目の持ち主を辿る。{@link BidiLine}）。 */
        final Open parent;
        final int depth;
        final BoxGeometry g;
        final byte align;
        final float raise, ascent, descent, lineHeight;
        float start, marginStart;
        boolean startEdge = true, hasContent, reopen;
        /**
         * 揃えの部分木の根（自分か祖先の top / bottom の箱。ベースラインに揃える箱は null）と、根としてのこの行の部分木（{@link AlignedSubtrees}
         * の添字。まだ無ければ -1。行ごとに作り直す。M8-6 ②）。
         */
        Open alignRoot;
        int lineTree = -1;
        /**
         * {@code position: relative} のずれ（論理の座標）。祖先の箱のずれを足した値で、箱と中身（文字の片・原子・入れ子の箱）を置く位置をこれだけ
         * ずらす（流れは変えない。CSS 2.2 §9.4.3。M9-1 ⓪）。
         */
        final float relX, relY;

        Open(BoxNode box, int item, Open parent, int depth, BoxGeometry g, byte align, float raise, float ascent, float descent,
             float lineHeight, float[] rel) {
            this.box = box;
            this.item = item;
            this.parent = parent;
            this.depth = depth;
            this.g = g;
            this.align = align;
            this.raise = raise;
            this.ascent = ascent;
            this.descent = descent;
            this.lineHeight = lineHeight;
            this.relX = (parent == null ? 0 : parent.relX) + (rel == null ? 0 : rel[0]);
            this.relY = (parent == null ? 0 : parent.relY) + (rel == null ? 0 : rel[1]);
        }

        /** 自分か祖先の箱が相対位置でずれるか。 */
        boolean moved() {
            return relX != 0 || relY != 0;
        }
    }

    /** 今の行に出した箱の分（左右の端は行の左端基準）。 */
    record SpanAt(Open ob, float left, float right, boolean startEdge, boolean endEdge) {
        /**
         * 縦の位置を決めた {@link LineFragment.Span}（行の高さ {@code lineH}・行のベースライン {@code lineBase}）。top / bottom の箱は揃えの部分木
         * {@code trees} ごと寄せる（部分木に項目が無ければ自分の行の高さの箱で）。
         */
        LineFragment.Span span(float l, float r, float lineH, float lineBase, AlignedSubtrees trees) {
            float above = Baselines.leadingAbove(ob.lineHeight, ob.ascent, ob.descent) + ob.ascent; // 自分の行の高さの上端からベースライン
            int t = ob.alignRoot == null ? -1 : ob.alignRoot.lineTree;
            float baseY = t < 0 ? Baselines.baselineY(ob.align, ob.raise, above, ob.lineHeight, lineH, lineBase)
                    : Baselines.baselineY(ob.align, ob.raise, trees.above(t), trees.height(t), lineH, lineBase);
            BoxGeometry g = ob.g;
            float top = LayoutUnit.snap(baseY - ob.ascent - g.pT - g.bT);
            float h = LayoutUnit.snap(g.bT + g.pT + ob.ascent + ob.descent + g.pB + g.bB);
            float base = LayoutUnit.snap(baseY) - top;
            return new LineFragment.Span(ob.box, l + ob.relX, top + ob.relY, Math.max(0, r - l), h, // 横は文字片と同じく丸めない（行の左端と二重に丸めない）
                    base, startEdge, endEdge);
        }
    }

    /**
     * 行の原子の位置（{@code aPos} は {x, ascent, marginTop, 揃え, 外側の高さ, 揃えの部分木, 根からの持ち上げ, 相対位置の dx, dy}。x は両端揃えの
     * 後の {@code atomX}）。箱の位置は LayoutUnit の格子。相対位置のずれ（自分と祖先の箱の和）は流れの位置を決めた後に足す（M9-1 ⓪）。
     */
    static PlacedFragment[] atoms(List<LayoutFragment> aFrag, List<float[]> aPos, float[] atomX, float lineH, float asc, AlignedSubtrees trees) {
        if (aFrag.isEmpty()) return LineFragment.NO_ATOMS;
        PlacedFragment[] atoms = new PlacedFragment[aFrag.size()];
        for (int i = 0; i < atoms.length; i++) {
            float[] p = aPos.get(i);
            int t = (int) p[5];
            // ベースラインに揃える原子の持ち上げは p[1] に足してある。top / bottom は揃えの部分木（p[5]）ごと寄せ、根からの持ち上げは p[6]
            float ay = (t < 0 ? Baselines.baselineY((byte) p[3], 0, p[1], p[4], lineH, asc)
                    : Baselines.baselineY((byte) p[3], p[6], trees.above(t), trees.height(t), lineH, asc)) - p[1] + p[2];
            atoms[i] = new PlacedFragment(aFrag.get(i), LayoutUnit.snap(atomX[i] + p[7]), LayoutUnit.snap(ay + p[8]));
        }
        return atoms;
    }

    /** 行に出した箱の分を、縦の位置を決めて外側の箱が先（描く順）に並べる（左右の端は {@code atomX} の {@code na} 番目から）。 */
    static LineFragment.Span[] spans(List<SpanAt> spanAt, float[] atomX, int na, float lineH, float asc, AlignedSubtrees trees) {
        int ns = spanAt.size();
        if (ns == 0) return LineFragment.NO_SPANS;
        LineFragment.Span[] spans = new LineFragment.Span[ns];
        int[] depth = new int[ns];
        for (int i = 0; i < ns; i++) {
            spans[i] = spanAt.get(i).span(atomX[na + 2 * i], atomX[na + 2 * i + 1], lineH, asc, trees);
            depth[i] = spanAt.get(i).ob().depth;
        }
        sortByDepth(spans, depth);
        return spans;
    }

    /** 今の行の箱に、余白・枠線・padding を持つものがあるか（中身の無い行でも、そういう箱があれば行を作る。CSS 2.2 §9.4.2）。 */
    static boolean decorated(List<SpanAt> spanAt) {
        for (SpanAt a : spanAt) {
            BoxGeometry g = a.ob().g;
            if (g.mL != 0 || g.mR != 0 || g.bL + g.pL + g.pR + g.bR != 0 || g.bT + g.pT + g.pB + g.bB != 0) return true;
        }
        return false;
    }

    /** 入れ子の浅い順に並べる（同じ深さは出した順のまま。挿入整列: 1 行の箱は数個）。 */
    static void sortByDepth(LineFragment.Span[] spans, int[] depth) {
        for (int i = 1; i < spans.length; i++) {
            LineFragment.Span v = spans[i];
            int d = depth[i], j = i - 1;
            while (j >= 0 && depth[j] > d) {
                spans[j + 1] = spans[j];
                depth[j + 1] = depth[j];
                j--;
            }
            spans[j + 1] = v;
            depth[j + 1] = d;
        }
    }
}
