package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l2_document.css.computed_style.Style;

import io.github.bulixengine.core.l3_layout.layout_fragment.BreakRules;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.flow_placement.PlacedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.constraint_space.BreakToken;
import io.github.bulixengine.core.l3_layout.constraint_space.Columns;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/**
 * 上から組む断片化の歩き手（CSS Fragmentation 3。LayoutNG のブロックの断片化。BX-309 ⑧。決定 CV）。段組の容器の中身（列の幅で組んだ全体の断片）を、
 * 列（器）を 1 本ずつ、前の列が返した再開の入力（{@link BreakTokens}）から上へ歩いて組む。
 *
 * <ul>
 *   <li><b>数える</b>（{@link #scan}）: 列の上端から列の下端の少し先まで、分けられる単位（原子）を区切りの印つきで {@link ColumnBreaker} へ足し、
 *       区切りを決めさせる。列の下端より下で始まる箱には下りない（最初の 1 つの原子だけを、区切りの位置を決めるために足す）。</li>
 *   <li><b>組む</b>（{@link #build}）: 同じ順に歩き直し、決めた区切りの手前を列の断片にする。列に丸ごと入る子は全体の断片をそのまま置き
 *       （前回の結果の参照のまま）、区切りをまたぐ箱だけを切り出して印（{@link BreakToken}）を付け、続きの再開の入力を作る。</li>
 *   <li><b>測る</b>（{@link #measure}）: 列の並び（次のスパナーまで）の中身の高さと、分けない最も高い原子を 1 回で数える（釣り合わせの最初の高さ）。</li>
 * </ul>
 *
 * <p>前の列から続く箱は列の上端から始まり、全体の断片の座標を再開の位置（{@link BlockBreakToken#consumed}）だけ上へずらして置く。前の列から続く
 * 指定した高さの箱は、指定した高さから前の断片の高さの和（{@code consumedBlockSize}）を引いた高さで終わり、後ろの中身はその下から続く。入れ子の
 * 段組の行も同じく、後ろの中身は行の下から続く（全体の断片との差を、後ろの中身の位置に足す）。</p>
 */
final class Fragmenter {
    static final float EPS = Fragmentainer.EPS;
    private static final int MEASURE = 0, SCAN = 1, BUILD = 2;

    private final LayoutSession s;
    final ColumnBreaker breaker = new ColumnBreaker();
    private final IdentityHashMap<LayoutFragment, List<NestedRows>> nestMemo = new IdentityHashMap<>();

    private int mode;
    /** 列の下端（列の上端から）・列の高さ（次の列へ続く箱の断片を伸ばす）・新しい列の高さ（直前の {@link #scan} の。組むときも同じ値を使う）。 */
    private float limit = Float.POSITIVE_INFINITY, extent, fresh = Float.POSITIVE_INFINITY;
    /** 列の高さが確定している（釣り合わせの探索でない。高さ auto の {@code column-fill: auto} の入れ子の段組は器を受けた形で置く）。 */
    boolean definite;
    private BreakTokens in, out;
    private LayoutFragment root;
    private int atomNo;
    private boolean firstOnly, halt;
    /** 歩きを止めたスパナー（無ければ null）と、その上端（列の座標）。 */
    LayoutFragment spanner;
    float spannerTop;
    /** 歩き始めてから、原子か箱の始まりを訪ねたか（隣り合うスパナーの判定）。 */
    boolean touched;
    private final PendingBreaks pending = new PendingBreaks();
    /** 前の列から続く箱が全体の断片と違う高さで終わった分（後ろの中身の位置に足す）。 */
    private float shift;
    /** 前の列から続く箱が始まる列の座標（列の上端。繰り返す表の見出しの中ではその下。BX-309 ⑨）。 */
    private float rt;
    /** 子の歩きが返す値: 断片の上端・中身の届く下端・箱の実際の下端（列の座標。親から見た位置と違えば後ろの兄弟をずらす。NaN はずらさない）。 */
    private float pieceTop, reachOut, bottomOut;
    private boolean endsOut;
    /** 根の出力（組むとき）。 */
    private PlacedFlow rootKids;
    private List<LineFragment> rootLines;
    private float rootDx, rootDy;
    /** 流れの外の箱を器で分ける預け先（無ければ null。{@link OofSplit}）と、組んでいる列の器の番号・根の横の位置。 */
    OofSplit oofs;
    /** 釣り合わせに数える流れの外の箱の預け先（測るときだけ。無ければ null）。 */
    OofSplit candidates;
    private int column, isolated;
    private float boxX;
    /** 歩いている箱が主軸の縦の flex の容器（その子は flex の項目で、指定した高さで高さが決まらない）。 */
    private boolean inColumnFlex;
    /**
     * 列に丸ごと収まる行だけの箱を 1 つの原子に数える、原子の番号の上限（{@link #whole}。この番号より前で始まる箱だけ）。区切りがその中か前に来た
     * 箱から後ろは行ごとに数え直す（{@link #scan}。前の箱は丸ごとのまま）。
     */
    private int fineFrom;
    /**
     * 直前の {@link #build} が列の高さ（{@code extent}。次の列へ続く箱の断片を伸ばす）を読んだか・流れの外の子を置いた箱に当たったか。どちらも
     * 無ければ、出力は同じ入力と列の高さで組んだ出力と同じ（{@code extent} と流れの外の箱の預け先に依らない。{@link ColumnFlow} が釣り合わせの
     * 試しの出力をそのまま列の出力にする）。
     */
    boolean readExtent, readOof;

