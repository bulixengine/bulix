package com.nishiyu.enderframelib.core.layout.fragment;

import java.util.Arrays;
import java.util.List;

/**
 * 段組の容器の中身を、列の並び（行）ごとに上から置く（{@link Multicol}。M3c・M8-7）。断片化の器（{@link Fragmentainer}。外側の段組の列の中の
 * 入れ子の段組。M8-7 ①）を受けなければ、1 つの列の並び（スパナーの間）は 1 行で、列の数を超えた分ははみ出す列になる（M3c の形のまま）。
 *
 * <p>器を受けると、行の高さは器の残りまでに限る（CSS Multicol 1 §8.1・CSS Fragmentation 3）。</p>
 * <ul>
 *   <li>残りの中身が列の数に、器の残りの高さで収まる行が最後の行で、そこだけを釣り合わせる（{@code column-fill: auto} は順に埋める。§7）。</li>
 *   <li>収まらなければ、列の数だけを器の残りの高さで順に埋めた行にし（行は器の残り全体を使う）、次の器から続ける。</li>
 *   <li>器の先頭でない行では、器より高くて収まらない分けない中身を、その列から後ろごと次の器へ送る（WPT multicol-nested-013）。器の先頭なら
 *       はみ出させる（送ると無限に送り続ける）。分けないスパナーも同じ。</li>
 *   <li>スパナーの前の列の並びは {@code column-fill: auto} でも釣り合わせる（WPT multicol-nested-017）。{@code column-fill: auto} で次の列へ
 *       進んだ最後の行は器の残りを使い切る（WPT multicol-nested-020）。</li>
 *   <li>分けられるスパナーは器の切れ目で分け、箱が終わった後ろのはみ出す中身は後ろの器を開くときに置く（{@link #spanner}。M8-7 ⑤）。</li>
 *   <li>確定した高さ・{@code min-height} の中身の下の余りも、器の切れ目で次の器へ続く（{@link ColumnNest} が箱の高さから切れ目を足す。WPT
 *       multicol-breaking-000）。</li>
 * </ul>
 * <p>器の切れ目の位置（{@link #breaks}）を段組の容器の出力に持ち、外側の詰めが行ごとの断片に分ける（{@link ColumnNest}）。</p>
 */
final class ColumnRows {
    /**
     * 1 行の列を置く（{@code p} の列 {@code [0, cols)} を、内容ボックスの上端から {@code top} の位置に）。{@code extent} は列の高さ（断片化の器の
     * 寸法。次の列へ続く箱の断片はその下端まで伸びる。CSS Fragmentation 3 §4.4）。
     */
    interface Placer {
        void place(ColumnPacking p, int cols, float top, float extent);
    }

    private final ColumnAtoms atoms;
    private final Multicol.Columns c;
    private final Fragmentainer fr;
    private final boolean fillAuto, rtl;
    private final float limitH, ruleW, insetL, insetT;
    private final List<float[]> rules;
    private final ColumnSlicer.Placed out;
    /** 列をまたぐ流れの外の箱（釣り合わせる段組の最後の列の並びの高さに数える。無ければ null。{@link ColumnOof#raise}。M8-7 ⑥）。 */
    ColumnOof oofs;
    /** 置いた高さ（内容ボックスの上端から）。 */
    float cursor;
    /** 今の器の残り（{@link #cursor} から。器を受けなければ無限）と、今の器にまだ何も置いていないか。 */
    private float room;
    private boolean atStart;
    private float[] breaks = new float[4];
    private int nb, rowCount;
    /** 後ろの器に置く断片（{@link #pend}）。 */
    private LayoutFragment[] pendF = new LayoutFragment[0];
    private float[] pendX = new float[0], pendY = new float[0];
    private int[] pendSeg = new int[0];
    private int nPend;

    ColumnRows(ColumnAtoms atoms, Multicol.Columns c, Fragmentainer fr, boolean fillAuto, boolean rtl, float limitH, float ruleW,
               float insetL, float insetT, List<float[]> rules, ColumnSlicer.Placed out) {
        this.atoms = atoms;
        this.c = c;
        this.fr = fr;
        this.fillAuto = fillAuto;
        this.rtl = rtl;
        this.limitH = limitH;
        this.ruleW = ruleW;
        this.insetL = insetL;
        this.insetT = insetT;
        this.rules = rules;
        this.out = out;
        this.room = fr == null ? Float.POSITIVE_INFINITY : fr.first() - insetT;
        this.atStart = fr != null && fr.atStart() && insetT <= ColumnPacking.EPS;
    }

