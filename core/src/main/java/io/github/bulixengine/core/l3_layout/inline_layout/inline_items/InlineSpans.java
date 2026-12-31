package io.github.bulixengine.core.l3_layout.inline_layout.inline_items;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.OofPath;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.UsedEdges;
import java.util.List;

/**
 * 行を組む間に開いているインライン要素の箱と、行に出したその分（{@code InlineLineBuilder} の作業域。BX-176 ④ で行数の上限のため分けた）。
 */
public final class InlineSpans {
    private InlineSpans() { }

    /** 開いているインライン要素の箱（1 回の整形の間だけの作業域。旧 {@code BlockLayoutEngine.OpenBox}）。 */
    public static final class Open {
        public final BoxNode box;
        /** 開始の項目の添字（{@link InlineItems}。段落の段を引く）。 */
        public final int item;
        /** 外側で開いている箱（無ければ null。行の並べ替えが中身の項目の持ち主を辿る。{@code BidiLine}）。 */
        public final Open parent;
        public final int depth;
        public final BoxGeometry g;
        /** 使った縁（行ごとの分が分け合う）。 */
        final UsedEdges edges;
        final byte align;
        final float raise, ascent, descent, lineHeight, strutAsc;
        float start, marginStart;

        public float marginStart() { return marginStart; }

        public void marginStart(float v) { marginStart = v; }

        public float start() { return start; }

        public void start(float v) { start = v; }
        boolean startEdge = true, hasContent, reopen;

        public boolean reopen() { return reopen; }

        public void reopen(boolean v) { reopen = v; }

        public boolean startEdge() { return startEdge; }

        public void startEdge(boolean v) { startEdge = v; }

        public boolean hasContent() { return hasContent; }

        public void hasContent(boolean v) { hasContent = v; }
        /**
         * 揃えの部分木の根（自分か祖先の top / bottom の箱。ベースラインに揃える箱は null）と、根としてのこの行の部分木（{@link AlignedSubtrees}
         * の添字。まだ無ければ -1。行ごとに作り直す。BX-308 ②）。
         */
        Open alignRoot;
        int lineTree = -1;

        public void lineTree(int v) { lineTree = v; }
        /**
         * {@code position: relative} のずれ（論理の座標）。祖先の箱のずれを足した値で、箱と中身（文字の片・原子・入れ子の箱）を置く位置をこれだけ
         * ずらす（流れは変えない。CSS 2.2 §9.4.3。BX-322 ⓪）。
         */
        public final float relX, relY;

        /** {@code lineHeight}・{@code strutAsc} は自分の line-height の箱の高さと、その上端から行に揃えるベースラインまで。 */
        public Open(BoxNode box, int item, Open parent, int depth, BoxGeometry g, int wm, byte align, float raise, float ascent, float descent,
             float lineHeight, float strutAsc, float[] rel) {
            this.box = box;
            this.item = item;
            this.parent = parent;
            this.depth = depth;
            this.g = g;
            this.edges = g.used(g.mL, wm);
            this.align = align;
            this.raise = raise;
            this.ascent = ascent;
            this.descent = descent;
            this.lineHeight = lineHeight;
            this.strutAsc = strutAsc;
            this.relX = (parent == null ? 0 : parent.relX) + (rel == null ? 0 : rel[0]);
            this.relY = (parent == null ? 0 : parent.relY) + (rel == null ? 0 : rel[1]);
        }

        /** 自分か祖先の箱が相対位置でずれるか。 */
        boolean moved() {
            return relX != 0 || relY != 0;
        }
    }

    /**
     * 前回の行に置いた原子の断片を、持ち主の節と疑似要素の種類で引く表（同じ要素の {@code ::before}・{@code ::after} は節が同じ。§1.5 ⑩）。
     * 1 回の行の組み立ての間だけ使い、表は最初に引いた時に作る（原子の無い段落では作らない）。
     */
    public static final class PriorAtoms {
        private static final int PSEUDOS = BoxNode.Pseudo.values().length;
        private final LineFragment[] lines;
        private java.util.Map<io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode, LayoutFragment[]> byNode;

        public PriorAtoms(LineFragment[] lines) {
            this.lines = lines;
        }

        /** 前回の行の {@code n} の原子の断片（無ければ null）。 */
        public LayoutFragment of(BoxNode n) {
            if (byNode == null) {
                byNode = new java.util.IdentityHashMap<>();
                for (LineFragment l : lines) {
                    for (PlacedFragment p : l.atoms()) if (p.frag().box != null) byNode.computeIfAbsent(p.frag().box.node,
                            k -> new LayoutFragment[PSEUDOS])[p.frag().box.pseudo.ordinal()] = p.frag();
                }
            }
            LayoutFragment[] byPseudo = byNode.get(n.node);
            return byPseudo != null ? byPseudo[n.pseudo.ordinal()] : null;
        }
    }

