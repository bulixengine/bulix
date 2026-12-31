package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.BreakRules;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.flow_placement.PlacedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.PriorChildren;
import io.github.bulixengine.core.l3_layout.constraint_space.Columns;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 段組の容器の中身を、列の並び（行）ごとに上から組む（CSS Multicol 1・CSS Fragmentation 3。BX-185・BX-309 ⑧）。列は 1 本ずつ、前の列が返した再開の入力
 * （{@link BreakTokens}）から {@link Fragmenter} が組む。
 *
 * <ul>
 *   <li>列の並びはスパナー（{@code column-span: all}）で区切る。スパナーは内容ボックスの幅で組み直して全幅に置き、その余白は列の中身とも祖先とも
 *       相殺せず、隣り合うスパナーの余白どうしだけを相殺する（BX-309 ④）。</li>
 *   <li>{@code column-fill: balance}（既定）は、列の並びの中身の高さを列の数で割った高さから始め、列の数に収まるまで、列を高くすれば区切りが変わる
 *       最小の高さ（{@code minSpaceShortage}）だけ上げる（LayoutNG と同じ。高さで切る原子だけが残れば二分探索）。高さが確定していて
 *       {@code column-fill: auto} ならその高さまで順に埋める。列の数を超えた分は右へはみ出す列になる。</li>
 *   <li>断片化の器（{@link Fragmentainer}。外側の段組の列の中の入れ子の段組。BX-309 ①）を受けると、行の高さは器の残りまでに限る。残りの中身が列の
 *       数に器の残りで収まる行が最後の行で、そこだけを釣り合わせる。収まらなければ列の数だけを器の残りの高さで順に埋め、次の器から続ける。器の
 *       先頭でない行では、器より高くて収まらない分けない中身を、その列から後ろごと次の器へ送る（WPT multicol-nested-013）。分けられるスパナーは
 *       器の切れ目で分ける（BX-309 ⑤）。器の切れ目の位置（{@link #breaks}）を出力に持ち、外側の歩き手が行ごとの断片に分ける（{@link NestedRows}）。</li>
 *   <li>{@code column-rule} は、どちらも中身のある列の間の中央に矩形を置く。</li>
 * </ul>
 *
 * <p>どの箱をどう分けるか:</p>
 * <ul>
 *   <li>列は 1 本ずつ、前の列が返した再開の入力（{@link BlockBreakToken}）から組む。列に丸ごと入る子は列の幅で組んだ断片をそのまま置き、
 *       区切りをまたぐ箱だけを切り出して印（{@code BreakToken}）を付ける。切り出した断片は次のフレームの照合で箱の全体の断片として使われない
 *       （次のフレームの前回の結果は、列に分ける前の中身。{@code ColumnOutput#whole}）。シーンは断片ごとに層を作り、節から層を引く問いは
 *       1 対多で答える。</li>
 *   <li>流れの外の子（包含ブロックが置いた箱）・外側の {@code ::marker}・legend は、上端の入る列の断片が持つ。列をまたぐ流れの外の箱は器の並びで
 *       分ける（{@link OofSplit}）。段組の容器が置く流れの外の子孫の静的位置は、それが入る列へ写す（{@link ColumnMarks#map}）。</li>
 *   <li>flex・grid・表の容器も分ける: 項目・行・セルは同じ区切りの線で切る平行の流れ。次の列へ続く箱の断片は列の下端まで伸び、高さ auto の箱は
 *       送った中身の分だけ組んだ高さを超える（CSS Fragmentation 3 §4.4）。{@code break-inside: avoid} は好みで、丸ごと収まる列が無ければ分ける。</li>
 * </ul>
 *
 * <p>LIMITATION(制約): スクロールコンテナ・size containment・置換要素は途中で分けない（列より高ければはみ出す）。flex の行の中の項目は行ごとに
 * まとめて送らない（平行の流れとして同じ区切りの線で切る）。表の見出しの行（{@code thead}・{@code tfoot}）を断片ごとに繰り返さない。列をまたぐ
 * 流れの外の箱は、段組の容器から包含ブロックまでに重なりの文脈・切り抜きがあれば分けない。高さ auto の {@code column-fill: auto} の入れ子の
 * 段組が、器を受けて最初の列に順に詰めた形で全体の断片より高くなり、外側の列の下端に届かなければ、全体の断片のまま置く。</p>
 */
public final class ColumnFlow {
    /** 列の数の上限（低い列に高い中身を詰めるときの止め）。 */
    private static final int MAX_COLUMNS = 1000;
    private static final float EPS = Fragmentainer.EPS;

    private final LayoutSession s;
    private final Style st;
    private final Columns c;
    private final Fragmentainer fr;
    private final boolean fillAuto, rtl;
    private final float limitH, insetL, insetT;
    private final LayoutFragment root;
    private final Fragmenter fx;
    private final ColumnMarks marks;
    private final PlacedFlow out = new PlacedFlow(8);
    private final List<LineFragment> lines = new ArrayList<>();
    private OofSplit oofs;
    /** 置いた高さ（内容ボックスの上端から）。 */
    private float cursor;
    /** 今の器の残り（{@link #cursor} から。器を受けなければ無限）と、今の器にまだ何も置いていないか。 */
    private float room;
    private boolean atStart;
    private float[] breaks = new float[4];
    private int nb, rowCount;
    /**
     * 器を受けて組んだとき、器の高さをどれだけ伸ばせば行の区切りのどれかが変わるか（各行の列の区切りの {@code minSpaceShortage} の最小。
     * 高さで切る原子・器で分けるスパナーが区切りを決めるなら NaN）。外側の段組の釣り合わせが二分探索せずに上げる幅（BX-309 ⑧）。
     */
    private float rowShortage = Float.POSITIVE_INFINITY;
    /** 最後に測った入力と、その中身の下端・分けない最も高い原子（{@link #measure}。同じ入力を測り直さない）。 */
    private BreakTokens measured;
    private boolean hasMeasure;
    private float mTotal, mTallest;
    /** 釣り合わせで収まった最後の試しと、その入力と高さ（{@link #kept}）。 */
    private Pass fit;
    private BreakTokens fitToken;
    private float fitH;
    /** 後ろの器に置く断片（スパナーの箱が終わった後ろの器へはみ出す中身）。 */
    private LayoutFragment[] pendF = new LayoutFragment[0];
    private float[] pendX = new float[0], pendY = new float[0];
    private int[] pendSeg = new int[0];
    private int nPend;
    /** 試しの列の出力の捨て場（スパナーの前の中身の無い並びを飛ばす）と、使い回す試しの入れ物（{@link #pass}）。 */
    private final PlacedFlow scratch = new PlacedFlow(8);
    private final List<LineFragment> scratchLines = new ArrayList<>();
    private Pass spare;

    private ColumnFlow(Style st, Columns c, LayoutFragment root, Fragmentainer fr, float limitH, float insetL, float insetT, LayoutSession s) {
        this.s = s;
        this.st = st;
        this.c = c;
        this.root = root;
        this.fr = fr;
        this.fillAuto = st.rare.columnFill == PropertyKeywords.ColumnFill.AUTO;
        this.rtl = st.facts.rtl;
        this.limitH = limitH;
        this.marks = new ColumnMarks(c, rtl, Columns.ruleWidth(st, s), insetL, insetT);
        this.insetL = insetL;
        this.insetT = insetT;
        this.fx = new Fragmenter(s);
        this.room = fr == null ? Float.POSITIVE_INFINITY : fr.first() - insetT;
        this.atStart = fr != null && fr.atStart() && insetT <= EPS;
    }

    /**
     * 列の幅で組んだ中身（容器自身の行 {@code lines}、または子の並び {@code flow}。内容ボックス基準）を列に分ける。引数は
     * {@link ColumnFlow#fragment} と同じ。
     */
    public static ColumnResult fragment(BoxNode node, Columns c, LineFragment[] lines, ChunkedFlow flow, float contentH, float limitH, float cw,
                                    float pct, int flags, float insetL, float insetT, Fragmentainer fr, boolean inColumns, LayoutFragment prior,
                                    LayoutSession s) {
        if (lines == null && flow == null) return new ColumnResult(null, null, contentH, null, null, null, null, Float.POSITIVE_INFINITY);
        Style st = node.style;
        ConstraintSpace space = s.space(c.width(), Float.NaN, Float.NaN, Float.NaN, flags);
        LayoutFragment root = LayoutFragment.of(null, space, c.width(), contentH).flow(flow).lines(lines).noBaselines().build();
        ColumnFlow cf = new ColumnFlow(st, c, root, fr, limitH, insetL, insetT, s);
        // 列をまたぐ流れの外の子孫は器の並びで分ける（BX-309 ⑥）。断片化の器を受けた入れ子の段組の中は分けない
        if (fr == null && flow != null) cf.oofs = new OofSplit(c, cf.rtl, !Float.isNaN(limitH) || inColumns, s);
        cf.run(contentH, cw, pct, flags, prior);
        LineFragment[] ls = lines == null ? null : cf.lines.toArray(new LineFragment[0]);
        ChunkedFlow fl = flow == null ? null : cf.out.flow(space);
        return new ColumnResult(ls, fl, LayoutUnit.snap(cf.cursor), cf.marks.rules(), cf.breaks(), cf.marks.windows(),
                cf.oofs != null ? cf.oofs.place(insetL, insetT) : null, cf.rowShortage);
    }

    /** 再開の入力 {@code t} の、根の再開の位置（組んだ中身の座標。始まっていなければ 0）。 */
    private float cutOf(BreakTokens t) {
        BlockBreakToken r = t == null ? null : t.of(root);
        return r == null ? 0 : r.consumed();
    }

    /** 再開の入力 {@code t} から組む列が最初に中身を置く根の子の番号（前の列から続く子か、まだ始まっていない子。{@link BlockBreakToken#from}）。 */
    private int firstOf(BreakTokens t) {
        BlockBreakToken r = t == null ? null : t.of(root);
        return r == null ? 0 : r.from();
    }

    private void run(float contentH, float cw, float pct, int flags, LayoutFragment prior) {
        BreakTokens token = null;
        float start = 0, placed = 0;
        // スパナーの余白（BX-309 ④）: 列の中身の余白とは相殺せず、隣り合うスパナーの余白どうしだけを相殺する（正の最大と負の最小の組。前のスパナーの
        // 下の余白は、次に列の並びがあればその前に、隣のスパナーならその上の余白と相殺して足す。WPT multicol-span-all-margin-*）
        float sp = 0, sn = 0;
        PriorChildren spans = null; // 前回の容器の断片から全幅に組んだスパナーを引く（最初のスパナーで作る。切り出した断片は照合で外れる）
        for (int g = 0; g < MAX_COLUMNS * 4; g++) {
            if (oofs != null) oofs.clearCandidates();
            fx.candidates = oofs;
            measure(token);
            LayoutFragment span = fx.spanner;
            float spanTop = fx.spannerTop;
            boolean last = span == null, has = fx.breaker.measuredBottom != Float.NEGATIVE_INFINITY;
            float rowStart = cutOf(token), end = start;
            if (g > 0 && (last || fx.touched)) { // 前のスパナーとの間に列の並び（中身の無い箱の始まりでもよい）がある
                advance(sp + sn);
                sp = sn = 0;
            }
            BreakTokens next;
            if (has) {
                end = rowStart + fx.breaker.measuredBottom;
                next = group(token, last);
                placed = Math.max(placed, end);
            } else {
                next = last ? null : skip(token);
            }
            if (last) {
                // 最後の子の下の余白。前の並びの float が組んだ中身の下端まで伸びていても足さない（WPT float-with-line-after-spanner）
                advance(Math.max(0, contentH - Math.max(Math.max(end, start), placed)));
                break;
            }
            // スパナー: 内容ボックスの幅で、独立した整形コンテキストの根として組み直す。前の列の並びの中身の最後の余白は区切りで切り捨て（CSS
            // Fragmentation 3 §5.2）、スパナー自身の上の余白を置いた中身の下から足す（負の余白は上へ戻す。WPT multicol-span-all-children-height-009）
            float ny = rowStart + spanTop;
            ConstraintSpace wide = s.childSpace(span.box, cw, Float.NaN, Float.NaN, pct, flags | ConstraintSpace.FORMATTING_ROOT); // % の高さは段組の容器が基準
            if (spans == null) spans = PriorChildren.flow(prior, s);
            LayoutFragment full = s.cache().layout(span.box, wide, PriorChildren.take(spans, span.box), s);
            sp = Math.max(sp, full.topPos());
            sn = Math.min(sn, full.topNeg());
            float y = spanner(sp + sn, full, full.marginLeft);
            sp = full.bottomPos();
            sn = full.bottomNeg();
            marks.addWindow(ny, 0, y, -1);
            start = ny + span.height;
            token = next;
        }
        finish();
    }

    /** {@code token} から次のスパナーまでの中身を測る（{@link Fragmenter#measure}。流れの外の箱の候補は {@code fx.candidates} が受ける）。 */
    private void measure(BreakTokens token) {
        fx.measure(root, st, token);
        fx.candidates = null;
        measured = token;
        hasMeasure = true;
        mTotal = fx.breaker.measuredBottom;
        mTallest = fx.breaker.tallest;
    }

    /** 中身の無い列の並び（スパナーの前に原子が無い）を飛ばし、スパナーの後ろの再開の入力を返す。 */
    private BreakTokens skip(BreakTokens token) {
        fx.scan(root, st, token, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY);
        scratch.n(0);
        scratchLines.clear();
        return fx.build(root, st, token, Float.POSITIVE_INFINITY, 0, scratch, scratchLines, 0, 0, -1);
    }

    // ==========================================
    // 列の並び
    // ==========================================

    /**
     * 何本かの列を試しに組んだ結果。列の出力は置く位置（今の {@link #cursor} と列の横の位置）で組んで持ち、{@link #place} がそのまま列の出力に
     * する（LayoutNG と同じく、釣り合わせの最後の試しの組みが結果。組み直さない）。
     */
    private static final class Pass {
        int used;
        boolean done;
        float height;
        float shortage = Float.POSITIVE_INFINITY;
        boolean fromCut;
        float[] colH = new float[4];
        float[] cuts = new float[4];
        int[] firsts = new int[4];
        /** 列ごとの出力の終わり（{@link #kids}・{@link #lines} の数）と、列の後ろの再開の入力。 */
        int[] kidEnd = new int[4], lineEnd = new int[4];
        BreakTokens[] after = new BreakTokens[4];
        final PlacedFlow kids = new PlacedFlow(8);
        final List<LineFragment> lines = new ArrayList<>();
        /** 組んだ列の高さ（{@code extent}）と、歩きが列の高さ・流れの外の箱を読んだか（{@link Fragmenter#readExtent}）。 */
        float extent;
        boolean readExtent, readOof;

        Pass reset() {
            used = 0;
            done = readExtent = readOof = fromCut = false;
            height = 0;
            shortage = Float.POSITIVE_INFINITY;
            kids.n(0);
            lines.clear();
            return this;
        }

        void grow(int col) {
            if (col < colH.length) return;
            int m = col * 2;
            colH = Arrays.copyOf(colH, m);
            cuts = Arrays.copyOf(cuts, m);
            firsts = Arrays.copyOf(firsts, m);
            kidEnd = Arrays.copyOf(kidEnd, m);
            lineEnd = Arrays.copyOf(lineEnd, m);
            after = Arrays.copyOf(after, m);
        }
    }

    /**
     * {@code token} から、高さ {@code h} の列を {@code maxCols} 本まで、今の位置（{@link #cursor}）に試しに組む。出力は試しの入れ物に持つ
     * （前の試しの入れ物は使い回す。釣り合わせで収まった試し {@link #fit} は使い回さない）。
     */
    private Pass pass(BreakTokens token, float h, float fresh, int maxCols) {
        return pass(token, h, fresh, maxCols, false);
    }

    /**
     * {@code trial} は釣り合わせの試し（収まるかと {@code minSpaceShortage} だけを読む）: 最後の列を数えて中身が残れば、組まずに収まらない試しに
     * する（収まらない試しの出力は使わない。列の並び 1 つ分の歩きを省く）。
     */
    private Pass pass(BreakTokens token, float h, float fresh, int maxCols, boolean trial) {
        Pass p = (spare != null && spare != fit ? spare : new Pass()).reset();
        spare = p;
        p.extent = h;
        BreakTokens t = token;
        float base = cutOf(token);
        for (int col = 0; col < maxCols && col < MAX_COLUMNS; col++) {
            p.grow(col);
            p.cuts[col] = cutOf(t) - base;
            p.firsts[col] = firstOf(t);
            fx.scan(root, st, t, h, fresh);
            ColumnBreaker b = fx.breaker;
            p.colH[col] = b.bottom;
            p.height = Math.max(p.height, b.bottom);
            if (b.shortage < p.shortage) {
                p.shortage = b.shortage;
                p.fromCut = b.shortageFromCut;
            }
            p.used = col + 1;
            if (trial && col == maxCols - 1 && Float.isFinite(b.line)) return p; // 最後の列で区切った: 中身が残る（done は偽）
            BreakTokens next = fx.build(root, st, t, h, h, p.kids, p.lines, c.x(col, rtl), cursor, -1);
            p.readExtent |= fx.readExtent;
            p.readOof |= fx.readOof;
            p.kidEnd[col] = p.kids.n();
            p.lineEnd[col] = p.lines.size();
            p.after[col] = next;
            if (next == null || fx.rowEnded()) {
                p.done = true;
                return p;
            }
            t = next;
        }
        return p;
    }

    /** 釣り合わせで収まった最後の試し（{@link #kept}。同じ入力と高さの試しを繰り返さない）。 */
    private void keep(BreakTokens token, float h, Pass p) {
        fitToken = token;
        fitH = h;
        fit = p;
        if (spare == p) spare = null;
    }

    /**
     * {@code token} から高さ {@code h} の列を {@code maxCols} 本まで試しに組んだ結果。釣り合わせが同じ入力と高さで収まった試しを残していればそれを
     * 使う（収まって終わった試しは列の数の上限に依らない。釣り合わせは高さの決まっていない列で試す）。
     */
    private Pass kept(BreakTokens token, float h, int maxCols) {
        Pass p = fit != null && fitToken == token && Float.compare(fitH, h) == 0 && !fx.definite ? fit : pass(token, h, h, maxCols);
        if (fit != null && spare == null) spare = fit;
        fit = null;
        return p;
    }

    /** 高さ {@code h} で、中身が列の数 {@code count} に収まるか。 */
    private boolean fits(Pass p, int count) {
        return p.done && p.used <= count;
    }

    /** 列の高さの上限（列に収まる最小の高さ、または確定した高さ {@code cap}）。 */
    private float limit(BreakTokens token, float cap, boolean fill) {
        if (!Float.isNaN(cap) && fill) return Math.max(cap, 0.01f);
        float balanced = balanced(token, c.count());
        return Float.isNaN(cap) ? balanced : Math.min(balanced, Math.max(cap, 0.01f));
    }

    /**
     * 列の数 {@code count} に収まる最小の列の高さ。中身の高さを列の数で割った高さ（分けない最も高い原子より低くしない。WPT css-break
     * multi-line-row-flex-fragmentation-008）から始め、収まらなければ {@code minSpaceShortage} だけ上げる。高さで切る原子だけが区切りを決める
     * なら二分探索で詰める。
     */
    private float balanced(BreakTokens token, int count) {
        if (!hasMeasure || measured != token) measure(token);
        float total = Math.max(0, mTotal), tallest = mTallest;
        if (count <= 1) return total;
        float h = Math.min(total, Math.max(total / count, tallest)), fail = 0;
        boolean bisect = false;
        for (int it = 0; it < 24; it++) {
            Pass p = pass(token, h, h, count, true);
            if (fits(p, count)) {
                keep(token, h, p);
                if (!bisect) return h;
                break;
            }
            fail = h;
            if (!(p.shortage < Float.POSITIVE_INFINITY) || p.fromCut) {
                bisect = true;
                break;
            }
            h = Math.min(total, h + p.shortage);
            if (h >= total - EPS) return total;
        }
        float lo = fail, hi = total;
        for (int i = 0; i < 24 && hi - lo > 0.01f; i++) {
            float mid = (lo + hi) / 2;
            Pass p = pass(token, mid, mid, count, true);
            if (fits(p, count)) {
                keep(token, mid, p);
                hi = mid;
            } else {
                lo = mid;
            }
        }
        return hi;
    }

    /**
     * 列の並び（{@code token} から次のスパナーまで）を行に置き、スパナーの後ろの再開の入力を返す（中身が終われば null）。{@code lastGroup} は最後の
     * 列の並び（確定した高さの残りを列の高さにする。スパナーの前の列の並びは常に釣り合わせる。WPT no-balancing-after-column-span）。
     */
    private BreakTokens group(BreakTokens token, boolean lastGroup) {
        while (true) {
            if (fr != null && room <= EPS) nextFragmentainer();
            float rowLimit = lastGroup && !Float.isNaN(limitH) ? Math.max(0, limitH - cursor) : Float.NaN;
            Pass p;
            int cols;
            float rowH, extent, h;
            boolean last;
            if (fr == null) {
                fx.definite = false;
                // 釣り合わせる最後の並びは、そこから始まる流れの外の箱も列の数に収まる高さまで釣り合わせる（段組の容器の高さが上限）。候補は
                // 釣り合わせの最初の測りで集める
                boolean balance = Float.isNaN(rowLimit) || !fillAuto, collect = oofs != null && lastGroup && balance;
                boolean fresh = collect && (!hasMeasure || measured != token); // 同じ入力を測ったなら候補は集めてある
                if (fresh) oofs.clearCandidates();
                fx.candidates = fresh ? oofs : null;
                float limit = limit(token, rowLimit, fillAuto);
                float raised = collect ? raise(token, limit) : limit;
                if (!Float.isNaN(rowLimit)) raised = Math.max(limit, Math.min(raised, rowLimit));
                fx.definite = fillAuto && !Float.isNaN(rowLimit);
                p = kept(token, raised, MAX_COLUMNS);
                cols = p.used;
                rowH = raised > limit ? Math.max(p.height, raised) : p.height;
                extent = extent(raised, rowLimit, rowH);
                h = raised;
                last = true;
            } else {
                fx.definite = true;
                Pass seq = pass(token, room, fr.next(), c.count()); // 列の数で止める（残れば収まらない）
                rowShortage = seq.fromCut ? Float.NaN : Math.min(rowShortage, seq.shortage);
                last = (fits(seq, c.count()) && (atStart || seq.height <= room + EPS)) || ++rowCount >= Fragmentainer.MAX_ROWS;
                if (last) {
                    float cap = Float.isNaN(rowLimit) ? room : Math.min(rowLimit, room);
                    fx.definite = false;
                    float limit = limit(token, cap, fillAuto && lastGroup);
                    fx.definite = fillAuto && lastGroup;
                    p = kept(token, limit, MAX_COLUMNS);
                    cols = p.used;
                    rowH = p.height;
                    // column-fill: auto で次の列へ進んだ行は、器の残り（列の高さ）を使い切る（WPT multicol-nested-020・-027）
                    if (fillAuto && lastGroup && cols > 1) rowH = Math.max(rowH, limit);
                    extent = lastGroup ? extent(limit, cap, rowH) : rowH;
                    h = limit;
                } else {
                    // 列の数だけを器の残りで順に埋める。器の先頭でなければ、器の残りより高い列から後ろは次の器へ送る
                    p = seq;
                    cols = Math.min(c.count(), seq.used);
                    if (!atStart) {
                        int k = 0;
                        while (k < cols && seq.colH[k] <= room + EPS) k++;
                        cols = k;
                    }
                    rowH = Math.max(0, room);
                    extent = rowH;
                    h = room;
                }
            }
            BreakTokens next = place(token, h, fr != null && !last ? fr.next() : h, cols, cursor, extent, p);
            float ruleH = rowH;
            if (last && lastGroup && !Float.isNaN(limitH)) ruleH = Math.max(rowH, limitH - cursor);
            if (fr != null) ruleH = Math.min(ruleH, Math.max(rowH, room));
            marks.addRules(cols, cursor, ruleH);
            advance(rowH);
            if (last) return next;
            token = next;
        }
    }

    /** 流れの外の箱も列の数に収まる高さ（{@link OofSplit#raise}）。 */
    private float raise(BreakTokens token, float limit) {
        if (fx.candidates != null) measure(token); // 候補を集める測りを釣り合わせがしなかった（確定した高さ）
        return oofs.raise((hh, cuts) -> {
            Pass p = pass(token, hh, hh, c.count() + 1);
            System.arraycopy(p.cuts, 0, cuts, 0, Math.min(p.used, cuts.length));
            return p.done ? p.used : c.count() + 1;
        }, c.count(), limit);
    }

    /**
     * 列の高さ: {@code column-fill: auto} で高さが確定していればその高さ（{@code limit}）、釣り合わせたなら一番高い列の中身の高さ {@code rowH}。
     */
    private float extent(float limit, float cap, float rowH) {
        return fillAuto && !Float.isNaN(cap) ? limit : rowH;
    }

    /**
     * {@code token} から {@code cols} 本の列（高さ {@code h}）を、内容ボックスの上端から {@code top} の位置に組んで置き、続きの再開の入力を返す。
     * {@code p} は同じ入力・高さ・位置で列を組んだ試しで、歩きが列の高さ（試しは {@code h}）も流れの外の箱も読まなければ、その出力の先頭
     * {@code cols} 列をそのまま置く。
     */
    private BreakTokens place(BreakTokens token, float h, float fresh, int cols, float top, float extent, Pass p) {
        int base = oofs != null ? oofs.row(cols, top, extent) : 0;
        if (cols <= p.used && !(p.readOof && oofs != null) && !(p.readExtent && p.extent != extent)) {
            float cut0 = cutOf(token);
            for (int col = 0; col < cols; col++) marks.addWindow(cut0 + p.cuts[col], c.x(col, rtl), top, p.firsts[col]);
            int nk = cols == 0 ? 0 : p.kidEnd[cols - 1], nl = cols == 0 ? 0 : p.lineEnd[cols - 1];
            for (int i = 0; i < nk; i++) out.add(p.kids.f()[i], p.kids.x()[i], p.kids.y()[i]);
            lines.addAll(p.lines.subList(0, nl));
            return cols == 0 ? token : p.after[cols - 1];
        }
        fx.oofs = oofs;
        BreakTokens t = token;
        for (int col = 0; col < cols; col++) {
            float cut = cutOf(t), dx = c.x(col, rtl);
            marks.addWindow(cut, dx, top, firstOf(t));
            fx.scan(root, st, t, h, fresh);
            t = fx.build(root, st, t, h, extent, out, lines, dx, top, base + col);
            if (t == null || fx.rowEnded()) break;
        }
        fx.oofs = null;
        return t;
    }

    // ==========================================
    // スパナー・断片化の器
    // ==========================================

    /**
     * スパナー {@code full}（全幅に組んだ断片。上下の余白は持たない）を、置いた中身の下から {@code gap} の位置に、横 {@code x} に置き、最初の断片の
     * 上端を返す。断片化の器を受けていれば、器の残りに収まらないスパナーは器の切れ目で分ける（BX-309 ⑤。WPT spanner-fragmentation-*）。箱が器の
     * 下端まで届けば次の器へ続け、箱が終わった後ろの器へはみ出す中身は、その器を開くときに置く。器の先頭でなく、最初の断片の分けない中身が器の
     * 残りに収まらなければ、丸ごと次の器へ送る。器の切れ目の余白は捨てる（負の余白は器の中に残す。WPT spanner-fragmentation-007）。
     */
    private float spanner(float gap, LayoutFragment full, float x) {
        if (fr != null && room - gap <= EPS) {
            advance(Math.max(0, room));
            nextFragmentainer();
            gap = 0;
        }
        if (fr != null) rowShortage = Float.NaN; // スパナーを器へ送る・分ける位置は器の高さで変わる
        boolean splits = fr != null && (BreakRules.splittable(full, s) || BreakRules.breakable(full, s));
        LayoutFragment wrap = splits ? LayoutFragment.walkerRoot(full) : null;
        Fragmenter fs = splits ? new Fragmenter(s) : null;
        float reach = full.height;
        if (splits) {
            fs.measure(wrap, full.box.style, null);
            reach = Math.max(full.height, fs.breaker.measuredBottom);
        }
        if (!splits || gap + reach <= room + EPS) {
            if (fr != null && !atStart && gap + full.height > room + EPS) { // 分けないスパナーは丸ごと次の器へ
                advance(Math.max(0, room));
                nextFragmentainer();
                gap = 0;
            }
            float y = cursor + gap;
            out.add(full, x, y);
            advance(gap + full.height);
            return y;
        }
        float first = cursor + gap, frTop = first, avail = room - gap;
        int ahead = 0;
        boolean open = true, pushed = false;
        BreakTokens token = null;
        PlacedFlow kids = new PlacedFlow(1);
        for (int piece = 0; piece < Fragmentainer.MAX_ROWS; piece++) {
            fs.scan(wrap, full.box.style, token, avail, fr.next());
            if (piece == 0 && !pushed && !atStart && fs.breaker.bottom > avail + EPS) {
                advance(Math.max(0, room)); // 最初の断片の分けない中身が収まらない: 丸ごと次の器へ
                nextFragmentainer();
                first = frTop = cursor;
                avail = room;
                pushed = true;
                piece = -1;
                continue;
            }
            kids.n(0);
            BreakTokens next = fs.build(wrap, full.box.style, token, avail, avail, kids, null, 0, 0, -1);
            LayoutFragment part = kids.n() > 0 ? kids.f()[0] : null;
            float dy = part == null ? 0 : kids.y()[0]; // 器の上端（最初の断片はスパナーの上端）からの位置
            boolean more = next != null;
            if (open) {
                if (part != null) out.add(part, x, frTop + dy);
                float bottom = frTop + (part == null ? 0 : dy + part.height);
                if (more && bottom >= frTop + avail - EPS) { // 箱が器の下端まで届く: 次の器へ続く
                    advance(Math.max(0, room));
                    nextFragmentainer();
                    frTop = cursor;
                } else {
                    open = false;
                    advance(Math.max(0, bottom - cursor));
                }
            } else if (part != null) {
                pend(part, x, dy, nb + ahead);
            }
            if (!more) break;
            if (!open) ahead++;
            token = next;
            avail = fr.next();
        }
        return first;
    }

    /** 後ろの器 {@code seg}（器の通し番号）に、その上端から {@code dy} の位置で置く断片を預ける（スパナーの箱が終わった後ろのはみ出す中身）。 */
    private void pend(LayoutFragment f, float x, float dy, int seg) {
        if (nPend == pendF.length) {
            int m = Math.max(4, nPend * 2);
            pendF = Arrays.copyOf(pendF, m);
            pendX = Arrays.copyOf(pendX, m);
            pendY = Arrays.copyOf(pendY, m);
            pendSeg = Arrays.copyOf(pendSeg, m);
        }
        pendF[nPend] = f;
        pendX[nPend] = x;
        pendY[nPend] = dy;
        pendSeg[nPend++] = seg;
    }

    /** 器 {@link #nb}（今開いた器。上端 {@code top}）に預けた断片を置く。 */
    private void flush(float top) {
        int m = 0;
        for (int i = 0; i < nPend; i++) {
            if (pendSeg[i] == nb) {
                out.add(pendF[i], pendX[i], top + pendY[i]);
            } else {
                pendF[m] = pendF[i];
                pendX[m] = pendX[i];
                pendY[m] = pendY[i];
                pendSeg[m++] = pendSeg[i];
            }
        }
        for (int i = m; i < nPend; i++) pendF[i] = null;
        nPend = m;
    }

    /**
     * 中身を置き終えた後: 預けた断片（箱が終わった後ろの器へはみ出す中身）が残れば、その器を開く。置いた高さ（{@link #cursor}）は伸ばさない
     * （段組の容器の箱は中身で終わり、後ろの器の断片は高さ 0）。
     */
    private void finish() {
        if (fr == null) return;
        float y = cursor, r = room;
        while (nPend > 0 && nb < Fragmentainer.MAX_ROWS) {
            y += Math.max(r, 0);
            addBreak(y);
            flush(y);
            r = fr.next();
        }
    }

    /** 置いた中身の下に {@code dy} を足す。 */
    private void advance(float dy) {
        cursor += dy;
        if (fr == null) return;
        room -= dy;
        if (dy > EPS) atStart = false;
    }

    private void nextFragmentainer() {
        addBreak(cursor);
        flush(cursor);
        room = fr.next();
        atStart = true;
    }

    private void addBreak(float y) {
        if (nb == breaks.length) breaks = Arrays.copyOf(breaks, nb * 2);
        breaks[nb++] = y;
        out.segment(y);
    }

    /** 器の切れ目の位置（border-box の上端から。器を受けないか、切れ目が無ければ null）。 */
    private float[] breaks() {
        if (fr == null || nb == 0) return null;
        float[] outB = new float[nb];
        for (int i = 0; i < nb; i++) outB[i] = breaks[i] + insetT;
        return outB;
    }
}
