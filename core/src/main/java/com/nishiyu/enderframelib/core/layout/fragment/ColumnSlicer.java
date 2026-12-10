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
 * そのものは列の中身としては切り出さない（段組の容器が全幅で組み直して置く）。断片化の器を受けた入れ子の段組では、全幅に組んだスパナーを
 * スパナーだけの原子の列で器ごとに切り出す（{@link ColumnRows#spanner}。M8-7 ⑤）。</p>
 *
 * <p>入れ子の段組の原子を行に分けた列（{@link ColumnNest}。M8-7 ①）は、その行の断片を置く。最初の行は箱の位置に、続きの行は列の上端に置く。</p>
 */
final class ColumnSlicer {
    private ColumnSlicer() { }

    /**
     * 1 つの列と、列の上端・下端にあたる組んだ中身の座標（下端は次の列へ続く原子を切った位置。続く原子が無ければ無限。切った原子は両方の列が
     * 持つ）。{@code [lo, hi)} は列が持つ原子の文書の順の番号を囲む範囲（平行の流れでは途中に他の列の原子を挟む）。{@code next} は次に訪ねる
     * 原子の文書の順の番号。
     */
    static final class Cut {
        final ColumnAtoms atoms;
        final ColumnPacking packing;
        final int column;
        final int lo, hi;
        final float cut, end;
        /** 列の下端（列の上端＋列の高さ。次の列へ続く箱の断片はここまで伸びる。CSS Fragmentation 3 §4.4）。 */
        final float bottom;
        /** 同じ並びの次の列の上端（最後の列なら NaN）。続く断片へ渡す流れの外の箱の境に使う。 */
        final float nextCut;
        int next;
        /** 直前に {@link #part} が返した断片の上端と、訪ねた部分木の中身の下端（組んだ中身の座標）。 */
        float top, reach;
        /** 直前に訪ねた部分木の中の最初と最後のスパナーの、列の並びを分けた原子の番号（無ければ -1）。 */
        int firstSpan, lastSpan;
        /** 訪ねた原子の最も前の始まる列と、最も後ろの終わる列（{@link #visit}）。 */
        private int minStart = Integer.MAX_VALUE, maxEnd = Integer.MIN_VALUE;
        /** 訪ねた原子の、この列の並びの中で最も後ろの終わる列（後ろの並びの原子を数えない）。 */
        private int rowEnd = Integer.MIN_VALUE;
        /** 訪ねた部分木の中のスパナーの、列の幅で組んだ高さの和（箱の高さはスパナーを数えない）。 */
        private float spanH;
        /**
         * 列をまたぐ流れの外の箱の預け先（無ければ null: 分けずに上端の入る列の断片が持つ）・この列の器の番号・訪ねる箱の border-box の左の位置
         * （段組の容器の内容ボックス基準）・切り抜きか重なりの文脈を持つ祖先の深さ（{@link ColumnOof}。M8-7 ⑥）。
         */
        ColumnOof oofs;
        int frag;
        float x;
        private int isolated;

        /** 詰めた結果 {@code p} の列 {@code column}（列の高さ {@code extent}）。 */
        Cut(ColumnAtoms atoms, ColumnPacking p, int column, float extent) {
            this.atoms = atoms;
            this.packing = p;
            this.column = column;
            int l = Integer.MAX_VALUE, h = -1;
            for (int q = p.from(); q < p.to(); q++) {
                if (!p.held(q, column)) continue;
                int d = atoms.doc(q);
                l = Math.min(l, d);
                h = Math.max(h, d);
            }
            this.lo = h < 0 ? 0 : l;
            this.hi = h + 1;
            this.cut = p.cut(column);
            this.end = p.end(column);
            this.bottom = cut + extent;
            this.nextCut = column + 1 < p.used() ? p.cut(column + 1) : Float.NaN;
        }

        /** 文書の順で {@code d} 番目の原子を訪ね（部分木の始まる列・終わる列に数える）、この列が持つかを返す。 */
        boolean visit(int d) {
            int q = atoms.pos(d);
            minStart = Math.min(minStart, packing.startColumn(q));
            int e = packing.endColumn(q);
            maxEnd = Math.max(maxEnd, e);
            if (q < packing.to()) rowEnd = Math.max(rowEnd, e);
            return packing.held(q, column);
        }

        /** 文書の順で {@code d} 番目の原子が、この列より後ろの列へ続くか。 */
        boolean continues(int d) {
            return packing.endColumn(atoms.pos(d)) > column;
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
            k.spanH += f.height;
            return null;
        }
        if (!ColumnAtoms.splittable(f, s)) return monolithic(f, y, k, s);
        int first = k.next;
        int outerMin = k.minStart, outerMax = k.maxEnd, outerRow = k.rowEnd;
        float outerSpanH = k.spanH;
        k.minStart = Integer.MAX_VALUE;
        k.maxEnd = Integer.MIN_VALUE;
        k.rowEnd = Integer.MIN_VALUE;
        k.spanH = 0;
        float base = y + f.insetTop; // 内容ボックスの上端（切る前）
        float reach = base;
        boolean topHeld = f.insetTop > 0 && k.visit(k.next++); // 上の辺の原子
        List<LineFragment> lines = null;
        float lastBottom = topHeld ? base : Float.NEGATIVE_INFINITY;
        float gap = ColumnAtoms.leadingGap(f, s);
        boolean gapHeld = false;
        if (gap > 0) { // 最初の項目の上の空き（集める側と同じ。高さで切れる原子）
            int g = k.next++;
            gapHeld = k.visit(g);
            if (gapHeld) lastBottom = Math.max(lastBottom, k.continues(g) ? Math.min(base + gap, k.end) : base + gap);
        }
        if (f.lines != null) {
            for (LineFragment l : f.lines) {
                reach = Math.max(reach, base + l.y() + l.height());
                if (!k.visit(k.next++)) continue;
                if (lines == null) lines = new ArrayList<>();
                lines.add(l);
                lastBottom = Math.max(lastBottom, base + l.y() + l.height());
            }
        }
        Placed kids = null;
        int firstSpan = -1, lastSpan = -1;
        boolean[] changed = {false};
        boolean iso = ColumnOof.isolates(f);
        if (iso) k.isolated++;
        if (f.flow != null) {
            Placed p = new Placed(4);
            float[] acc = {lastBottom, reach};
            int[] spans = {-1, -1};
            float fx = k.x;
            f.flow.forEach((c, cx, cy) -> {
                k.x = fx + f.insetLeft + cx;
                LayoutFragment cp = part(c, base + cy, k, s);
                k.x = fx;
                changed[0] |= cp != c;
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
        if (iso) k.isolated--;
        float edge = ColumnAtoms.bottomEdge(f, s);
        float contentBottom = y + ColumnAtoms.ownHeight(f, k.spanH, s) - edge; // 集める側と同じ（指定した高さは中のスパナーを数えない）
        boolean restHeld = false;
        if (f.box != null && contentBottom - reach > ColumnPacking.EPS) { // 中身の下の余り（高さで切れる原子。集める側と同じ判定）
            int rest = k.next++;
            restHeld = k.visit(rest);
            if (restHeld) lastBottom = Math.max(lastBottom, k.continues(rest) ? Math.min(contentBottom, k.end) : contentBottom);
            reach = contentBottom;
        }
        boolean bottomHeld = edge > 0 && k.visit(k.next++); // 下の辺の原子
        if (edge > 0) reach += edge;
        int minStart = k.minStart, maxEnd = k.maxEnd, rowEnd = k.rowEnd;
        float spans = k.spanH;
        k.minStart = Math.min(outerMin, minStart);
        k.maxEnd = Math.max(outerMax, maxEnd);
        k.rowEnd = Math.max(outerRow, rowEnd);
        k.spanH = outerSpanH + spans;
        k.firstSpan = firstSpan;
        k.lastSpan = lastSpan;
        k.reach = reach; // 部分木の中身の下端（集める側 ColumnAtoms#collect の返す値と同じ。箱を超えてはみ出す中身を含む）
        if (lines == null && kids == null && !topHeld && !gapHeld && !restHeld && !bottomHeld) return null;
        // 部分木の原子の最も前の始まる列がこの列で、箱の先頭にスパナーが無ければ、この列で始まる。最も後ろの終わる列がこの列で、最後の原子の後ろに
        // スパナーが無ければ（後ろの列の並びへ続かなければ）、この列で終わる。float の中身と外の流れは列の窓で切るので、原子ごとの列で判定する
        boolean starts = minStart == k.column && firstSpan != first;
        boolean ends = maxEnd == k.column && lastSpan < k.next;
        if (starts && ends && firstSpan < 0) {
            k.top = y;
            PlacedFragment[] own = keep(f, y, k, s);
            if (!changed[0] && own == f.oof) return f;
            // 中の流れの外の箱を列をまたぐので外した（M8-7 ⑥）: 全体の断片として照合されないよう、切り出していない印を付けて組み直す
            ChunkedFlow fl = f.flow;
            if (changed[0] && kids != null) {
                for (int i = 0; i < kids.n; i++) kids.y[i] -= base;
                fl = kids.flow(f.space);
            }
            return f.withPlaced(f.space.withBreakToken(WHOLE), fl, own);
        }
        float o = starts ? y : k.cut; // 前の列から続く断片は列の上端から
        float inset = starts ? f.insetTop : 0; // 上の枠線・パディングは箱の先頭の断片だけが持つ
        // 箱の下端（組んだ中身の座標。ColumnAtoms#ownHeight）。並びの後ろの列へ続く断片は列の下端まで伸びる（区切った箱の内容
        // ボックスは器の残りを埋める。CSS Fragmentation 3 §4.4。WPT css-break の *-expansion）。高さの決まらない箱は、列の下端より上の区切りで
        // 中身を次の列へ送った分（列の下端 − 次の列の上端）だけ組んだ高さより伸びてよい。列の下端で切った中身は何も送らないので伸びない。
        // 指定した高さ・max-height の箱は伸びない。スパナーの前で終わる断片は中身の下端まで。箱の下端を超えてはみ出す子孫（指定した高さより
        // 高い中身・float）は箱の断片を伸ばさない（WPT floats-clear-multicol-002・flex-item-content-overflow-001a）
        boolean fixed = ColumnAtoms.specifiedHeight(f, s);
        float own = y + ColumnAtoms.ownHeight(f, spans, s);
        float h;
        if (ends) {
            h = own - o;
        } else if (rowEnd > k.column) { // 並びの後ろの列へ続く
            float pushed = fixed || ColumnAtoms.maxHeight(f, s) || Float.isNaN(k.nextCut) ? 0 : Math.max(0, k.bottom - k.nextCut);
            h = Math.min(Math.max(lastBottom, k.bottom), own + pushed) - o;
        } else {
            h = Math.min(lastBottom, own) - o;
        }
        h = Math.max(0, h);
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
        // 流れの外の子（この箱が包含ブロックとして置いた箱）・外側の ::marker・legend は、上端の入る列の断片が持つ（箱の断片の上端からの座標へ移す）
        float upper = ends ? Float.POSITIVE_INFINITY : !Float.isNaN(k.nextCut) ? Math.max(k.nextCut, o + h) : o + h;
        PlacedFragment[] oof = placedIn(f, y, starts ? Float.NEGATIVE_INFINITY : o, upper, o, k, s);
        return new LayoutFragment(f.box, f.space.withBreakToken(new BreakToken(o - y, !starts, !ends)), f.width, LayoutUnit.snap(h), f.marginLeft, 0, 0, 0, 0,
                f.insetLeft, inset, false, flow, ls, null, oof, Float.NaN, Floats.Space.EMPTY, null);
    }

    /** 箱の全体を持つ断片の印（列をまたぐ流れの外の子孫を外して組み直した。切り口は無い）。 */
    private static final BreakToken WHOLE = new BreakToken(0, false, false);

    /**
     * 箱 {@code f}（組んだ中身の座標で上端 {@code y}）の置いた断片のうち、上端が {@code [lo, hi)} にあるものを、上端 {@code o} の断片の座標へ移して
     * 返す（無ければ null）。列の下端を超えて器をまたぐ箱は、分けてよければ預けて外す（{@link ColumnOof}。M8-7 ⑥）。
     */
    private static PlacedFragment[] placedIn(LayoutFragment f, float y, float lo, float hi, float o, Cut k, LayoutSession s) {
        if (f.oof == null || !splitsOof(f, k)) return placedIn(f.oof, y, lo, hi, o);
        PlacedFragment[] out = null;
        int n = 0;
        for (PlacedFragment p : f.oof) {
            float at = y + p.y();
            if (at < lo - ColumnPacking.EPS || at >= hi - ColumnPacking.EPS) continue;
            if (k.oofs.defer(p, k.x + p.x(), at, k)) continue;
            if (out == null) out = new PlacedFragment[f.oof.length];
            out[n++] = new PlacedFragment(p.frag(), p.x(), p.y() + y - o, p.margins(), p.follow());
        }
        return out == null ? null : Arrays.copyOf(out, n);
    }

    /** 箱の全体を持つ断片 {@code f}（上端 {@code y}）の置いた断片（列をまたぐ箱を預けて外せば外した並び、外さなければ {@code f.oof} そのもの）。 */
    private static PlacedFragment[] keep(LayoutFragment f, float y, Cut k, LayoutSession s) {
        if (f.oof == null || !splitsOof(f, k)) return f.oof;
        PlacedFragment[] out = null; // 外した箱があれば、残す箱の並び
        int n = 0;
        for (int i = 0; i < f.oof.length; i++) {
            PlacedFragment p = f.oof[i];
            if (k.oofs.defer(p, k.x + p.x(), y + p.y(), k)) {
                if (out == null) {
                    out = Arrays.copyOf(f.oof, f.oof.length);
                    n = i;
                }
                continue;
            }
            if (out != null) out[n++] = p;
        }
        if (out == null) return f.oof;
        return n == 0 ? null : Arrays.copyOf(out, n);
    }

    /**
     * 箱 {@code f} が置いた流れの外の箱を列で分けてよいか: 預け先があり、段組の容器から {@code f} までの箱（{@code f} を含む）が切り抜き・重なりの
     * 文脈を持たない（分けた断片は段組の容器が置くので、間の箱の切り抜き・効果が掛からなくなる。{@link ColumnOof}）。
     */
    private static boolean splitsOof(LayoutFragment f, Cut k) {
        return k.oofs != null && k.isolated == 0 && !ColumnOof.isolates(f);
    }

    /**
     * 箱（組んだ中身の座標で上端 {@code y}）の置いた断片 {@code all}（border-box 基準）のうち、上端が {@code [lo, hi)} にあるものを、上端
     * {@code o} の断片の座標へ移して返す（無ければ null）。
     */
    static PlacedFragment[] placedIn(PlacedFragment[] all, float y, float lo, float hi, float o) {
        if (all == null) return null;
        PlacedFragment[] out = null;
        int n = 0;
        for (PlacedFragment p : all) {
            float at = y + p.y();
            if (at < lo - ColumnPacking.EPS || at >= hi - ColumnPacking.EPS) continue;
            if (out == null) out = new PlacedFragment[all.length];
            out[n++] = new PlacedFragment(p.frag(), p.x(), p.y() + y - o, p.margins(), p.follow());
        }
        return out == null ? null : Arrays.copyOf(out, n);
    }

    /**
     * 分けない箱（1 つの原子）。中身の無い箱は高さで切った、この列の分。入れ子の段組を行に分けた原子は、この列の行。流れの外の子だけを置いた箱
     * （{@link ColumnAtoms#fragmentable} な箱）は、列をまたぐ置いた箱を預けて外す（M8-7 ⑥）。
     */
    private static LayoutFragment monolithic(LayoutFragment f, float y, Cut k, LayoutSession s) {
        int atom = k.next++;
        if (!k.visit(atom)) return null;
        int at = k.atoms.pos(atom);
        ColumnNest.Rows rows = k.packing.nestRows(k.column, at);
        if (rows != null) {
            int row = k.packing.nestRow(k.column, at);
            k.top = row == 0 ? y : k.cut; // 最初の行は箱の位置、続きの行は列の上端
            return rows.fragment(row);
        }
        boolean resumed = k.packing.startColumn(at) < k.column, cont = k.continues(atom);
        boolean placed = f.oof != null && f.box != null && ColumnAtoms.fragmentable(f, s); // 中身の無い、流れの外の子を置いた箱
        if (!k.atoms.cuttable[at] || (!resumed && !cont)) {
            k.top = y;
            PlacedFragment[] own = placed ? keep(f, y, k, s) : f.oof;
            return own == f.oof ? f : f.withPlaced(f.space.withBreakToken(WHOLE), f.flow, own);
        }
        float t = resumed ? Math.max(y, k.cut) : y, b = cont ? Math.min(y + f.height, k.end) : y + f.height;
        k.top = t;
        BreakToken token = new BreakToken(t - y, t > y, b < y + f.height);
        PlacedFragment[] oof = placed ? placedIn(f, y, resumed ? t : Float.NEGATIVE_INFINITY, cont ? b : Float.POSITIVE_INFINITY, t, k, s) : null;
        return new LayoutFragment(f.box, f.space.withBreakToken(token), f.width, LayoutUnit.snap(Math.max(0, b - t)), f.marginLeft,
                0, 0, 0, 0, f.insetLeft, 0, false, null, null, null, oof, Float.NaN, Floats.Space.EMPTY, null);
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
