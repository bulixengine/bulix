package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.WritingModes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * サブグリッド（CSS Grid 2 §9。計画書 §3.2 の G2。旧 {@code GridLayoutEngine} のサブグリッドの移植）。グリッドの項目である
 * グリッドコンテナが軸に {@code subgrid} を指定すると、その軸のトラックと線の名前を親と共有する。
 *
 * <ul>
 *   <li>親は、サブグリッドの子の寄与を親のトラックへ回す（{@link #addProxies}。端の子にはサブグリッドの余白・枠線・padding を足す）。
 *       サブグリッド自身はその軸の寄与を持たない。</li>
 *   <li>親は、共有する軸の線の名前と（決まっていれば）寸法を {@link Tracks} として {@link ConstraintSpace} に載せてサブグリッドを測る
 *       （値等価で鍵に入るので、親のトラックが変われば測り直す）。</li>
 *   <li>サブグリッドは、その軸のトラックを親の寸法から作り（gap が親と違う分は隣り合うトラックが半分ずつ受け持つ）、線は自分の端の
 *       余白・枠線・padding の分だけ外へはみ出す。項目の領域は内容ボックスで切る。トラックの数は親でまたがる数で、外へ出る項目は最後の
 *       トラックへ寄せる（暗黙のトラックを作らない）。</li>
 *   <li>書字方向の違うサブグリッドは、親の軸を自分の書字方向で同じ物理の向きの軸として共有する（{@link #map}。直交なら親の列は自分の行、
 *       向きが逆なら線とトラックを逆の順に。M8-2b）。layout / paint containment の箱はサブグリッドにならない。</li>
 * </ul>
 *
 * <p>グリッドの項目でない（親がグリッドでない）サブグリッドは none と同じ（{@link GridTracks#parse}）。</p>
 */
final class GridSubgrid {
    private static final Pattern NAMES = Pattern.compile("\\[([^\\]]*)]");
    /** 線の名前の並びの 1 項: {@code [名前...]}、または {@code repeat(数, [名前...]+)}。 */
    private static final Pattern TOKEN = Pattern.compile("\\[([^\\]]*)]|repeat\\(\\s*([^,\\s)]+)\\s*,([^)]*)\\)", Pattern.CASE_INSENSITIVE);

    private GridSubgrid() { }

    /**
     * 共有する 1 軸: 線の名前（またがる数 + 1 本）・親の gap・親が決めたトラックの寸法（まだ決まっていなければ null）。値等価。
     */
    record Axis(List<List<String>> names, float parentGap, float[] sizes) {
        int span() {
            return names.size() - 1;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Axis a && names.equals(a.names) && Float.floatToIntBits(parentGap) == Float.floatToIntBits(a.parentGap)
                    && Arrays.equals(sizes, a.sizes);
        }

        @Override
        public int hashCode() {
            return (names.hashCode() * 31 + Float.floatToIntBits(parentGap)) * 31 + Arrays.hashCode(sizes);
        }

        /** 向きを逆にした軸（線の名前とトラックの寸法を逆の順に）。 */
        Axis reversed() {
            List<List<String>> n = new ArrayList<>(names);
            java.util.Collections.reverse(n);
            float[] z = null;
            if (sizes != null) {
                z = new float[sizes.length];
                for (int i = 0; i < z.length; i++) z[i] = sizes[sizes.length - 1 - i];
            }
            return new Axis(List.copyOf(n), parentGap, z);
        }
    }

    /** 親がサブグリッドの項目へ渡す、共有する軸（共有しない軸は null）。 */
    record Tracks(Axis cols, Axis rows) implements ConstraintSpace.Extra { }

    /**
    /**
     * 書字方向 {@code wm} のグリッドの項目 {@code b} が、親の軸 {@code columns} を共有するサブグリッドか。書字方向の違うサブグリッドは
     * 親の軸を自分の書字方向で同じ物理の向きの軸として共有する（CSS Grid 2 §9.1: 直交なら親の列は自分の行。M8-2b。{@link #map}）。
     */
    static boolean subgridded(BoxNode b, boolean columns, int wm) {
        if (b.kind != BoxKind.GRID && b.kind != BoxKind.INLINE_GRID) return false;
        // layout / paint containment は独立した整形コンテキストを作り、サブグリッドにならない（CSS Containment 2 §3.2・§3.3）
        if ((b.style.facts.containment & (ComputedStyle.CONTAIN_LAYOUT | ComputedStyle.CONTAIN_PAINT)) != 0) return false;
        boolean own = map(wm, ownFlow(b), columns)[0];
        return GridTracks.isSubgrid(own ? b.style.flexGrid.gridTemplateColumns : b.style.flexGrid.gridTemplateRows);
    }

    /** 箱の書字方向（{@code WritingModes} の定数）。 */
    static int ownFlow(BoxNode b) {
        return WritingModes.flowOf(b.style.inherited.writingMode);
    }

    /**
     * 書字方向 {@code parentWm} の軸 {@code columns}（列＝インラインの軸なら真）が、書字方向 {@code own} の箱のどの軸に写るか:
     * {列か, 向きが逆か}。物理の向き（{@code ±1} は横・{@code ±2} は縦）で比べる（{@code vertical-rl} のブロックの向きは右から左）。
     */
    static boolean[] map(int parentWm, int own, boolean columns) {
        int p = columns ? inlineDir(parentWm) : blockDir(parentWm);
        int qi = inlineDir(own), qb = blockDir(own);
        boolean toColumns = Math.abs(qi) == Math.abs(p);
        int q = toColumns ? qi : qb;
        return new boolean[]{toColumns, q != p};
    }

    private static int inlineDir(int wm) {
        int c = WritingModes.coordinates(wm);
        return c == WritingModes.HORIZONTAL ? 1 : c == WritingModes.SIDEWAYS_LR ? -2 : 2;
    }

    private static int blockDir(int wm) {
        int c = WritingModes.coordinates(wm);
        return c == WritingModes.HORIZONTAL ? 2 : c == WritingModes.VERTICAL_RL ? -1 : 1;
    }

    /** {@code gap} が {@code normal}（宣言が無い）か。サブグリッドの共有する軸では親の gap を使う。 */
    static boolean normalGap(long gap) {
        return !CssLength.isDeclared(gap) || CssLength.isKeyword(gap, CssLength.KW_NORMAL) || CssLength.isKeyword(gap, CssLength.KW_EMPTY);
    }

    /**
     * 項目 {@code it}（書字方向 {@code wm} の親 {@code grid} の中に置いたもの）へ渡す共有の軸。サブグリッドの書字方向の軸で渡す（直交なら
     * 親の列を行へ、向きが逆なら線とトラックを逆の順に）。
     */
    static Tracks tracks(GridItem it, GridFlow.Grid grid, int wm) {
        Axis c = it.colSub ? axis(grid.cols, it.colStart, it.colSpan, grid.colGap, grid.colSizes) : null;
        Axis r = it.rowSub ? axis(grid.rows, it.rowStart, it.rowSpan, grid.rowGap, grid.rowSizes) : null;
        int own = ownFlow(it.box);
        boolean[] mc = map(wm, own, true), mr = map(wm, own, false);
        if (c != null && mc[1]) c = c.reversed();
        if (r != null && mr[1]) r = r.reversed();
        return mc[0] ? new Tracks(c, r) : new Tracks(r, c);
    }

    private static Axis axis(GridTracks.Template t, int start, int span, float gap, float[] sizes) {
        List<List<String>> names = new ArrayList<>(span + 1);
        for (int k = 0; k <= span; k++) {
            int line = start + k;
            names.add(line < t.lineNames.size() ? List.copyOf(t.lineNames.get(line)) : List.of());
        }
        float[] slice = null;
        if (sizes != null) {
            slice = new float[span];
            for (int i = 0; i < span; i++) slice[i] = start + i < sizes.length ? sizes[start + i] : 0;
        }
        return new Axis(List.copyOf(names), gap, slice);
    }

    /** 共有する軸のトラックの定義: またがる数の auto と、親から引き継いだ線の名前に自身の {@code subgrid [名前]...} を足したもの。 */
    static GridTracks.Template template(String value, Axis axis) {
        GridTracks.Template t = new GridTracks.Template();
        int span = axis.span();
        for (int i = 0; i < span; i++) t.tracks.add(GridTracks.Def.AUTO);
        for (int k = 0; k <= span; k++) t.lineNames.add(new ArrayList<>(axis.names().get(k)));
        String own = value == null ? "" : value.trim().substring(Math.min(7, value.trim().length()));
        List<List<String>> names = lineNames(own, span + 1);
        for (int line = 0; line < names.size() && line <= span; line++) t.lineNames.get(line).addAll(names.get(line)); // 余る名前は捨てる
        return t;
    }

    /**
     * {@code subgrid} の後の線の名前の並び（{@code <line-name-list>}）を線ごとの名前へ展開する。{@code repeat(N, ...)} は N 回、
     * {@code repeat(auto-fill, ...)} は残りの線（{@code lines} から他の名前の数を引いた分）に入るだけ繰り返す（CSS Grid 2 §7.2.3.1。
     * 2 つ目の auto-fill は無効として飛ばす）。
     */
    static List<List<String>> lineNames(String list, int lines) {
        List<List<List<String>>> groups = new ArrayList<>(); // 1 項ごとの線の並び（auto-fill の項は空のまま、後で埋める）
        List<List<String>> autoBody = null;
        int fixed = 0, autoAt = -1;
        Matcher m = TOKEN.matcher(list);
        while (m.find()) {
            if (m.group(1) != null) {
                groups.add(List.of(names(m.group(1))));
                fixed++;
                continue;
            }
            List<List<String>> body = new ArrayList<>();
            Matcher b = NAMES.matcher(m.group(3));
            while (b.find()) body.add(names(b.group(1)));
            if (body.isEmpty()) continue;
            String count = m.group(2);
            if (count.equalsIgnoreCase("auto-fill")) {
                if (autoAt >= 0) continue;
                autoAt = groups.size();
                autoBody = body;
                groups.add(new ArrayList<>());
                continue;
            }
            int n;
            try {
                n = Math.max(1, Integer.parseInt(count));
            } catch (NumberFormatException e) {
                continue;
            }
            List<List<String>> g = new ArrayList<>(n * body.size());
            for (int k = 0; k < n; k++) g.addAll(body);
            groups.add(g);
            fixed += g.size();
        }
        if (autoBody != null) {
            int reps = Math.max(0, (lines - fixed) / autoBody.size());
            for (int k = 0; k < reps; k++) groups.get(autoAt).addAll(autoBody);
        }
        List<List<String>> out = new ArrayList<>();
        for (List<List<String>> g : groups) out.addAll(g);
        return out;
    }

    private static List<String> names(String group) {
        List<String> out = new ArrayList<>();
        for (String n : group.trim().split("\\s+")) if (!n.isEmpty()) out.add(n);
        return out;
    }

    /** 共有する軸の外へ出た項目を最後のトラックへ寄せる（暗黙のトラックを作らない）。 */
    static void clamp(List<GridItem> items, boolean columns, int span) {
        for (GridItem it : items) {
            int start = it.start(columns), n = it.span(columns);
            if (start >= span) { start = Math.max(0, span - 1); n = 1; }
            else if (start + n > span) n = span - start;
            if (columns) { it.colStart = start; it.colSpan = n; }
            else { it.rowStart = start; it.rowSpan = n; }
        }
    }

    /** 親の寸法から作る共有する軸のトラックの寸法（gap が親と違う分は隣り合うトラックが半分ずつ受け持つ。合計は親のまたがる幅）。 */
    static float[] sizes(Axis axis, float ownGap) {
        float[] parent = axis.sizes();
        int count = parent.length;
        float[] out = new float[count];
        float half = (axis.parentGap() - ownGap) / 2;
        for (int i = 0; i < count; i++) {
            int sides = (i > 0 ? 1 : 0) + (i < count - 1 ? 1 : 0);
            out[i] = Math.max(0, parent[i] + half * sides);
        }
        return out;
    }

    /** 共有する軸の線の位置（内容ボックスの始点が原点。端の余白・枠線・padding の分 {@code edgeStart} だけ外へはみ出す）。 */
    static float[] offsets(float[] sizes, float gap, float edgeStart) {
        int n = sizes.length;
        float[] off = new float[n + 1];
        float pos = -edgeStart;
        for (int i = 0; i < n; i++) {
            off[i] = pos;
            pos += sizes[i] + (i < n - 1 ? gap : 0);
        }
        off[n] = pos;
        return off;
    }

    /** 共有する軸の項目の領域 {始点, 長さ}（線が示す領域を内容ボックス {@code [0, len]} で切る）。 */
    static float[] area(float[] off, float[] sizes, int start, int span, float len) {
        int end = Math.min(sizes.length, start + span);
        float from = Math.max(0, off[start]);
        float to = end > start ? Math.min(len, off[end - 1] + sizes[end - 1]) : from;
        return new float[]{from, Math.max(0, to - from)};
    }

    /**
     * サブグリッドの項目 {@code sg}（親 {@code parent} の中に置いたもの）の子を、親の軸 {@code columns} の寄与として {@code out} へ足す。
     * サブグリッドの子は自分の書字方向の軸（{@link #map}）で寄与を求める: インラインの軸は内在サイズ、ブロックの軸は測った断片
     * （書字方向が同じなら {@code sg} を測った断片の中の子、違えば子を縮小して合わせて測る）。入れ子のサブグリッドは中へ降りる
     * （{@link GridFlow#contributions}）。
     */
    static void addProxies(GridItem sg, GridFlow.Grid parent, boolean columns, List<GridItem> out, LayoutSession s) {
        int wm = s.writingMode(), own = ownFlow(sg.box);
        boolean[] m = map(wm, own, columns);
        boolean inner = m[0], reversed = m[1];
        boolean sameFlow = WritingModes.coordinates(wm) == WritingModes.coordinates(own);
        Tracks t = tracks(sg, parent, wm);
        List<GridItem> items = OrthogonalFlow.within(own, s, () -> {
            GridFlow.Grid g = GridFlow.build(sg.box, Float.NaN, Float.NaN, null, null, s, t);
            if (!inner) {
                for (GridItem ii : g.items) {
                    ii.frag = sameFlow ? (sg.frag == null ? null : childFragment(sg.frag, ii.box)) : measure(ii, own, s);
                    if (ii.frag == null) return null; // 測った断片と配置が合わない・まだ測っていない: 寄与を足さない
                }
            }
            List<GridItem> c = GridFlow.contributions(g, inner, MinMaxContext.NONE, s);
            return c == g.items ? new ArrayList<>(c) : c;
        });
        if (items == null) return;
        BoxGeometry g = sg.g;
        float edgeStart = columns ? g.mL + g.bL + g.pL : g.mT + g.bT + g.pT;
        float edgeEnd = columns ? g.mR + g.bR + g.pR : g.mB + g.bB + g.pB;
        int span = sg.span(columns);
        for (GridItem ii : items) {
            int start = ii.start(inner), n = ii.span(inner);
            if (reversed) start = span - start - n;
            float add = (start == 0 ? edgeStart : 0) + (start + n >= span ? edgeEnd : 0);
            GridItem p = new GridItem(ii.box, ii.g, ii.slots);
            float min = ii.minContribution(inner) + add, max = ii.maxContribution(inner) + add;
            if (columns) {
                p.colStart = sg.colStart + start;
                p.colSpan = n;
                p.colMin = min;
                p.colMax = max;
            } else {
                p.rowStart = sg.rowStart + start;
                p.rowSpan = n;
                p.rowMin = min;
                p.rowMax = max;
            }
            out.add(p);
        }
    }

    /**
     * 書字方向の違うサブグリッドの子のブロックの寸法を測る断片: 列（自分のインラインの軸）の寸法は親の行でまだ決まっていないので、
     * 初期包含ブロックの大きさへ縮小して合わせて測る（CSS Writing Modes 4 §7.3 と同じ規則）。
     */
    private static LayoutFragment measure(GridItem ii, int own, LayoutSession s) {
        float avail = WritingModes.isVertical(own) ? s.viewportH() : s.viewportW();
        BoxGeometry g = new BoxGeometry(ii.box.style, avail, s);
        float w = BoxSizing.itemWidth(ii.box, g, avail, Math.max(0, avail - g.mL - g.mR), false, Float.NaN, s);
        return s.cache().layout(ii.box, s.space(avail, w, Float.NaN, Float.NaN, ConstraintSpace.FORMATTING_ROOT), (LayoutFragment) null, s);
    }

    /** グリッドの断片 {@code f} の中の、箱 {@code b} の子の断片（無ければ null）。 */
    private static LayoutFragment childFragment(LayoutFragment f, BoxNode b) {
        f = WritingModeConverter.content(f);
        if (f.flow == null) return null;
        for (FlowChunk c : f.flow.chunks) for (LayoutFragment k : c.frags) if (k.box == b) return k;
        return null;
    }
}