    Fragmenter(LayoutSession s) {
        this.s = s;
    }

    // ==========================================
    // 入口
    // ==========================================

    /** 根 {@code root}（段組の容器の中身）の、{@code in} から次のスパナーまでを 1 本の無限の列で数える（{@link ColumnBreaker#measuredBottom}）。 */
    void measure(LayoutFragment root, Style st, BreakTokens in) {
        run(MEASURE, root, st, in, Float.POSITIVE_INFINITY);
    }

    /** 列 1 本（高さ {@code limit}・新しい列の高さ {@code fresh}）の区切りを決める（結果は {@link #breaker}）。 */
    void scan(LayoutFragment root, Style st, BreakTokens in, float limit, float fresh) {
        this.fresh = fresh;
        fineFrom = Integer.MAX_VALUE;
        run(SCAN, root, st, in, limit);
        breaker.decide(limit, fresh);
        // 区切りが丸ごと数えた箱の中か前に来た: その箱から後ろを行ごとに数え直す（組むときも同じ数え方で歩く）。数え直した区切りがさらに前の
        // 丸ごとの箱に掛かれば、そこから数え直す（番号は減り続け、0 なら全て行ごと。列 1 本の費用を区切りの近くの箱に比例させる）
        while (!breaker.holdsWhole() && fineFrom > 0) {
            int from = breaker.wholeFrom();
            fineFrom = from < fineFrom ? from : 0;
            run(SCAN, root, st, in, limit);
            breaker.decide(limit, fresh);
        }
    }

    /**
     * 直前の {@link #scan} と同じ条件で列 1 本を組み、根の行と子の断片を {@code (dx, dy)} だけ動かして {@code kids}・{@code lines} へ足す。
     * {@code extent} は列の高さ（次の列へ続く箱の断片はその下端まで伸びる。CSS Fragmentation 3 §4.4）、{@code col} は器の番号。次の列の再開の
     * 入力を返す（中身が終われば null）。
     */
    BreakTokens build(LayoutFragment root, Style st, BreakTokens in, float limit, float extent, PlacedFlow kids,
                      List<LineFragment> lines, float dx, float dy, int col) {
        this.extent = extent;
        this.rootKids = kids;
        this.rootLines = lines;
        this.rootDx = dx;
        this.rootDy = dy;
        this.column = col;
        readExtent = readOof = false;
        out = new BreakTokens();
        run(BUILD, root, st, in, limit);
        BreakTokens o = out;
        out = null;
        rootKids = null;
        return o.isEmpty() ? null : o;
    }

    /** 直前の {@link #build} でスパナーまで組み終えたか（列の並びの終わり）。 */
    boolean rowEnded() {
        return spanner != null && !Float.isFinite(breaker.line);
    }

    private void run(int m, LayoutFragment r, Style st, BreakTokens tokens, float lim) {
        mode = m;
        root = r;
        in = tokens;
        limit = lim;
        atomNo = 0;
        firstOnly = halt = false;
        spanner = null;
        touched = false;
        pending.reset();
        shift = 0;
        rt = 0;
        boxX = 0;
        isolated = 0;
        inColumnFlex = false;
        if (m != BUILD) breaker.reset(m == MEASURE); // 組むときは直前に数えて決めた区切りを読む
        inside(r, 0, tokens != null ? tokens.of(r) : null, st);
    }

    // ==========================================
    // 歩く
    // ==========================================