    /**
     * 原子 {@code [from, to)}（組んだ中身の座標で {@code start} から）を行に置く。{@code lastGroup} は最後の列の並び（確定した高さの残りを列の
     * 高さにする）、{@code afterSpanner} はスパナーの後ろの並び（列の間の線を内容ボックスの下端まで引く）。
     */
    void group(int from, int to, float start, boolean lastGroup, boolean afterSpanner, Placer placer) {
        int rf = from;
        float rs = start;
        ColumnPacking.Resume resume = null;
        while (true) {
            if (fr != null && room <= ColumnPacking.EPS) nextFragmentainer();
            float rowLimit = lastGroup && !Float.isNaN(limitH) ? Math.max(0, limitH - cursor) : Float.NaN;
            ColumnPacking p;
            int cols;
            float rowH, extent;
            boolean last;
            if (fr == null) {
                float limit = ColumnPacking.limit(atoms, rf, to, rs, c.count(), rowLimit, fillAuto, null);
                // 釣り合わせる最後の並びは、そこから始まる流れの外の箱も列の数に収まる高さまで釣り合わせる（段組の容器の高さが上限）
                boolean balance = Float.isNaN(rowLimit) || !fillAuto;
                float raised = oofs != null && lastGroup && balance ? oofs.raise(atoms, rf, to, rs, c.count(), limit) : limit;
                if (!Float.isNaN(rowLimit)) raised = Math.max(limit, Math.min(raised, rowLimit));
                p = ColumnPacking.of(atoms, rf, to, rs, raised, raised, null, Integer.MAX_VALUE, fillAuto && !Float.isNaN(rowLimit));
                cols = p.used();
                rowH = raised > limit ? Math.max(p.height(), raised) : p.height();
                extent = extent(raised, rowLimit, rowH);
                last = true;
            } else {
                ColumnPacking seq = ColumnPacking.of(atoms, rf, to, rs, room, fr.next(), resume, c.count() + 1, true); // 列の数を超えたら止める
                last = (seq.used() <= c.count() && (atStart || seq.height() <= room + ColumnPacking.EPS)) || ++rowCount >= ColumnNest.MAX_ROWS;
                if (last) {
                    float cap = Float.isNaN(rowLimit) ? room : Math.min(rowLimit, room);
                    float limit = ColumnPacking.limit(atoms, rf, to, rs, c.count(), cap, fillAuto && lastGroup, resume);
                    p = ColumnPacking.of(atoms, rf, to, rs, limit, limit, resume, Integer.MAX_VALUE, fillAuto && lastGroup);
                    cols = p.used();
                    rowH = p.height();
                    // column-fill: auto で次の列へ進んだ行は、器の残り（列の高さ）を使い切る（区切った列は器を埋める。中身が最初の列に収まれば
                    // その高さ。WPT multicol-nested-020・-027）
                    if (fillAuto && lastGroup && cols > 1) rowH = Math.max(rowH, limit);
                    extent = lastGroup ? extent(limit, cap, rowH) : rowH;
                } else {
                    // 列の数だけを器の残りで順に埋める。器の先頭でなければ、器の残りより高い列から後ろは次の器へ送る
                    p = seq;
                    cols = Math.min(c.count(), seq.used());
                    if (!atStart) {
                        int k = 0;
                        while (k < cols && seq.columnHeight(k) <= room + ColumnPacking.EPS) k++;
                        cols = k;
                    }
                    rowH = Math.max(0, room);
                    extent = rowH;
                }
            }
            placer.place(p, cols, cursor, extent);
            float ruleH = rowH;
            if (last && lastGroup && !Float.isNaN(limitH)) ruleH = Math.max(rowH, limitH - cursor);
            if (fr != null) ruleH = Math.min(ruleH, Math.max(rowH, room));
            addRules(cols, cursor, ruleH);
            advance(rowH);
            if (last) return;
            rf = p.first(cols);
            rs = p.cut(cols);
            resume = p.resume(cols);
        }
    }

    /**
     * 列の高さ: {@code column-fill: auto} で高さが確定していればその高さ（{@code limit}。列の最初に置いた高い中身がはみ出しても列は伸びない）、
     * 釣り合わせたなら一番高い列の中身の高さ {@code rowH}（釣り合わせた高さ。二分探索の上限の端数を持ち込まない）。
     */
    private float extent(float limit, float cap, float rowH) {
        return fillAuto && !Float.isNaN(cap) ? limit : rowH;
    }

