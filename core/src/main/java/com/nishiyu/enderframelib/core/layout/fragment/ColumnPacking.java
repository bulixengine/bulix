package com.nishiyu.enderframelib.core.layout.fragment;

import java.util.Arrays;

/**
 * 原子の範囲 {@code [from, to)}（{@link ColumnAtoms}。1 つの列の並び）を列の高さ {@code limit} で上から詰めた結果（{@link Multicol}。M3c・M8-7）:
 * 原子ごとの始まる列と、列ごとの原子の範囲 {@code [first, last)}・上端・下端（次の列が原子を切って始まるときの切った位置。それ以外は無限）。
 * 高さで切ってよい原子は列の下端で切り、残りを次の列の上端から続ける（切った原子は両方の列が持つ）。列の最初の原子は超えても置く。
 *
 * <p>入れ子の段組の原子（{@link ColumnAtoms#nestAt}）は、列に丸ごと収まらなければ今の列の残りと列の高さで行に分けさせ（{@link ColumnNest}）、
 * 行を 1 つずつ列に置く（M8-7 ①）。行の後ろの原子は組んだ中身の座標のままなので、続きの行を持つ列の上端は仮の座標にする: 途中の行は
 * 行の上端、最後の行は「箱の下端 − 最後の行の高さ」で、後ろの原子はその列で正しい位置に来る。列の上端が前の列からの続きかは
 * {@link #resumed} が持つ（仮の座標は原子の上端と比べられない）。</p>
 */