    /** 子 {@code c}（始まっていなければ列の座標の上端 {@code top}、前の列から続けば印 {@code t}）。組むとき、この列の断片（無ければ null）。 */
    private LayoutFragment child(LayoutFragment c, float top, BlockBreakToken t, Style parent) {
        bottomOut = Float.NaN;
        endsOut = true;
        if (t == null && c.box != null && c.space.inColumns() && Columns.spanner(c.box)) {
            if (spanner == null) {
                spanner = c;
                spannerTop = top;
            }
            pending.clear(); // スパナーそのものが区切り
            reachOut = pieceTop = top;
            endsOut = false;
            return null;
        }
        boolean blockChild = c.box != null && c.box.kind.blockLevel() && !FloatSpace.isFloat(c.box) && !c.box.outOfFlowPositioned();
        Style st = c.box != null ? c.box.style : parent;
        if (t == null) {
            touched = true;
            pending.item = pending.rowItems;
            if (blockChild && st.rare != null) pending.control(st.rare.breakBefore);
        }
        boolean avoidHere = c.box != null && pending.avoidFrom == -1 && BreakRules.avoidsInside(st);
        if (avoidHere) pending.avoidFrom = t != null ? PendingBreaks.ALL : atomNo;
        LayoutFragment r;
        // 列をまたぐ float を持つ箱は器つきで組み直した断片を歩く（BX-309 ⑨。続きの列は印が持つ断片）
        LayoutFragment w = t != null ? (t.as() != null ? t.as() : c) : mode == MEASURE ? c : FloatPush.relaid(c, top, limit, fresh, atomNo == 0 && top <= EPS, s);
        if (w != c) {
            r = inside(w, top, t, st);
            BlockBreakToken nt = mode == BUILD ? out.remove(w) : null;
            if (nt != null) out.put(c, nt.walking(w));
        } else if (t != null && t.rows() != null) r = nest(c, top, t);
        else if (BreakRules.splittable(c, s)) r = t == null && !avoidHere && (mode == MEASURE || atomNo < fineFrom) ? whole(c, top, st) : inside(c, top, t, st);
        else if (t == null && BreakRules.nestable(c, s)) r = nest(c, top, null);
        else r = mono(c, top, t);
        if (avoidHere) pending.avoidFrom = -1;
        if (!halt && spanner == null && blockChild && st.rare != null) pending.control(st.rare.breakAfter);
        return r;
    }

    /**
     * 列の下端より上で終わる、行だけを持つ箱 {@code c}（上端 {@code top}）を、中を歩かずに 1 つの原子に数える（列 1 本の費用を列の箱の数に比例させる。
     * 決定 Y）。中の区切りの規則は区切りが箱の中か前に来たときだけ効くので、そのときは行ごとに数え直す（{@link #scan}）。当たらなければ {@link #inside}。
     */
    private LayoutFragment whole(LayoutFragment c, float top, Style st) {
        float b = FlowWalk.wholeBottom(c, top, s);
        if (!(b <= limit - EPS) || (mode == MEASURE && pending.avoidFrom != -1)) return inside(c, top, null, st);
        int a = atom(top, b, mode == MEASURE ? ColumnBreaker.CUT : ColumnBreaker.WHOLE); // 測るときは分けない最も高い原子を行と辺から数える
        if (mode == MEASURE) breaker.noteTall(FlowWalk.tallest(c, s));
        reachOut = b;
        bottomOut = top + c.height;
        pieceTop = top;
        if (halt || mode != BUILD) return null;
        endsOut = held(a);
        return endsOut ? c : null;
    }

    /** 中身を分ける箱 {@code f}（表の中の原子の上限 {@link ColumnBreaker#capNext} と続く箱の始まり {@link #rt} は、箱を出るときに戻す）。 */
    private LayoutFragment inside(LayoutFragment f, float top, BlockBreakToken t, Style st) {
        float cap = breaker.capNext, rt0 = rt;
        try {
            return walk(f, top, t, st);
        } finally {
            breaker.capNext = cap;
            rt = rt0;
        }
    }

