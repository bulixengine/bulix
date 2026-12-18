package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxChunk;
import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssKeywords.Alignment;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * flex の項目の要約（M8-22）: 箱の塊 1 つの流れの項目の、行に分ける前に決まる値（CSS Flexbox §9.2 の flex base size・仮の主軸の大きさ・
 * 主軸の最小と最大・伸び縮みの係数・主軸の余白、column なら幅と内容の高さで整形した断片）。不変で、行の区画の断片
 * （{@link FlowChunk#input} の {@link FlexSegment.Input}）が持ち、次のフレームは同じ塊・同じ文脈（{@link Context}）ならそのまま使う。
 *
 * <p>{@code order} で並べ替える容器では、並べ替えた順の 32 項目ずつを {@code source} の無い要約にする（使い回さない）。</p>
 */
final class FlexRun {
    /** 並べ替えた順の区切り（{@code order} を使う容器）。 */
    static final int ORDERED_RUN = 32;

    /** 項目の値を決める容器の文脈（値等価）。 */
    record Context(float cw, float ch, boolean row, boolean wrap, Alignment alignItems, BoxNode legend, int wm, float vw, float vh) {
        /** 容器の文脈。前回の値 {@code prior}（無ければ null）と同じならそれを使う。 */
        static Context of(FlexLines fl, Alignment alignItems, BoxNode legend, LayoutSession s, Context prior) {
            if (prior != null && Float.compare(prior.cw, fl.cw()) == 0 && Float.compare(prior.ch, fl.ch()) == 0 && prior.row == fl.row()
                    && prior.wrap == fl.wrap() && prior.alignItems == alignItems && prior.legend == legend && prior.wm == s.writingMode()
                    && Float.compare(prior.vw, s.viewportW()) == 0 && Float.compare(prior.vh, s.viewportH()) == 0) {
                return prior;
            }
            return new Context(fl.cw(), fl.ch(), fl.row(), fl.wrap(), alignItems, legend, s.writingMode(), s.viewportW(), s.viewportH());
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Context c && Float.compare(cw, c.cw) == 0 && Float.compare(ch, c.ch) == 0 && row == c.row && wrap == c.wrap
                    && alignItems == c.alignItems && legend == c.legend && wm == c.wm && Float.compare(vw, c.vw) == 0 && Float.compare(vh, c.vh) == 0;
        }

        @Override
        public int hashCode() {
            return Objects.hash(cw, ch, row, wrap, alignItems, System.identityHashCode(legend), wm, vw, vh);
        }
    }

    final BoxChunk source;
    final Context ctx;
    /** 流れの項目（文書の順。{@code order} の容器は並べ替えた順）と、流れの外の子（無ければ null）。 */
    final BoxNode[] items;
    final BoxNode[] oof;
    /** 項目のどれかが 0 でない {@code order} を持つか。 */
    final boolean ordered;
    /**
     * 項目の値を 1 つの配列に詰めたもの（値 {@code f} の項目 {@code i} は {@code v[f * n + i]}。{@link #BASE}〜{@link #MARGINS}、column は
     * {@link #CROSS_W} も。要約を作り直す小さな容器ごとに配列を何本も作らない）。主軸の余白は和（auto は 0）。
     */
    private final float[] v;
    /** column の項目の、その幅・内容の高さで整形した断片（row は null）。 */
    final LayoutFragment[] pass1;
    static final int BASE = 0, HYP = 1, MIN = 2, MAX = 3, GROW = 4, SHRINK = 5, MARGINS = 6, CROSS_W = 7;
    /** 仮の主軸の大きさと余白の和の総和。 */
    final float sumOuter;
    /** 伸ばす・縮める余りを受ける項目があるか（無ければ柔軟な長さは仮の大きさのまま）。縮めるのは基準の大きさが仮の大きさより大きい項目も数える。 */
    final boolean growable, shrinkable, shrinkAbove;

    /** 詰めた値 {@code v}（column なら {@code pass1} も）から作り、総和と印を数える。 */
    private FlexRun(BoxChunk source, Context ctx, BoxNode[] items, BoxNode[] oof, boolean ordered, float[] v, LayoutFragment[] pass1) {
        this.source = source;
        this.ctx = ctx;
        this.items = items;
        this.oof = oof;
        this.ordered = ordered;
        this.v = v;
        this.pass1 = pass1;
        float sum = 0;
        boolean gr = false, sh = false, above = false;
        for (int i = 0; i < items.length; i++) {
            float base = get(BASE, i), hyp = get(HYP, i), grow = get(GROW, i), shrink = get(SHRINK, i);
            sum += hyp + get(MARGINS, i);
            gr |= grow > 0 && base <= hyp;
            sh |= shrink > 0 && base >= hyp;
            above |= shrink > 0 && base > hyp;
        }
        sumOuter = sum;
        growable = gr;
        shrinkable = sh;
        shrinkAbove = above;
    }

    int size() {
        return items.length;
    }

    /** 項目 {@code i} の値 {@code f}（{@link #BASE} ほか）。 */
    float get(int f, int i) {
        return v[f * items.length + i];
    }

    /** column の要約か（項目の幅と pass 1 の断片を持つ）。 */
    boolean column() {
        return pass1 != null;
    }

    /** 項目 {@code i} の仮の主軸の大きさと余白の和。 */
    float outer(int i) {
        return get(HYP, i) + get(MARGINS, i);
    }

    /** 同じ塊・同じ文脈の要約か。 */
    boolean reusableFor(BoxChunk c, Context ctx) {
        return source == c && this.ctx.equals(ctx);
    }

    /**
     * 塊 {@code c} の流れの項目・流れの外の子を集め、項目の値を決める（{@code priors} は項目の前回の候補）。値を決めた項目は作業域 {@code work} の塊 {@code at} に
     * 置く（同じ整形の区画が作り直さずに使う。要約には持たせない）。
     */
    static FlexRun build(BoxChunk c, Context ctx, FlexLines fl, ChunkPriors priors, FlexChunks work, int at) {
        List<BoxNode> all = c.hasContents() ? c.toList() : null; // display: contents の子は中身へ展開する
        int size = all != null ? all.size() : c.size(), n = 0, no = 0;
        for (int i = 0; i < size; i++) { // 数えてから詰める（小さな容器ごとに伸びる並びを作らない）
            int kind = kind(all != null ? all.get(i) : c.get(i), ctx);
            if (kind == ITEM) n++;
            else if (kind == OUT) no++;
        }
        BoxNode[] items = new BoxNode[n], out = no > 0 ? new BoxNode[no] : null;
        boolean ordered = false;
        for (int i = 0, a = 0, b = 0; i < size; i++) {
            BoxNode k = all != null ? all.get(i) : c.get(i);
            int kind = kind(k, ctx);
            if (kind == OUT) out[b++] = k;
            if (kind != ITEM) continue;
            items[a++] = k;
            ordered |= Style.integer(k.style.flexGrid.order, 0) != 0;
        }
        FlexItem[] made = new FlexItem[items.length];
        work.setFresh(at, made);
        return measure(c, ctx, items, out, ordered, fl, priors, made);
    }

    private static final int SKIP = 0, ITEM = 1, OUT = 2;

    /** 子 {@code k} が流れの項目か、流れの外の子か、どちらでもないか。 */
    private static int kind(BoxNode k, Context ctx) {
        if (k.kind == BoxKind.NONE || k.collapsibleWhitespace() || k == ctx.legend()) return SKIP;
        if (k.outOfFlowPositioned()) return OUT; // 流れの外: 項目にしない
        return FlexLines.isCollapsed(k) ? SKIP : ITEM; // 潰した項目は主軸の場所も gap も取らない（§4.4。交差軸の支えは省略）
    }

    private static FlexRun measure(BoxChunk c, Context ctx, BoxNode[] kids, BoxNode[] oof, boolean ordered, FlexLines fl, ChunkPriors priors,
                                   FlexItem[] made) {
        int n = kids.length;
        boolean column = !ctx.row();
        float[] v = new float[(column ? 8 : 7) * n];
        LayoutFragment[] pass1 = column ? new LayoutFragment[n] : null;
        for (int i = 0; i < n; i++) {
            FlexItem it = fl.item(kids[i], priors.slots(kids[i]));
            fl.base(it);
            made[i] = it;
            v[BASE * n + i] = it.base;
            v[HYP * n + i] = it.hyp;
            v[MIN * n + i] = it.minMain;
            v[MAX * n + i] = it.maxMain;
            v[GROW * n + i] = it.grow;
            v[SHRINK * n + i] = it.shrink;
            v[MARGINS * n + i] = it.outerMain();
            if (column) {
                v[CROSS_W * n + i] = it.crossW;
                pass1[i] = it.frag;
            }
        }
        return new FlexRun(c, ctx, kids, oof, ordered, v, pass1);
    }

    /**
     * {@code order} を使う容器: 全ての塊の項目を {@code order} で安定に並べ、32 項目ずつの {@code source} の無い要約に分け直す（値は元の要約から写す。
     * 流れの外の子は最初の要約に集める）。
     */
    static FlexRun[] reorder(FlexRun[] runs) {
        int n = 0;
        List<BoxNode> oof = new ArrayList<>();
        for (FlexRun r : runs) {
            n += r.size();
            if (r.oof != null) oof.addAll(Arrays.asList(r.oof));
        }
        int[][] at = new int[n][];
        int k = 0;
        for (int ri = 0; ri < runs.length; ri++) for (int i = 0; i < runs[ri].size(); i++) at[k++] = new int[]{ri, i};
        Arrays.sort(at, (a, b) -> Integer.compare(Style.integer(runs[a[0]].items[a[1]].style.flexGrid.order, 0),
                Style.integer(runs[b[0]].items[b[1]].style.flexGrid.order, 0))); // 安定な並べ替え
        int parts = Math.max(1, (n + ORDERED_RUN - 1) / ORDERED_RUN);
        FlexRun[] outRuns = new FlexRun[parts];
        Context ctx = runs.length > 0 ? runs[0].ctx : null;
        boolean column = ctx != null && !ctx.row();
        for (int p = 0; p < parts; p++) {
            int from = p * ORDERED_RUN, m = Math.min(n, from + ORDERED_RUN) - from;
            BoxNode[] items = new BoxNode[m];
            int fields = column ? 8 : 7;
            float[] v = new float[fields * m];
            LayoutFragment[] pass1 = column ? new LayoutFragment[m] : null;
            for (int i = 0; i < m; i++) {
                FlexRun src = runs[at[from + i][0]];
                int j = at[from + i][1];
                items[i] = src.items[j];
                for (int f = 0; f < fields; f++) v[f * m + i] = src.get(f, j);
                if (column) pass1[i] = src.pass1[j];
            }
            outRuns[p] = new FlexRun(null, ctx, items, p == 0 && !oof.isEmpty() ? oof.toArray(new BoxNode[0]) : null, true, v, pass1);
        }
        return outRuns;
    }
}
