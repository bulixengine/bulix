package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 列の幅で組んだ断片木から、1 つの列が持つ原子の部分を切り出す（{@link Multicol}。M3c・M8-7）。原子の通し番号は {@link ColumnAtoms#collect} と
 * 同じ順に進める。途中で列をまたぐ箱は、列ごとの断片（同じ箱の断片が列の数だけある）にし、制約に印（{@link BreakToken}。前の列から続くか・
 * 次の列へ続くか）を付ける。切り出した断片は、前の断片から続く（{@code resumed}）なら上の枠線・パディングを、次の断片へ続く（{@code continues}）
 * なら下の枠線・パディングを持たない（描き分けは描画が印から読む。{@code box-decoration-break: slice}）。
 *
 * <p>スパナー（{@code column-span: all}）を子孫に持つ箱は、スパナーの前の列の並びでは次へ続き、後ろの列の並びでは前から続く断片になる。スパナー
 * そのものは切り出さない（段組の容器が全幅で組み直して置く）。</p>
 *
 * <p>入れ子の段組の原子を行に分けた列（{@link ColumnNest}。M8-7 ①）は、その行の断片を置く。最初の行は箱の位置に、続きの行は列の上端に置く。</p>
 */
final class ColumnSlicer {
    private ColumnSlicer() { }

    /**
     * 1 つの列が持つ原子の範囲 {@code [lo, hi)} と、列の上端・下端にあたる組んだ中身の座標（下端は次の列が原子を切って始まるときだけ有限。
     * 切った原子は両方の列が持つ）。{@code next} は次に訪ねる原子の通し番号。
     */
    static final class Cut {
        final ColumnAtoms atoms;
        final ColumnPacking packing;
        final int column;
        final int lo, hi;
        final float cut, end;
        /** 最初の原子が前の列から続く・最後の原子が次の列へ続く（{@link ColumnPacking#resumedAt}・{@link ColumnPacking#continuesAt}）。 */
        final boolean resumedFirst, continuesLast;
        int next;
        /** 直前に {@link #part} が返した断片の上端と、訪ねた部分木の中身の下端（組んだ中身の座標）。 */
        float top, reach;
        /** 直前に訪ねた部分木の中の最初と最後のスパナーの、列の並びを分けた原子の番号（無ければ -1）。 */
        int firstSpan, lastSpan;

        /** 詰めた結果 {@code p} の列 {@code column}。 */
        Cut(ColumnAtoms atoms, ColumnPacking p, int column) {
            this.atoms = atoms;
            this.packing = p;
            this.column = column;
            this.lo = p.first(column);
            this.hi = p.last(column);
            this.cut = p.cut(column);
            this.end = p.end(column);
            this.resumedFirst = p.resumedAt(column);
            this.continuesLast = p.continuesAt(column);
        }

        boolean holds(int i) {
            return i >= lo && i < hi;
        }
    }

    /**
     * {@code f}（組んだ中身の座標で上端 {@code y}）のうち、列 {@code k} の原子を持つ部分。全部を持てば {@code f} のまま、一部なら切り出した断片、
     * 持たなければ null。上端は {@code k.top} へ書く。
     */
    static LayoutFragment part(LayoutFragment f, float y, Cut k, LayoutSession s) {
        k.firstSpan = k.lastSpan = -1;
        k.reach = y + f.height;
        if (k.atoms.isSpanner(f)) {
            k.firstSpan = k.lastSpan = spanAt(k.atoms, f);
            return null;
        }
        if (!ColumnAtoms.splittable(f, s)) return monolithic(f, y, k);
        int first = k.next;
        float base = y + f.insetTop; // 内容ボックスの上端（切る前）
        float reach = base;
        boolean topHeld = f.insetTop > 0 && k.holds(k.next++); // 上の辺の原子
        List<LineFragment> lines = null;
        float lastBottom = topHeld ? base : Float.NEGATIVE_INFINITY;
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                reach = Math.max(reach, base + l.y() + l.height());
                if (!k.holds(k.next++)) continue;
                if (lines == null) lines = new ArrayList<>();
                lines.add(l);
                lastBottom = Math.max(lastBottom, base + l.y() + l.height());
            }
        }
        Placed kids = null;
        int firstSpan = -1, lastSpan = -1;
        if (f.flow != null) {
            Placed p = new Placed(4);
            float[] acc = {lastBottom, reach};
            int[] spans = {-1, -1};
            f.flow.forEach((c, cx, cy) -> {
                LayoutFragment cp = part(c, base + cy, k, s);
                acc[1] = Math.max(acc[1], k.reach);
                if (k.firstSpan >= 0) {
                    if (spans[0] < 0) spans[0] = k.firstSpan;
                    spans[1] = k.lastSpan;
                }
                if (cp == null) return;
                p.add(cp, cx, k.top);
                acc[0] = Math.max(acc[0], k.top + cp.height);
            });
            lastBottom = acc[0];
            reach = acc[1];
            firstSpan = spans[0];
            lastSpan = spans[1];
            if (p.n > 0) kids = p;
        }
        float edge = ColumnAtoms.bottomEdge(f, s);
        float contentBottom = y + f.height - edge;
        boolean restHeld = false;
        if (contentBottom - reach > ColumnPacking.EPS) { // 中身の下の余り（高さで切れる原子）
            restHeld = k.holds(k.next++);
            if (restHeld) lastBottom = Math.max(lastBottom, Math.min(contentBottom, k.end));
        }
        boolean bottomHeld = edge > 0 && k.holds(k.next++); // 下の辺の原子
        k.firstSpan = firstSpan;
        k.lastSpan = lastSpan;
        k.reach = y + f.height;
        if (lines == null && kids == null && !topHeld && !restHeld && !bottomHeld) return null;
        // 箱の先頭の原子を（途中で切らずに）持ち、その前にスパナーが無ければ、この列で始まる。最後の原子まで（途中で切らずに）持ち、後ろの列の並びへ
        // 続くスパナーが無ければ、この列で終わる
        boolean starts = first >= k.lo && firstSpan != first
                && (first == k.lo ? !k.resumedFirst : k.cut <= k.atoms.top[first] + ColumnPacking.EPS);
        boolean ends = k.next <= k.hi && lastSpan < k.hi && !(k.next == k.hi && k.continuesLast)
                && !(restHeld && contentBottom > k.end + ColumnPacking.EPS);
        if (starts && ends && firstSpan < 0) {
            k.top = y;
            return f;
        }
        float o = starts ? y : k.cut; // 前の列から続く断片は列の上端から
        float inset = starts ? f.insetTop : 0; // 上の枠線・パディングは箱の先頭の断片だけが持つ
        float h = ends ? y + f.height - o : Math.max(0, lastBottom - o);
        LineFragment[] ls = null;
        if (lines != null) {
            ls = new LineFragment[lines.size()];
            for (int i = 0; i < ls.length; i++) {
                LineFragment l = lines.get(i);
                ls[i] = l.at(l.x(), base + l.y() - o - inset);
            }
        }
        ChunkedFlow flow = null;
        if (kids != null) {
            for (int i = 0; i < kids.n; i++) kids.y[i] -= o + inset;
            flow = kids.flow(f.space);
        }
        k.top = o;
        return new LayoutFragment(f.box, f.space.withBreakToken(new BreakToken(o - y, !starts, !ends)), f.width, LayoutUnit.snap(h), f.marginLeft, 0, 0, 0, 0,
                f.insetLeft, inset, false, flow, ls, null, null, Float.NaN, Floats.Space.EMPTY, null);
    }

    /** 分けない箱（1 つの原子）。中身の無い箱は高さで切った、この列の分。入れ子の段組を行に分けた原子は、この列の行。 */
    private static LayoutFragment monolithic(LayoutFragment f, float y, Cut k) {
        int atom = k.next++;
        if (!k.holds(atom)) return null;
        ColumnNest.Rows rows = k.packing.nestRows(k.column, atom);
        if (rows != null) {
            int row = k.packing.nestRow(k.column, atom);
            k.top = row == 0 ? y : k.cut; // 最初の行は箱の位置、続きの行は列の上端
            return rows.fragment(row);
        }
        float t = Math.max(y, k.cut), b = Math.min(y + f.height, k.end);
        if (!k.atoms.cuttable[k.next - 1] || (t <= y && b >= y + f.height)) {
            k.top = y;
            return f;
        }
        k.top = t;
        BreakToken token = new BreakToken(t - y, t > y, b < y + f.height);
        return new LayoutFragment(f.box, f.space.withBreakToken(token), f.width, LayoutUnit.snap(Math.max(0, b - t)), f.marginLeft,
                0, 0, 0, 0, f.insetLeft, 0, false, null, null, null, null, Float.NaN, Floats.Space.EMPTY, null);
    }

    /**
     * 同じ箱を列で切り出した断片の並び（前回のフレームの、列の順）を、子を引くための 1 つの前回の候補にまとめる（子の流れと行を順につなぐ）。
     * 制約は最初の断片のもの（切り出しの印つき）なので、箱の全体の断片として照合されることはない。位置は使わない（子を文書の順に引くだけ）。
     */
    static LayoutFragment priorOfParts(List<LayoutFragment> parts) {
        LayoutFragment first = parts.get(0);
        List<FlowChunk> chunks = new ArrayList<>();
        List<LineFragment> lines = new ArrayList<>();
        List<PlacedFragment> oof = new ArrayList<>();
        for (LayoutFragment p : parts) {
            if (p.flow != null) chunks.addAll(Arrays.asList(p.flow.chunks));
            if (p.lines != null) lines.addAll(Arrays.asList(p.lines));
            if (p.oof != null) oof.addAll(Arrays.asList(p.oof));
        }
        ChunkedFlow flow = chunks.isEmpty() ? null
                : new ChunkedFlow(chunks.toArray(new FlowChunk[0]), new float[chunks.size()], 0, false);
        return new LayoutFragment(first.box, first.space, first.width, first.height, first.marginLeft, 0, 0, 0, 0, first.insetLeft,
                first.insetTop, false, flow, lines.isEmpty() ? null : lines.toArray(new LineFragment[0]), null,
                oof.isEmpty() ? null : oof.toArray(new PlacedFragment[0]), Float.NaN, Floats.Space.EMPTY, null);
    }

    private static int spanAt(ColumnAtoms a, LayoutFragment f) {
        for (int i = 0; i < a.spans; i++) if (a.spanFrag[i] == f) return a.spanAt[i];
        return -1;
    }

    /** 置いた断片の並び（1 つの塊の流れにする。断片化の器で区切ったなら、器ごとの塊。{@link #segment}）。 */
    static final class Placed {
        LayoutFragment[] f;
        float[] x, y;
        int n;
        /** 器ごとの区切り: 2 つ目以降の器の最初の断片の番号と、その器の上端（内容ボックス基準）。 */
        private int[] segFirst;
        private float[] segTop;
        private int segs;

        Placed(int cap) {
            f = new LayoutFragment[Math.max(1, cap)];
            x = new float[f.length];
            y = new float[f.length];
        }

        void add(LayoutFragment frag, float px, float py) {
            if (n == f.length) {
                f = Arrays.copyOf(f, n * 2);
                x = Arrays.copyOf(x, n * 2);
                y = Arrays.copyOf(y, n * 2);
            }
            f[n] = frag;
            x[n] = px;
            y[n++] = LayoutUnit.snap(py);
        }

        /** 次の器を上端 {@code top}（内容ボックス基準）から始める（後で足す断片は次の塊に入る。M8-7 ①）。 */
        void segment(float top) {
            if (segFirst == null) {
                segFirst = new int[4];
                segTop = new float[4];
            } else if (segs == segFirst.length) {
                segFirst = Arrays.copyOf(segFirst, segs * 2);
                segTop = Arrays.copyOf(segTop, segs * 2);
            }
            segFirst[segs] = n;
            segTop[segs++] = top;
        }

        /**
         * 内容ボックス基準の位置のまま 1 つの塊の流れにする（塊は使い回さない。先頭の余白の相殺の補正も無い）。器で区切ったなら器ごとの塊にし、
         * 塊の中の位置は器の上端から（塊の上端 {@code chunkY} が器の上端）。
         */
        ChunkedFlow flow(ConstraintSpace space) {
            if (segs == 0) return new ChunkedFlow(new FlowChunk[]{chunk(space, 0, n, 0)}, new float[]{0}, 0, false);
            FlowChunk[] cs = new FlowChunk[segs + 1];
            float[] cy = new float[segs + 1];
            for (int k = 0; k <= segs; k++) {
                int a = k == 0 ? 0 : segFirst[k - 1], b = k == segs ? n : segFirst[k];
                cy[k] = k == 0 ? 0 : segTop[k - 1];
                cs[k] = chunk(space, a, b, cy[k]);
            }
            return new ChunkedFlow(cs, cy, 0, false);
        }

        private FlowChunk chunk(ConstraintSpace space, int a, int b, float top) {
            float h = 0;
            float[] ys = new float[b - a];
            for (int i = a; i < b; i++) {
                ys[i - a] = y[i] - top;
                h = Math.max(h, ys[i - a] + f[i].height);
            }
            return new FlowChunk(null, space, Arrays.copyOfRange(f, a, b), Arrays.copyOfRange(x, a, b), ys, LayoutUnit.snap(h),
                    0, 0, 0, 0, false, null, null, 0);
        }
    }
}