    private LayoutFragment walk(LayoutFragment f, float top, BlockBreakToken t, Style st) {
        boolean resumed = t != null, build = mode == BUILD, isRoot = f == root;
        // 表の見出しと脚注の繰り返し（BX-309 ⑨）: 前の列から続く表は頭に見出しを置いて中身を下げ、表の中の原子は脚注の分だけ上で区切る
        TableRepeat rep = mode == MEASURE || isRoot ? null : TableRepeat.of(f, fresh, s);
        float headSpan = resumed && rep != null && rep.head() != null && rep.rowsBelow(t.consumed(), f.insetTop) ? rep.headSpan() : 0;
        float cap0 = breaker.capNext, capIn = rep != null && rep.foot() != null ? Math.min(cap0, limit - rep.footSpan()) : cap0;
        float rt0 = rt, sh0 = shift, origin = resumed ? rt0 - t.consumed() + headSpan : top; // origin: 全体の断片の上端にあたる列の座標
        float base = origin + f.insetTop;
        // cutOff: 列の下端より下で中身の歩きを止めた（中身の下の余りと下の辺は、まだ列の下にある）
        boolean all = true, any = false, carriesAny = false, changed = false, stopHere = false, cutOff = false;
        float lastBottom = Float.NEGATIVE_INFINITY;
        int edgeTop = -1;
        if (!resumed && f.insetTop > 0) {
            int a = atom(origin, base, 0);
            if (halt) return null;
            edgeTop = a;
            pending.glueNext();
            if (build) {
                if (held(a)) {
                    any = true;
                    lastBottom = base;
                } else {
                    all = false;
                }
            }
        }
        PlacedFlow kids = null;
        if (headSpan > 0) { // 繰り返す見出し（分けない。後ろの中身とは区切らない）
            int a = atom(rt0, rt0 + headSpan, 0);
            if (halt) return null;
            pending.glueNext();
            rt = rt0 + headSpan; // 中の続く箱は見出しの下から
            if (build) {
                if (held(a)) {
                    kids = new PlacedFlow(4);
                    kids.add(rep.head(), rep.headX(), rt0);
                    any = true;
                    lastBottom = rt;
                } else {
                    all = false;
                }
            }
        }
        breaker.capNext = capIn;
        float reach = base;
        float gap = BreakRules.leadingGap(f, s);
        if (gap > 0) { // flex・grid の最初の項目の上の空きは器の下端で切ってよい
            int a = cutAtom(base, base + gap);
            if (halt) return null;
            if (build && a >= 0) {
                if (held(a)) {
                    any = true;
                    boolean c = breaker.carries(a, limit);
                    carriesAny |= c;
                    lastBottom = Math.max(lastBottom, c ? breaker.line : base + gap);
                } else {
                    all = false;
                }
            }
            reach = base + gap;
        }
        int firstContent = atomNo;
        int lineFrom = -1, lineTo = -1;
        if (f.lines != null) {
            int ln = f.lines.length;
            // 行の間の区切りは先頭の orphans 行と末尾の widows 行を残す（CSS Fragmentation 3 §3.3。段組の容器自身の行には掛けない）
            int orphans = isRoot ? 1 : Math.max(1, Style.integer(st.inherited.orphans, 1)), widows = isRoot ? 1 : Math.max(1, Style.integer(st.inherited.widows, 1));
            for (int k = 0; k < ln; k++) {
                LineFragment l = f.lines[k];
                float lt = base + l.y(), lb = lt + l.height();
                if (resumed && lt < rt - EPS) { // 前の列が持った行
                    reach = Math.max(reach, lb);
                    continue;
                }
                boolean beyond = beyond(lt);
                if (k > 0 && (k < orphans || ln - k < widows)) pending.avoidNext();
                int a = atom(lt, lb, 0);
                if (halt) return null;
                if (beyond) { // 列の下端より下の最初の行（区切りの位置を決めるためだけに足す）
                    all = false;
                    cutOff = true;
                    break;
                }
                reach = Math.max(reach, lb);
                if (build) {
                    if (held(a)) {
                        if (lineFrom < 0) lineFrom = k;
                        lineTo = k + 1;
                        any = true;
                        lastBottom = Math.max(lastBottom, lb);
                    } else {
                        all = false;
                    }
                }
            }
        }
        int firstOpen = Integer.MAX_VALUE, total = 0, walk0 = resumed ? t.from() : 0; // walk0: 子の流れを歩き始める番号（前置きは終わっている）
        boolean iso = BreakRules.isolates(f), flexItem = inColumnFlex, rowItem = pending.rowItems;
        if (iso) isolated++;
        inColumnFlex = BreakRules.columnFlex(f, s);
        pending.rowItems = BreakRules.rowItems(f, s);
        float x0 = boxX;
        if (f.flow != null) {
            ChunkedFlow fl = f.flow;
            int idx = walk0, start = resumed ? t.child() : 0;
            if (walk0 > 0) reach = Math.max(reach, base + t.fromReach());
            float sentinel = Float.POSITIVE_INFINITY;
            long at = FlowWalk.locate(fl, walk0);
            outer:
            for (int k = (int) (at >>> 32); k < fl.chunks.length; k++) {
                FlowChunk ch = fl.chunks[k];
                for (int i = k == (int) (at >>> 32) ? (int) at : 0; i < ch.frags.length; i++, idx++) {
                    LayoutFragment c = ch.frags[i];
                    float cy = fl.y(k, i);
                    BlockBreakToken ct = in != null && (!resumed || idx <= t.markedTo()) ? in.of(c) : null; // 印の最も後ろより後ろの子は引かない
                    float ctop = base + cy + (shift - sh0);
                    // 前の列で終わった子: 再開の番号より前で印の無い子と、まだ始まっていない子より後ろで先に終わった子（印 DONE）
                    if (ct == BlockBreakToken.DONE || (ct == null && resumed && idx < start)) {
                        if (ct != null && build && firstOpen < idx) out.put(c, ct);
                        reach = Math.max(reach, ctop + c.height);
                        continue;
                    }
                    if (ct == null && beyond(ctop)) { // 列の下端より下で始まる子: 下りない（最も上の 1 つの最初の原子だけを足す）
                        all = false;
                        cutOff = true;
                        if (ctop < sentinel - EPS) {
                            sentinel = ctop;
                            firstOnly = true;
                            child(c, ctop, null, st);
                            firstOnly = false;
                            halt = false;
                            if (spanner == null) {
                                firstOpen = Math.min(firstOpen, idx);
                                // 後ろの子が全てこれより下で始まり印も持たなければ、歩きを止める（列 1 本の費用を列の中身に比例させる）
                                if ((resumed ? t.markedTo() <= idx : in == null || in.isEmpty()) && FlowWalk.restBelow(fl, k, i, sentinel - base - (shift - sh0))) {
                                    idx++;
                                    break outer;
                                }
                                continue;
                            }
                            // 原子より先にスパナーに当たった（列の並びの終わり）: 印を作るため、下りて歩き直す（原子は足さない）
                            spanner = null;
                        } else {
                            firstOpen = Math.min(firstOpen, idx);
                            continue;
                        }
                        LayoutFragment cp = child(c, ctop, null, st);
                        if (build && cp != null) {
                            if (isRoot) rootKids.add(cp, rootDx + ch.x[i], rootDy + pieceTop);
                            else {
                                if (kids == null) kids = new PlacedFlow(4);
                                kids.add(cp, ch.x[i], pieceTop);
                            }
                            any = true;
                        }
                        if (spanner != null) {
                            stopHere = true;
                            firstOpen = Math.min(firstOpen, c == spanner && rowEnded() ? idx + 1 : idx);
                            break outer;
                        }
                        continue;
                    }
                    boxX = x0 + f.insetLeft + ch.x[i];
                    if (rep != null && c == rep.foot()) breaker.capNext = cap0; // 表の終わりの脚注そのものは列の下端まで
                    LayoutFragment cp = child(c, ctop, ct, st);
                    breaker.capNext = capIn;
                    if (rep != null && c == rep.head() && headSpan == 0) pending.glueNext(); // 繰り返す見出しの直後は区切っても進まない
                    boxX = x0;
                    if (halt) return null;
                    reach = Math.max(reach, reachOut);
                    // 前の列から続く箱・指定した高さの箱・入れ子の段組の行が、全体の断片から見た下端と違う位置で終われば、後ろの兄弟をその差だけ
                    // ずらす（ブロックの流れは前の兄弟の下から続く。float は流れを押さない）
                    if (!Float.isNaN(bottomOut) && !(c.box != null && FloatSpace.isFloat(c.box))) shift += bottomOut - (ctop + c.height);
                    if (build) {
                        if (cp != null) {
                            if (isRoot) {
                                rootKids.add(cp, rootDx + ch.x[i], rootDy + pieceTop);
                            } else {
                                if (kids == null) kids = new PlacedFlow(4);
                                kids.add(cp, ch.x[i], pieceTop);
                            }
                            any = true;
                            lastBottom = Math.max(lastBottom, pieceTop + cp.height);
                            if (cp != c) changed = true;
                        } else {
                            changed = true;
                        }
                        // 何も置かずに終わる子（前の列から続いて残りの無い箱）もある: 終わったかは置いた断片ではなく endsOut で見る
                        if (!endsOut) all = false;
                        else if (firstOpen < idx) out.put(c, BlockBreakToken.DONE); // まだ始まっていない兄弟より後ろで終わった
                        // 再開の番号は、まだ始まっていない最初の子（続く子は印で、終わった子はそれより前の番号で分かる）。スパナーそのものは次の並びの前で終わる
                        if (!endsOut && cp == null && out.of(c) == null && !(ct == null && c == spanner)) firstOpen = Math.min(firstOpen, idx);
                    }
                    if (spanner != null) { // 列の並びを終えるスパナー（この子か、その子孫）
                        stopHere = true;
                        all = false;
                        firstOpen = Math.min(firstOpen, cp == null && ct == null && c == spanner && rowEnded() ? idx + 1 : idx);
                        break outer;
                    }
                }
            }
            total = idx;
        }
        if (iso) isolated--;
        inColumnFlex = flexItem;
        pending.leaveRow(rowItem);
        if (mode == MEASURE && candidates != null && f.oof != null && !iso && isolated == 0) {
            for (PlacedFragment p : f.oof) candidates.candidate(p, origin + p.y());
        }
        if (mode == SCAN && atomNo > firstContent) {
            // 最初の子の前の区切りは箱の前へ伝わる（CSS Fragmentation 3 §3.1）。layout containment の箱の外へは伝わらない（CSS Containment 2）
            if (BreakRules.containsLayout(f)) breaker.dropBefore(firstContent);
            else if (edgeTop >= 0) breaker.liftBefore(firstContent, edgeTop);
        }
        // 指定した高さか max-height で高さが決まる箱（断片の高さの和がその高さ。送った中身で伸びない。WPT css-break block-max-height-001）
        // 主軸の縦の flex の項目の高さは flex で決まる（指定した高さの箱でない。WPT single-line-column-flex-fragmentation-050）
        boolean fixed = (!flexItem && BreakRules.specifiedHeight(f, s)) || BreakRules.maxHeight(f, s);
        float own = BreakRules.ownHeight(f, fixed ? BreakRules.spanHeight(f) : 0, s);
        // 箱の下端（列の座標）: 前の列から続く指定した高さの箱は、指定した高さから前の断片の高さの和を引いた分で終わる（consumedBlockSize。
        // 断片の高さはスパナーを数えないので、引く元もスパナーを足さない箱の高さ）
        float boxBottom = fixed ? (resumed ? Math.max(0, f.height - t.used()) : origin + own) : origin + own + (shift - sh0);
        float edge = BreakRules.bottomEdge(f, s);
        if (spanner == null && !cutOff) {
            boolean content = atomNo > firstContent;
            boolean contained = BreakRules.containsLayout(f);
            float contentBottom = boxBottom - edge;
            if (f.box != null && contentBottom - reach > EPS) { // 中身の下の余り（指定した高さ・min-height・相殺しない最後の余白）は器の下端で切ってよい
                boolean[] after = pending.take(content && contained);
                int a = cutAtom(reach, contentBottom);
                pending.restore(after);
                if (halt) return null;
                if (build && a >= 0) {
                    if (held(a)) {
                        any = true;
                        boolean c = breaker.carries(a, limit);
                        carriesAny |= c;
                        lastBottom = Math.max(lastBottom, c ? breaker.line : contentBottom);
                    } else {
                        all = false;
                    }
                }
                reach = contentBottom;
            }
            if (edge > 0) { // 最後の子の後ろの区切りは、下の辺の原子の後ろへ伝わる（contained なら捨てる）
                boolean[] after = pending.take(content && contained);
                pending.glueNext();
                int a = reach + edge < rt - EPS ? -1 : atom(reach, reach + edge, 0);
                pending.restore(after);
                if (halt) return null;
                if (build && a >= 0) {
                    if (held(a)) {
                        any = true;
                        lastBottom = Math.max(lastBottom, reach + edge);
                    } else {
                        all = false;
                    }
                }
                reach += edge;
            } else if (content && contained) {
                pending.take(true);
            }
        }
        reachOut = reach;
        // 前の断片で指定した高さを使い切った箱は、はみ出す中身だけで続く（後ろの兄弟の位置は前の列の区切りで決まっていて、ずらさない）
        bottomOut = fixed && resumed && f.height - t.used() <= EPS ? Float.NaN : boxBottom;
        pieceTop = resumed ? rt0 : origin;
        if (!build) return null;
        boolean rowEnd = stopHere && rowEnded();
        boolean ends = all && !carriesAny && !stopHere;
        endsOut = ends;
        if (!ends && (any || resumed || stopHere || isRoot)) { // 何も置かずに始まってもいない箱は、まだ始まっていない（印を作らない）
            float cons = rowEnd ? spannerTop + spanner.height - origin - (shift - sh0) : breaker.line - origin - (shift - sh0);
            int first = firstOpen == Integer.MAX_VALUE ? total : firstOpen;
            out.put(f, FlowWalk.token(cons, resumed ? t.used() : 0, first, rowEnd, f.flow, walk0, total + 1, t, out)); // スパナーで止めた子も数える
        }
        if (isRoot) {
            if (lineFrom >= 0) {
                for (int k = lineFrom; k < lineTo; k++) {
                    LineFragment l = f.lines[k];
                    rootLines.add(l.at(l.x() + rootDx, rootDy + base + l.y()));
                }
            }
            return null;
        }
        if (!any) return null;
        readOof |= f.oof != null;
        if (!resumed && ends && !changed) {
            PlacedFragment[] own2 = OofSplit.keep(oofs, isolated == 0, f, origin, boxX, column, extent);
            return own2 == f.oof ? f : f.withPlaced(f.space.withBreakToken(WHOLE), f.flow, own2);
        }
        float o = resumed ? rt0 : origin;
        float inset = resumed ? 0 : f.insetTop;
        float h;
        if (ends) {
            h = boxBottom - o;
        } else if (!stopHere) { // 並びの後ろの列へ続く: 列の下端まで伸びる（区切った箱は器の残りを埋める。CSS Fragmentation 3 §4.4）
            readExtent = true;
            float ext = Math.min(extent, cap0); // 繰り返す脚注の上まで（表の中の箱）
            float pushed = fixed ? 0 : Math.max(0, ext - breaker.line);
            h = Math.min(Math.max(lastBottom, ext), boxBottom + pushed) - o;
        } else {
            h = Math.min(lastBottom, boxBottom) - o;
        }
        if (!ends && !stopHere && rep != null && rep.foot() != null && any && rep.rowsBelow(breaker.line - origin - (shift - sh0), f.insetTop)) {
            // 次の列へ行が続く表: 中身の後ろに脚注を繰り返す
            if (kids == null) kids = new PlacedFlow(4);
            kids.add(rep.foot(), rep.footX(), lastBottom + rep.footGap());
            h = Math.max(h, lastBottom + rep.footSpan() - o);
        }
        h = Math.max(0, h);
        if (!ends) {
            BlockBreakToken nt = out.of(f);
            out.put(f, nt.withUsed(nt.used() + h));
        }
        // 流れの外の子（この箱が包含ブロックとして置いた箱）・外側の ::marker・legend は、上端の入る列の断片が持つ
        float upper = ends ? Float.POSITIVE_INFINITY : stopHere ? o + h : Math.max(breaker.line, o + h);
        PlacedFragment[] oof = OofSplit.placedIn(oofs, isolated == 0, f, origin, resumed ? o : Float.NEGATIVE_INFINITY, upper, o, boxX, column, extent);
        return FragmentPiece.box(f, origin, o, inset, h, lineFrom, lineTo, kids, resumed, ends, oof);
    }

