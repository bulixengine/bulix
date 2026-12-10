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
 *       はみ出させる（送ると無限に送り続ける）。スパナーも同じ。</li>
 *   <li>確定した高さの中身の下の余りも、器の切れ目で次の器へ続く（WPT multicol-breaking-000）。</li>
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
    /** 置いた高さ（内容ボックスの上端から）。 */
    float cursor;
    /** 今の器の残り（{@link #cursor} から。器を受けなければ無限）と、今の器にまだ何も置いていないか。 */
    private float room;
    private boolean atStart;
    private float[] breaks = new float[4];
    private int nb, rowCount;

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
                p = ColumnPacking.of(atoms, rf, to, rs, limit, null);
                cols = p.used();
                rowH = p.height();
                extent = extent(limit, rowLimit, rowH);
                last = true;
            } else {
                ColumnPacking seq = ColumnPacking.of(atoms, rf, to, rs, room, fr.next(), resume, c.count() + 1); // 列の数を超えたら止める
                last = (seq.used() <= c.count() && (atStart || seq.height() <= room + ColumnPacking.EPS)) || ++rowCount >= ColumnNest.MAX_ROWS;
                if (last) {
                    float cap = Float.isNaN(rowLimit) ? room : Math.min(rowLimit, room);
                    float limit = ColumnPacking.limit(atoms, rf, to, rs, c.count(), cap, fillAuto, resume);
                    p = ColumnPacking.of(atoms, rf, to, rs, limit, resume);
                    cols = p.used();
                    rowH = p.height();
                    extent = extent(limit, cap, rowH);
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
            if (last && lastGroup && !Float.isNaN(limitH) && (afterSpanner || fr != null)) ruleH = Math.max(rowH, limitH - cursor);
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
     * スパナー（高さ {@code h}）を、置いた中身の下から {@code gap}（前の中身との余白）の位置に置き、その上端を返す。器の先頭でなく器の残りに
     * 収まらなければ、次の器の上端に置く。
     */
    float spanner(float gap, float h) {
        if (fr != null && room <= ColumnPacking.EPS) nextFragmentainer();
        if (fr != null && !atStart && gap + h > room + ColumnPacking.EPS) {
            advance(Math.max(0, room));
            nextFragmentainer();
            gap = 0;
        }
        float y = cursor + gap;
        advance(gap + h);
        return y;
    }

    /** 置いた中身の下に {@code dy} を足す（最後の子の下の余白）。 */
    void advance(float dy) {
        cursor += dy;
        if (fr == null) return;
        room -= dy;
        if (dy > ColumnPacking.EPS) atStart = false;
    }

    private void nextFragmentainer() {
        if (nb == breaks.length) breaks = Arrays.copyOf(breaks, nb * 2);
        breaks[nb++] = cursor;
        if (out != null) out.segment(cursor);
        room = fr.next();
        atStart = true;
    }

    /**
     * 器の切れ目の位置（border-box の上端から。器を受けなければ null）。確定した高さの中身の下の余りが器の残りを超えれば、その切れ目も足す。
     */
    float[] breaks() {
        if (fr == null) return null;
        float y = cursor, r = room;
        int n = nb;
        float[] b = Arrays.copyOf(breaks, nb + 4);
        if (!Float.isNaN(limitH)) {
            while (limitH - y > Math.max(r, 0) + ColumnPacking.EPS && n < ColumnNest.MAX_ROWS) {
                y += Math.max(r, 0);
                if (n == b.length) b = Arrays.copyOf(b, n * 2);
                b[n++] = y;
                r = fr.next();
            }
        }
        if (n == 0) return null;
        float[] outB = new float[n];
        for (int i = 0; i < n; i++) outB[i] = b[i] + insetT;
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