    /** 今の行に出した箱の分（左右の端は行の左端基準）。 */
    public record SpanAt(Open ob, float left, float right, boolean startEdge, boolean endEdge) {
        /** {@code from} から後ろの端を {@code d} だけ前へ寄せた範囲（除いた行末の空白の分）。 */
        public SpanAt back(float from, float d) {
            return right < from ? this : new SpanAt(ob, left < from ? left : left - d, right - d, startEdge, endEdge);
        }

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
                    base, startEdge, endEdge, ob.edges);
        }
    }

    /**
     * 行の原子の位置（置き場所は {@link LineAtoms#at}。x は両端揃えの後の {@code atomX}）。箱の位置は LayoutUnit の格子。相対位置のずれ（自分と祖先の箱の和）は流れの位置を決めた後に足す（BX-322 ⓪）。
     */
    public static PlacedFragment[] atoms(LineAtoms line, float[] atomX, float lineH, float asc, AlignedSubtrees trees) {
        PlacedFragment[] atoms = new PlacedFragment[line.frag.size()];
        for (int i = 0; i < atoms.length; i++) {
            float[] p = line.at.get(i);
            int t = (int) p[5];
            // ベースラインに揃える原子の持ち上げは p[1] に足してある。top / bottom は揃えの部分木（p[5]）ごと寄せ、根からの持ち上げは p[6]
            float ay = (t < 0 ? Baselines.baselineY((byte) p[3], 0, p[1], p[4], lineH, asc)
                    : Baselines.baselineY((byte) p[3], p[6], trees.above(t), trees.height(t), lineH, asc)) - p[1] + p[2];
            atoms[i] = new PlacedFragment(line.frag.get(i), LayoutUnit.snap(atomX[i] + p[7]), LayoutUnit.snap(ay + p[8]));
        }
        return atoms;
    }

    /**
     * 行に置いた原子 {@code atom}（その行の添字）のうち、中に未解決の流れの外の箱（{@link LayoutFragment#pending}）を持つもの。{@code at} は原子を
     * 置いた時に行の持ち主が登録していた直接の流れの外の箱の数（文書の順の差し込み位置）、{@code owner} は外側で開いていたインラインの箱。
     */
    record AtomOof(int atom, int at, Open owner) { }

    /**
     * 行を閉じて原子の位置（双方向の並べ替え・揃え・ベースライン・相対位置の後の {@code atoms}）が決まった後、原子の中の未解決の流れの外の箱を
     * 行の持ち主の内容ボックスの座標へ持ち上げて {@code out} へ一度だけ渡す（決定 DD・BX-332）。位置は行の左端 {@code lineX}・上端 {@code lineY}
     * に原子の位置を足す（原子の内容ボックスの inset は原子の断片の静的位置が含む。二重に足さない）。道は原子を外側へ足し、原子を置いた時に
     * 開いていたインラインの箱を外側から通す（直接の子の {@link InlineSpans#path} と同じ形）。文書の順を保つため、原子より後ろで登録した直接の
     * 流れの外の箱の前へ差し込む。原子自身が包含ブロックなら、原子が置いた分は {@code pending} に無い。
     */
    public static void liftAtoms(List<AtomOof> atomOof, PlacedFragment[] atoms, List<PendingOof> out, float lineX, float lineY) {
        int added = 0;
        for (AtomOof a : atomOof) {
            PlacedFragment pf = atoms[a.atom()];
            LayoutFragment f = pf.frag();
            int at = a.at() + added;
            for (PendingOof p : f.pending) {
                PendingOof q = p.lift(lineX + pf.x(), lineY + pf.y(), f.box);
                for (Open o = a.owner(); o != null; o = o.parent) q = q.through(o.box);
                out.add(at++, q);
                added++;
            }
        }
    }

    /** 行に出した箱の分を、縦の位置を決めて外側の箱が先（描く順）に並べる（左右の端は {@code atomX} の {@code na} 番目から）。 */
    public static LineFragment.Span[] spans(List<SpanAt> spanAt, float[] atomX, int na, float lineH, float asc, AlignedSubtrees trees) {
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
    public static boolean decorated(List<SpanAt> spanAt) {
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

    /** 行の中の箱 {@code n} の道（行の外側から開いているインラインの箱 {@code open} を外側から通る）。 */
    public static OofPath path(BoxNode n, java.util.List<Open> open) {
        OofPath p = OofPath.of(n);
        for (int k = open.size() - 1; k >= 0; k--) p = p.lift(open.get(k).box);
        return p;
    }
}