    /** 箱の全体を持つ断片の印（列をまたぐ流れの外の子孫を外して組み直した。切り口は無い）。 */
    private static final BreakToken WHOLE = new BreakToken(false, false);

    /** 分けない箱 {@code c}（中身の無い箱は高さで切る。前の列から続くのは高さで切った箱だけ）。 */
    private LayoutFragment mono(LayoutFragment c, float top, BlockBreakToken t) {
        boolean cut = BreakRules.breakable(c, s), resumed = t != null;
        float origin = resumed ? rt - t.consumed() : top, bt = origin + c.height;
        // 前の列から続くのは再開した箱だけ（負の余白で列の上端より上から始まる箱は、この列で始まる。WPT single-line-row-flex-fragmentation-025）
        int a = cut ? (resumed ? cutAtom(origin, bt) : atom(origin, bt, ColumnBreaker.CUT)) : atom(origin, bt, 0);
        reachOut = bt;
        bottomOut = bt;
        pieceTop = origin;
        if (mode == MEASURE && candidates != null && c.oof != null && c.box != null && isolated == 0 && !BreakRules.isolates(c)
                && BreakRules.fragmentable(c, s)) {
            for (PlacedFragment p : c.oof) candidates.candidate(p, origin + p.y());
        }
        if (halt || mode != BUILD) return null;
        if (a < 0 || !held(a)) {
            endsOut = false;
            if (resumed) out.put(c, t);
            return null;
        }
        boolean carries = breaker.carries(a, limit);
        boolean placed = c.oof != null && c.box != null && BreakRules.fragmentable(c, s); // 中身の無い、流れの外の子を置いた箱
        readOof |= placed;
        if (!cut || (!resumed && !carries)) {
            PlacedFragment[] own = placed ? OofSplit.keep(oofs, isolated == 0, c, origin, boxX, column, extent) : c.oof;
            return own == c.oof ? c : c.withPlaced(c.space.withBreakToken(WHOLE), c.flow, own);
        }
        float t0 = resumed ? rt : origin, b = carries ? breaker.line : bt;
        pieceTop = t0;
        endsOut = !carries;
        if (carries) out.put(c, BlockBreakToken.column(b - origin, (resumed ? t.used() : 0) + (b - t0), 0));
        PlacedFragment[] oof = placed ? OofSplit.placedIn(oofs, isolated == 0, c, origin, resumed ? t0 : Float.NEGATIVE_INFINITY,
                carries ? b : Float.POSITIVE_INFINITY, t0, boxX, column, extent) : null;
        return FragmentPiece.leaf(c, t0, b, resumed, carries, oof);
    }