    /**
     * スパナー {@code full}（全幅に組んだ断片。上下の余白は持たない）を、置いた中身の下から {@code gap}（前の中身との余白）の位置に、横 {@code x}
     * に置き、最初の断片の上端を返す。
     *
     * <p>断片化の器を受けていれば、器の残りに収まらない（はみ出す中身を含む）スパナーは器の切れ目で分ける（M8-7 ⑤。WPT spanner-fragmentation-*）。
     * {@code atoms} はスパナーの原子（{@link ColumnAtoms#collectWhole}。分けない箱なら null）で、器ごとに 1 列だけ詰めて
     * （{@link ColumnPacking}）切り出す（{@link ColumnSlicer#part}）。箱が器の下端まで届けば次の器へ続け、箱が終わった後ろの器へはみ出す中身は、
     * その器を開くときに置く（後ろの中身は箱の下から続く）。器の先頭でなく、最初の断片の分けない中身が器の残りに収まらなければ、丸ごと次の器へ
     * 送る。器の切れ目の余白は捨てる（負の余白は器の中に残す。WPT spanner-fragmentation-007）。</p>
     */
    float spanner(float gap, LayoutFragment full, float x, ColumnAtoms atoms, LayoutSession s) {
        if (fr != null && room - gap <= ColumnPacking.EPS) {
            advance(Math.max(0, room));
            nextFragmentainer();
            gap = 0;
        }
        float reach = atoms == null || atoms.n == 0 ? full.height : Math.max(full.height, atoms.bottom(0, atoms.n));
        if (fr == null || atoms == null || gap + reach <= room + ColumnPacking.EPS) {
            if (fr != null && !atStart && gap + full.height > room + ColumnPacking.EPS) { // 分けないスパナーは丸ごと次の器へ
                advance(Math.max(0, room));
                nextFragmentainer();
                gap = 0;
            }
            float y = cursor + gap;
            out.add(full, x, y);
            advance(gap + full.height);
            return y;
        }
        float first = cursor + gap, frTop = first, avail = room - gap, start = 0;
        int from = 0, ahead = 0;
        boolean open = true, pushed = false;
        for (int piece = 0; piece < ColumnNest.MAX_ROWS; piece++) {
            ColumnPacking p = ColumnPacking.of(atoms, from, atoms.n, start, avail, fr.next(), null, 1);
            if (piece == 0 && !pushed && !atStart && p.columnHeight(0) > avail + ColumnPacking.EPS) {
                advance(Math.max(0, room)); // 最初の断片の分けない中身が収まらない: 丸ごと次の器へ
                nextFragmentainer();
                first = frTop = cursor;
                avail = room;
                pushed = true;
                piece = -1;
                continue;
            }
            ColumnSlicer.Cut k = new ColumnSlicer.Cut(atoms, p, 0, avail);
            k.next = 0;
            LayoutFragment part = ColumnSlicer.part(full, 0, k, s);
            boolean more = p.used() > 1;
            float dy = part == null ? 0 : k.top - p.cut(0); // 器の上端（最初の断片はスパナーの上端）からの位置
            if (open) {
                if (part != null) out.add(part, x, frTop + dy);
                float bottom = frTop + (part == null ? 0 : dy + part.height);
                if (more && bottom >= frTop + avail - ColumnPacking.EPS) { // 箱が器の下端まで届く: 次の器へ続く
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
            from = p.first(1);
            start = p.cut(1);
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
     * （段組の容器の箱は中身で終わり、後ろの器の断片は高さ 0。{@link ColumnNest}）。
     */
    void finish() {
        if (fr == null) return;
        float y = cursor, r = room;
        while (nPend > 0 && nb < ColumnNest.MAX_ROWS) {
            y += Math.max(r, 0);
            addBreak(y);
            flush(y);
            r = fr.next();
        }
    }

    /** 置いた中身の下に {@code dy} を足す（最後の子の下の余白）。 */
    void advance(float dy) {
        cursor += dy;
        if (fr == null) return;
        room -= dy;
        if (dy > ColumnPacking.EPS) atStart = false;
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
        if (out != null) out.segment(y);
    }

    /**
     * 器の切れ目の位置（border-box の上端から。器を受けないか、切れ目が無ければ null）。箱の下端が最後の器を超える分（指定した高さ・min-height の
     * 余り・下の辺）の切れ目は、組み直す側（{@link ColumnNest}）が箱の高さから足す。
     */
    float[] breaks() {
        if (fr == null || nb == 0) return null;
        float[] outB = new float[nb];
        for (int i = 0; i < nb; i++) outB[i] = breaks[i] + insetT;
        return outB;
    }

    /** 中身のある {@code used} 列の間に線の矩形を足す（border-box 基準）。 */
    private void addRules(int used, float top, float height) {
        if (ruleW <= 0 || height <= 0) return;
        for (int k = 1; k < used; k++) {
            float center = c.x(rtl ? k : k - 1, rtl) + c.width() + c.gap() / 2; // 列 k-1 と列 k の間（rtl は列 k の右）
            rules.add(new float[]{insetL + center - ruleW / 2, insetT + top, ruleW, height});
        }
    }
}