record ColumnPacking(int from, int[] col, int[] firsts, int[] lasts, float[] cuts, float[] ends, float[] bottoms, boolean[] resumed,
                     int[] rows, ColumnNest.Rows[] nests, ColumnNest.Rows[] atomRows, int used, float height) {
    static final float EPS = 0.01f;
    /** 列の数の上限（低い列に高い原子を切って詰めるときの止め）。 */
    private static final int MAX_COLUMNS = 1000;

    /**
     * 前の列の並びから続く入れ子の段組の原子（並びの最初の原子）: 分けた行 {@code rows} の {@code row} 行目から置く。{@code row} は 1 以上。
     */
    record Resume(ColumnNest.Rows rows, int row) { }

    /** 列の高さの上限（列に収まる最小の高さ、または確定した高さ）。 */
    static float limit(ColumnAtoms atoms, int from, int to, float start, int count, float limitH, boolean fillAuto, Resume resume) {
        if (!Float.isNaN(limitH) && fillAuto) return Math.max(limitH, 0.01f);
        float balanced = balanced(atoms, from, to, start, count, resume);
        return Float.isNaN(limitH) ? balanced : Math.min(balanced, Math.max(limitH, 0.01f));
    }

    /** 列の数 {@code count} に収まる最小の列の高さ（二分探索）。 */
    private static float balanced(ColumnAtoms atoms, int from, int to, float start, int count, Resume resume) {
        float total = atoms.bottom(from, to) - start;
        if (resume != null) total = Math.max(total, resume.rows.height(resume.row));
        if (count <= 1) return total;
        float lo = total / count, hi = total;
        // 収まるかだけを問う詰めは、列の数を超えた列を開いたところで止める（結果の used は count + 1 で、それ以上は数えない）
        if (of(atoms, from, to, start, lo, resume, count + 1).used <= count) return lo;
        for (int i = 0; i < 24 && hi - lo > 0.01f; i++) {
            float mid = (lo + hi) / 2;
            if (of(atoms, from, to, start, mid, resume, count + 1).used <= count) hi = mid;
            else lo = mid;
        }
        return hi;
    }

    static ColumnPacking of(ColumnAtoms a, int from, int to, float start, float limit) {
        return of(a, from, to, start, limit, null, Integer.MAX_VALUE);
    }

    static ColumnPacking of(ColumnAtoms a, int from, int to, float start, float limit, Resume resume) {
        return of(a, from, to, start, limit, resume, Integer.MAX_VALUE);
    }

    /**
     * {@code maxCols} を超える数の列を開いたら、そこで詰めるのを止める（{@link #used} は {@code maxCols + 1}・{@code maxCols} 番目の列の
     * 範囲と高さ・{@code maxCols} 番目の列の上端と続きの印までが正しく、それより後ろの原子は列を持たない）。収まるかだけを問う詰めに使う。
     */
    static ColumnPacking of(ColumnAtoms a, int from, int to, float start, float limit, Resume resume, int maxCols) {
        int[] col = new int[to - from];
        Cols cs = new Cols();
        ColumnNest.Rows[] atomRows = null;
        float cut = start;
        cs.open(from, start, start, resume != null || (from < to && a.cuttable[from] && start > a.top[from] + EPS),
                resume != null ? resume.row : -1, resume != null ? resume.rows : null);
        for (int i = from; i < to; i++) {
            if (cs.n > maxCols) break;
            ColumnNest nest = a.nestAt(i);
            boolean resumes = i == from && resume != null;
            while (cs.n < MAX_COLUMNS) {
                int colFirst = cs.firsts[cs.n - 1];
                boolean cutsHere = a.top[i] < cut + limit - EPS
                        && (a.cuttable[i] || (nest != null && !resumes && startsHere(nest, a, i, cut, limit, i == colFirst)));
                boolean force = a.forced[i] && i > colFirst; // 強制の区切り
                boolean over = i > colFirst && a.bot[i] - cut > limit + EPS && !cutsHere; // 収まらない
                if (!force && !over) break;
                int brk = i;
                if (!force) {
                    // 避けたい区切りは、前の区切れる位置まで戻す。戻れなければ避けるのをやめ、それでも辺の原子との間（区切れない）しか無ければ区切らない
                    while (brk > colFirst && (a.avoid[brk] || a.glued[brk])) brk--;
                    if (brk <= colFirst) {
                        brk = i;
                        while (brk > colFirst && a.glued[brk]) brk--;
                        if (brk <= colFirst) break;
                    }
                }
                cs.close(brk, Float.POSITIVE_INFINITY);
                cs.bottoms[cs.n - 1] = cs.cuts[cs.n - 1];
                for (int q = colFirst; q < brk; q++) cs.bottoms[cs.n - 1] = Math.max(cs.bottoms[cs.n - 1], a.bot[q]);
                cut = a.top[brk];
                cs.open(brk, cut, cut, false, -1, null);
                for (int q = brk; q < i; q++) {
                    col[q - from] = cs.n - 1;
                    cs.max(a.bot[q]);
                }
            }
            col[i - from] = cs.n - 1;
            if (nest != null) {
                // 入れ子の段組: 続きの行から置くか、丸ごと収まらなければ今の列の残りと列の高さで行に分けさせる
                ColumnNest.Rows r = null;
                int j0 = 0;
                if (resumes) {
                    r = resume.rows;
                    j0 = resume.row;
                } else if (a.bot[i] - cut > limit + EPS) {
                    boolean atStart = i == cs.firsts[cs.n - 1] && a.top[i] - cut <= EPS;
                    r = nest.rows(cut + limit - a.top[i], limit, atStart);
                    if (r.count() < 2) r = null;
                }
                if (r != null) {
                    if (j0 == 0) {
                        if (atomRows == null) atomRows = new ColumnNest.Rows[to - from];
                        atomRows[i - from] = r;
                        cs.max(a.top[i] + r.height(0));
                    } else {
                        cs.max(cut + r.height(j0));
                    }
                    int last = r.count() - 1;
                    for (int j = j0 + 1; j <= last && cs.n < MAX_COLUMNS && cs.n <= maxCols; j++) {
                        cs.close(i + 1, Float.POSITIVE_INFINITY);
                        cut = j < last ? a.top[i] + r.offset(j) : a.bot[i] - r.height(j);
                        cs.open(i, cut, cut + r.height(j), true, j, r);
                    }
                    continue;
                }
            }
            while (a.cuttable[i] && a.bot[i] - cut > limit + EPS && cs.n < MAX_COLUMNS && cs.n <= maxCols) { // 列の下端で切って次の列へ続ける
                float y = cut + limit;
                cs.max(y);
                cs.close(i + 1, y);
                cut = y;
                cs.open(i, cut, cut, true, -1, null);
            }
            cs.max(a.bot[i]);
        }
        cs.close(to, Float.POSITIVE_INFINITY);
        int used = cs.n;
        float h = 0;
        for (int c = 0; c < used; c++) h = Math.max(h, cs.bottoms[c] - cs.cuts[c]);
        return new ColumnPacking(from, col, Arrays.copyOf(cs.firsts, used), Arrays.copyOf(cs.lasts, used), Arrays.copyOf(cs.cuts, used),
                Arrays.copyOf(cs.ends, used), Arrays.copyOf(cs.bottoms, used), Arrays.copyOf(cs.resumed, used), Arrays.copyOf(cs.rows, used),
                cs.nests == null ? null : Arrays.copyOf(cs.nests, used), atomRows, used, h);
    }

    /**
     * 入れ子の段組を列の残りから始めてよいか: 丸ごと収まるか、分けた最初の行に中身が入る。最初の行に何も入らなければ、空の断片を残さずに段組の
     * 容器の前で区切る（WPT multicol-nested-009）。
     */
    private static boolean startsHere(ColumnNest nest, ColumnAtoms a, int i, float cut, float limit, boolean first) {
        if (a.bot[i] - cut <= limit + EPS) return true;
        ColumnNest.Rows r = nest.rows(cut + limit - a.top[i], limit, first && a.top[i] - cut <= EPS);
        return r.count() < 2 || r.startsWithContent();
    }

    int column(int atom) {
        return col[atom - from];
    }

    int first(int column) {
        return firsts[column];
    }

    int last(int column) {
        return lasts[column];
    }

    float cut(int column) {
        return cuts[column];
    }

    float end(int column) {
        return ends[column];
    }

    /** 列 {@code column} の中身の高さ（列の上端から一番下の原子の下端まで）。 */
    float columnHeight(int column) {
        return bottoms[column] - cuts[column];
    }

    /** 列 {@code column} の最初の原子が前の列から続くか（高さで切った原子の続き、入れ子の段組の続きの行）。 */
    boolean resumedAt(int column) {
        return column < used && resumed[column];
    }

    /** 列 {@code column} の最後の原子が次の列へ続くか。 */
    boolean continuesAt(int column) {
        return resumedAt(column + 1);
    }

    /** 列 {@code column} から始める続きの並びの入れ子の段組の行（列の上端が入れ子の段組の続きの行でなければ null）。 */
    Resume resume(int column) {
        return column < used && rows[column] > 0 ? new Resume(nests[column], rows[column]) : null;
    }

    /** 列 {@code column} が持つ原子 {@code atom} が入れ子の段組を分けたものなら、その行の集まり（無ければ null）。 */
    ColumnNest.Rows nestRows(int column, int atom) {
        if (atom == firsts[column] && rows[column] > 0) return nests[column];
        return atomRows != null && atom >= from && atom - from < atomRows.length ? atomRows[atom - from] : null;
    }

    /** {@link #nestRows} の行の番号（列の上端の続きの行なら その番号、それ以外は 0）。 */
    int nestRow(int column, int atom) {
        return atom == firsts[column] && rows[column] > 0 ? rows[column] : 0;
    }

    /** 詰める間だけの列ごとの作業域（伸びる並び）。 */
    private static final class Cols {
        int[] firsts = new int[8], lasts = new int[8], rows = new int[8];
        float[] cuts = new float[8], ends = new float[8], bottoms = new float[8];
        boolean[] resumed = new boolean[8];
        ColumnNest.Rows[] nests;
        int n, closed;

        /** 次の列を開く（原子 {@code first} から、上端 {@code cut}、下端の初め {@code bottom}）。 */
        void open(int first, float cut, float bottom, boolean resumedTop, int row, ColumnNest.Rows nest) {
            if (n == firsts.length) {
                int m = n * 2;
                firsts = Arrays.copyOf(firsts, m);
                lasts = Arrays.copyOf(lasts, m);
                rows = Arrays.copyOf(rows, m);
                cuts = Arrays.copyOf(cuts, m);
                ends = Arrays.copyOf(ends, m);
                bottoms = Arrays.copyOf(bottoms, m);
                resumed = Arrays.copyOf(resumed, m);
                if (nests != null) nests = Arrays.copyOf(nests, m);
            }
            firsts[n] = first;
            cuts[n] = cut;
            bottoms[n] = bottom;
            resumed[n] = resumedTop;
            rows[n] = row;
            if (nest != null) {
                if (nests == null) nests = new ColumnNest.Rows[firsts.length];
                nests[n] = nest;
            }
            n++;
        }

        /** 開いている列を原子 {@code last}（含まない）と下端 {@code end} で閉じる。 */
        void close(int last, float end) {
            lasts[closed] = last;
            ends[closed++] = end;
        }

        /** 開いている列の下端を {@code y} との大きい方にする。 */
        void max(float y) {
            bottoms[n - 1] = Math.max(bottoms[n - 1], y);
        }
    }
}