    /**
     * 入れ子の段組 {@code c}（BX-309 ①）: 列に丸ごと収まらなければ、今の列の残りと列の高さを器にして行に分けさせ（{@link NestedRows}）、行を 1 つずつ
     * 列に置く。後ろの中身は行の下から続く。
     */
    private LayoutFragment nest(LayoutFragment c, float top, BlockBreakToken t) {
        if (t != null) {
            NestedRows r = t.rows();
            int j = t.row(), last = r.count() - 1;
            float h = r.height(j);
            int a = atom(rt, rt + h, ColumnBreaker.FITS | (j < last ? ColumnBreaker.HARD_AFTER : 0));
            reachOut = bottomOut = rt + h;
            pieceTop = rt;
            if (halt || mode != BUILD) return null;
            if (!held(a)) {
                endsOut = false;
                out.put(c, t);
                return null;
            }
            endsOut = j == last;
            if (j < last) out.put(c, BlockBreakToken.rows(c.height, t.used() + h, r, j + 1));
            return r.fragment(j);
        }
        // 中身の届く下端は箱の高さ以上（箱の高さで収まらなければ、部分木を歩いて中身の下端を求めない）
        boolean fits = top + c.height <= limit + EPS && top + BreakRules.reach(c) <= limit + EPS;
        NestedRows r = null;
        if (mode != MEASURE && (!fits || (definite && NestedRows.fillsAuto(c, s)))) {
            r = NestedRows.choose(c, top, limit, atomNo == 0 && top <= EPS, fits, nestMemo.computeIfAbsent(c, k -> new ArrayList<>(2)), s);
        }
        int last = r == null ? 0 : r.count() - 1;
        float h0 = r == null ? c.height : r.height(0);
        boolean full = r != null && last == 0 && h0 > c.height + EPS; // 器を受けて次の列へ進み、器の残りを使い切った行
        // 測るときは行に分けられる箱として数える（分けない最も高い原子に数えない。釣り合わせの最初の高さ）
        int flags = r == null ? (mode == MEASURE ? ColumnBreaker.CUT : 0) : ColumnBreaker.FITS | (last > 0 || full ? ColumnBreaker.HARD_AFTER : 0);
        int a = atom(top, top + h0, flags);
        if (mode == SCAN && last > 0) breaker.noteNested(r.shortage()); // 釣り合わせは行の数が変わり得る高さまで上げる
        reachOut = bottomOut = top + h0;
        pieceTop = top;
        if (halt || mode != BUILD) return null;
        if (!held(a)) {
            endsOut = false;
            return null;
        }
        endsOut = last == 0;
        if (last > 0) out.put(c, BlockBreakToken.rows(c.height, h0, r, 1));
        return r == null ? c : r.fragment(0);
    }

    // ==========================================
    // 原子と区切りの印
    // ==========================================

    /** 上端 {@code t} が列の下端より下か（列に何かを置いた後だけ。列の先頭の原子は列より下で始まっても置く）。 */
    private boolean beyond(float t) {
        return mode != MEASURE && atomNo > 0 && t > limit + EPS;
    }

    /** 組んだ列が原子 {@code a} を持つか。 */
    private boolean held(int a) {
        return a >= 0 && a < breaker.n && breaker.held[a];
    }

    /** 原子を足して番号を返す（数えるだけのときは -1）。区切りの保留を印にして消す。 */
    private int atom(float t, float b, int extra) {
        int f = pending.flags(extra, atomNo);
        touched = true;
        int idx = -1;
        if (mode == MEASURE) {
            breaker.add(t, b, f);
        } else {
            if (mode == SCAN) breaker.add(t, b, f);
            idx = atomNo++;
        }
        if (firstOnly) halt = true;
        return idx;
    }

    /** 高さで切ってよい原子。列の上端より上で始まれば、前の列から続く原子（下端が列の上端より上なら終わっていて足さず -1）。 */
    private int cutAtom(float t, float b) {
        if (t < rt - EPS) {
            if (b <= rt + EPS) return -1;
            return atom(rt, b, ColumnBreaker.CUT | ColumnBreaker.CARRIED);
        }
        return atom(t, b, ColumnBreaker.CUT);
    }
}
