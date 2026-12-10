package com.nishiyu.enderframelib.core.layout.fragment;

import java.util.Arrays;

/**
 * 原子の範囲 {@code [from, to)}（{@link ColumnAtoms} の詰める順の位置。1 つの列の並び）を列の高さ {@code limit} で上から詰めた結果
 * （{@link Multicol}。M3c・M8-7）。列は組んだ中身の座標の窓 {@code [cut, 次の列の cut)} で、原子ごとに始まる列と終わる列を持つ
 * （{@link #held}）。高さで切ってよい原子（中身の無い箱・中身の下の余り）は列の下端で切り、残りを次の列の上端から続ける（切った原子は
 * 両方の列が持つ）。列の最初の原子は超えても置く。
 *
 * <p>float の中身は同じ高さの外の流れと並ぶ（平行の流れ。M8-7 ②）。詰める順は上端の順（{@link ColumnAtoms#order}）で、切る原子は
 * 次の原子が列の下端より下で始まるまで切らずに持ち（その間の外の流れの原子は同じ列に入る）、列を区切るときは、区切りをまたぐ切ってよい原子
 * を全て次の列へ続ける。平行の流れでは、区切りをまたぐ分けない原子があれば、区切りをその原子の上端まで上げる。</p>
 *
 * <p>入れ子の段組の原子（{@link ColumnAtoms#nestAt}）は、列に丸ごと収まらなければ今の列の残りと列の高さで行に分けさせ（{@link ColumnNest}）、
 * 行を 1 つずつ列に置く（M8-7 ①）。行の後ろの原子は組んだ中身の座標のままなので、続きの行を持つ列の上端は仮の座標にする: 途中の行は
 * 行の上端、最後の行は「箱の下端 − 最後の行の高さ」で、後ろの原子はその列で正しい位置に来る。</p>
 */
record ColumnPacking(int from, int to, int[] colStart, int[] colEnd, boolean resumedTop, int[] firsts, float[] cuts, float[] ends,
                     float[] bottoms, int[] rows, ColumnNest.Rows[] nests, ColumnNest.Rows[] atomRows, int used, float height) {
    static final float EPS = 0.01f;
    /** 列の数の上限（低い列に高い原子を切って詰めるときの止め）。 */
    private static final int MAX_COLUMNS = 1000;
    /** 詰めなかった原子（列の数の上限で止めた後ろ）の列の印。どの列にも入らない。 */
    private static final int UNPLACED = Integer.MAX_VALUE;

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
        // 列の高さは分けない最も高い原子より低くしない（列の最初に超えて置ける原子を、列の数を数えるだけで収まったとみなさない。WPT css-break
        // multi-line-row-flex-fragmentation-008）
        float tallest = 0;
        for (int i = from; i < to; i++) {
            // break-inside: avoid の中身の無い箱も、できれば分けない
            if ((!atoms.cuttable[i] || atoms.avoidCut[i]) && atoms.nestAt(i) == null) tallest = Math.max(tallest, atoms.bot[i] - atoms.top[i]);
        }
        float lo = Math.min(total, Math.max(total / count, tallest)), hi = total;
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
     * 上端までが正しく、それより後ろの原子は列を持たない）。収まるかだけを問う詰めに使う。
     */
    static ColumnPacking of(ColumnAtoms a, int from, int to, float start, float limit, Resume resume, int maxCols) {
        return of(a, from, to, start, limit, limit, resume, maxCols);
    }

    /**
     * {@code fresh} は次の断片化の器の先頭から始まる列の高さ（入れ子の段組で器の残りより高い。{@code break-inside: avoid} の箱を、そこへ送れば
     * 収まるなら切らない）。
     */
    static ColumnPacking of(ColumnAtoms a, int from, int to, float start, float limit, float fresh, Resume resume, int maxCols) {
        return of(a, from, to, start, limit, fresh, resume, maxCols, false);
    }

    /**
     * {@code definite} は列の高さ {@code limit} が確定している（釣り合わせの探索でも、釣り合わせた高さでもない）詰め: 高さ auto の
     * {@code column-fill: auto} の入れ子の段組は、収まっても器を受けた形で置く（{@link ColumnNest#fillsAuto}。M8-7 ⑤）。
     */
    static ColumnPacking of(ColumnAtoms a, int from, int to, float start, float limit, float fresh, Resume resume, int maxCols, boolean definite) {
        return new Packer(a, from, to, limit, Math.max(limit, fresh), maxCols, definite).run(start, resume);
    }

    // ==========================================
    // 結果を読む
    // ==========================================

    /** 位置 {@code pos} の原子を列 {@code column} が持つか。 */
    boolean held(int pos, int column) {
        return pos >= from && pos < to && colStart[pos - from] <= column && column <= colEnd[pos - from];
    }

    /** 位置 {@code pos} の原子が始まる列（この並びより前で始まれば -1、詰めなければ {@link Integer#MAX_VALUE}）。 */
    int startColumn(int pos) {
        if (pos < from) return -1;
        if (pos >= to) return UNPLACED;
        return pos == from && resumedTop ? -1 : colStart[pos - from];
    }

    /** 位置 {@code pos} の原子が終わる列（この並びより後ろへ続くか詰めなければ {@link Integer#MAX_VALUE}）。 */
    int endColumn(int pos) {
        if (pos < from) return -1;
        return pos >= to ? UNPLACED : colEnd[pos - from];
    }

    /** 位置 {@code pos} の原子が始まる列（行だけの段組で、行の列を引く）。 */
    int column(int pos) {
        return colStart[pos - from];
    }

    /** 列 {@code column} の最初の原子（前の列から続く原子があれば、その最も前の位置）。 */
    int first(int column) {
        return firsts[column];
    }

    float cut(int column) {
        return cuts[column];
    }

    /** 列 {@code column} の下端（次の列へ続く原子を切った位置。続く原子が無ければ無限）。 */
    float end(int column) {
        return ends[column];
    }

    /** 列 {@code column} の中身の高さ（列の上端から一番下の原子の下端まで）。 */
    float columnHeight(int column) {
        return bottoms[column] - cuts[column];
    }

    /** 列 {@code column} から始める続きの並びの入れ子の段組の行（列の上端が入れ子の段組の続きの行でなければ null）。 */
    Resume resume(int column) {
        return column < used && rows[column] > 0 ? new Resume(nests[column], rows[column]) : null;
    }

    /** 列 {@code column} が持つ位置 {@code pos} の原子が入れ子の段組を分けたものなら、その行の集まり（無ければ null）。 */
    ColumnNest.Rows nestRows(int column, int pos) {
        if (pos == firsts[column] && rows[column] > 0) return nests[column];
        return atomRows != null && pos >= from && pos - from < atomRows.length ? atomRows[pos - from] : null;
    }

    /** {@link #nestRows} の行の番号（列の上端の続きの行なら その番号、それ以外は 0）。 */
    int nestRow(int column, int pos) {
        return pos == firsts[column] && rows[column] > 0 ? rows[column] : 0;
    }

    // ==========================================
    // 詰める
    // ==========================================

    /** 1 回の詰めの作業域（伸びる並び）。 */
    private static final class Packer {
        private final ColumnAtoms a;
        private final int from, to, maxCols;
        private final float limit, fresh;
        private final boolean definite;
        private final int[] colStart, colEnd;
        private int[] firsts = new int[8], rows = new int[8];
        private float[] cuts = new float[8], ends = new float[8], bottoms = new float[8];
        private ColumnNest.Rows[] nests, atomRows;
        private int n;
        /** 今の列の上端・今の列で初めて置いた原子の位置・今の列に前の列から続く原子があるか。 */
        private float cut;
        private int newFirst;
        private boolean carried;
        /** 今の列で、列の下端より下まで伸びる切ってよい原子（次の原子が下端より下で始まったら切る）。 */
        private int[] open = new int[4];
        private int nOpen;

        Packer(ColumnAtoms a, int from, int to, float limit, float fresh, int maxCols, boolean definite) {
            this.fresh = fresh;
            this.definite = definite;
            this.a = a;
            this.from = from;
            this.to = to;
            this.limit = limit;
            this.maxCols = maxCols;
            this.colStart = new int[to - from];
            this.colEnd = new int[to - from];
            Arrays.fill(colStart, UNPLACED);
            Arrays.fill(colEnd, UNPLACED);
        }

        ColumnPacking run(float start, Resume resume) {
            boolean resumedTop = resume != null || (from < to && a.cuttable[from] && start > a.top[from] + EPS);
            open(from, start, start, resume != null ? resume.row : -1, resume != null ? resume.rows : null);
            for (int i = from; i < to; i++) {
                if (n > maxCols) break;
                cutOpen(a.top[i], i);
                if (n > maxCols) break;
                ColumnNest nest = a.nestAt(i);
                boolean resumes = i == from && resume != null;
                while (n < MAX_COLUMNS) {
                    int brk = breakBefore(i, nest, resumes);
                    if (brk < 0) break;
                    breakAt(brk, i);
                }
                assign(i);
                if (nest != null && placeNest(i, nest, resumes, resume)) continue;
                if (cuts(i) && a.bot[i] - cut > limit + EPS) addOpen(i);
                else max(a.bot[i]);
            }
            if (n <= maxCols) cutOpen(Float.POSITIVE_INFINITY, to); // 最後の原子の後ろ: 切る原子の残りを列の下端で切り続ける
            ends[n - 1] = Float.POSITIVE_INFINITY;
            float h = 0;
            for (int c = 0; c < n; c++) h = Math.max(h, bottoms[c] - cuts[c]);
            return new ColumnPacking(from, to, colStart, colEnd, resumedTop, Arrays.copyOf(firsts, n), Arrays.copyOf(cuts, n), Arrays.copyOf(ends, n),
                    Arrays.copyOf(bottoms, n), Arrays.copyOf(rows, n), nests == null ? null : Arrays.copyOf(nests, n), atomRows, n, h);
        }

        /**
         * 原子 {@code i} の前で列を区切るなら、区切る位置（次の列の最初の原子）。区切らなければ -1。強制の区切り、または収まらない原子
         * （切ってよい原子と、最初の行に中身の入る入れ子の段組は除く）の前で区切る。避けたい区切りは前の区切れる位置まで戻す。
         */
        private int breakBefore(int i, ColumnNest nest, boolean resumes) {
            int minBrk = carried ? newFirst : newFirst + 1; // 今の列が空にならない最も前の区切り
            boolean atColumnStart = i == newFirst && !carried;
            boolean cutsHere = a.top[i] < cut + limit - EPS
                    && (cuts(i) || (nest != null && !resumes && startsHere(nest, i, atColumnStart)));
            boolean force = a.forced[i] && i >= minBrk;
            boolean over = i >= minBrk && a.bot[i] - cut > limit + EPS && !cutsHere;
            if (!force && !over) return -1;
            int brk = i;
            if (!force) {
                // 避けたい区切りは、前の区切れる位置まで戻す。戻れなければ避けるのをやめ、それでも辺の原子との間（区切れない）しか無ければ区切らない
                while (brk >= minBrk && (a.avoid[brk] || a.glued[brk])) brk--;
                if (brk < minBrk) {
                    brk = i;
                    while (brk >= minBrk && a.glued[brk]) brk--;
                    if (brk < minBrk) return -1;
                }
                if (a.parallel()) brk = belowStraddlers(brk, minBrk);
            }
            // 前の列から続く原子だけを残す区切りは、列の上端より下でなければ進まない（同じ位置で区切り続けない）
            if (carried && brk == newFirst && a.top[brk] <= cut + EPS) return -1;
            return brk;
        }

        /**
         * 平行の流れ: 区切り {@code brk} の上端をまたぐ分けない原子（今の列で前に置いた原子）があれば、区切りをその原子の前へ上げる
         * （float の行と外の流れの行が同じ区切りで切れる）。{@code minBrk} より前へは上げない。
         */
        private int belowStraddlers(int brk, int minBrk) {
            for (boolean moved = true; moved; ) {
                moved = false;
                float y = a.top[brk];
                for (int q = Math.max(newFirst, from); q < brk; q++) {
                    if (cuts(q) || colEnd[q - from] != n - 1 || a.top[q] >= y - EPS || a.bot[q] <= y + EPS) continue;
                    if (q < minBrk) return brk;
                    brk = q;
                    moved = true;
                    break;
                }
            }
            return brk;
        }

        /**
         * 原子 {@code [brk, i)} を次の列へ送り、{@code brk} の上端で列を区切る。区切りをまたぐ切ってよい原子は、列の下端を超えるものだけを次の列へ
         * 続ける（列の下端までに収まるものは、区切りの後ろでもこの列に残す: 終わった箱からはみ出す中身は器の下端まで続く。WPT css-break
         * grid-container-fragmentation-003。平行の流れは区切りで全て切る）。
         */
        private void breakAt(int brk, int i) {
            float nc = a.top[brk];
            int cur = n - 1;
            boolean any = false;
            float bottom = cut;
            for (int q = Math.max(firsts[cur], from); q < brk; q++) {
                if (colEnd[q - from] != cur) continue;
                if (carries(q, nc)) {
                    any = true;
                    bottom = Math.max(bottom, nc);
                } else {
                    bottom = Math.max(bottom, nestBottom(q));
                }
            }
            bottoms[cur] = Math.max(cuts[cur], bottom);
            ends[cur] = any ? nc : Float.POSITIVE_INFINITY;
            int first = brk;
            if (any) {
                for (int q = Math.max(firsts[cur], from); q < brk; q++) {
                    if (colEnd[q - from] == cur && carries(q, nc)) {
                        first = Math.min(first, q);
                        colEnd[q - from] = cur + 1;
                    }
                }
            }
            open(first, nc, nc, -1, null);
            newFirst = brk;
            carried = any;
            for (int q = brk; q < i; q++) {
                colStart[q - from] = colEnd[q - from] = n - 1;
                if (!cuts(q) || a.bot[q] - cut <= limit + EPS) max(nestBottom(q));
            }
            reopen(i);
        }

        /**
         * 今の列で列の下端より下まで伸びる切ってよい原子を、原子の上端 {@code y} が列の下端より下なら、下端で切って次の列へ続ける（{@code y} が
         * 無限なら残りを全て切る）。{@code next} は次に置く原子の位置（新しい列で初めて置く原子）。
         */
        private void cutOpen(float y, int next) {
            while (nOpen > 0 && n < MAX_COLUMNS && n <= maxCols && y >= cut + limit - EPS) {
                float c = cut + limit;
                float reach = Float.NEGATIVE_INFINITY;
                for (int k = 0; k < nOpen; k++) reach = Math.max(reach, a.bot[open[k]]);
                if (reach <= c + EPS) break;
                int cur = n - 1, first = Integer.MAX_VALUE;
                max(c);
                ends[cur] = c;
                for (int k = 0; k < nOpen; k++) {
                    int q = open[k];
                    if (a.bot[q] > c + EPS) {
                        colEnd[q - from] = cur + 1;
                        first = Math.min(first, q);
                    }
                }
                open(first, c, c, -1, null);
                newFirst = next;
                carried = true;
                int m = 0;
                for (int k = 0; k < nOpen; k++) {
                    int q = open[k];
                    if (colEnd[q - from] != n - 1) continue;
                    if (a.bot[q] - cut > limit + EPS) open[m++] = q;
                    else max(a.bot[q]);
                }
                nOpen = m;
            }
            if (y == Float.POSITIVE_INFINITY) nOpen = 0;
        }

        /** 区切った後の列で、列の下端より下まで伸びる切ってよい原子を集め直す（{@code i} より前の、この列が持つ原子）。 */
        private void reopen(int i) {
            nOpen = 0;
            int cur = n - 1;
            for (int q = Math.max(firsts[cur], from); q < i; q++) {
                if (colEnd[q - from] != cur || !cuts(q)) continue;
                if (a.bot[q] - cut > limit + EPS) addOpen(q);
                else max(a.bot[q]);
            }
        }

        /**
         * 入れ子の段組: 続きの行から置くか、丸ごと収まらなければ今の列の残りと列の高さで行に分けさせ、行ごとに列を開く。分けて置いたら true。
         */
        private boolean placeNest(int i, ColumnNest nest, boolean resumes, Resume resume) {
            ColumnNest.Rows r = null;
            int j0 = 0;
            boolean single = false, full = false;
            if (resumes) {
                r = resume.rows;
                j0 = resume.row;
            } else {
                boolean fits = a.top[i] + nest.reach - cut <= limit + EPS; // はみ出す中身も列の切れ目で分ける（M8-7 ⑤）
                if (!fits || (definite && nest.fillsAuto())) {
                    boolean atStart = i == newFirst && !carried && a.top[i] - cut <= EPS;
                    r = nest.rows(cut + limit - a.top[i], limit, atStart);
                    if (r.count() < 2) {
                        // 収まる column-fill: auto の段組は器を受けた形（列を順に埋めた行）で置く。行が全体の断片（釣り合わせた形）と同じ高さなら
                        // そのまま、次の列へ進んで器の残りを使い切った行なら、後ろの原子を次の列から続ける（WPT multicol-nested-020）。
                        // LIMITATION(制約): 行が全体の断片より高く列の下端に届かなければ、後ろの原子を下げられないので全体の断片のまま置く
                        float h0 = r.height(0), whole = a.bot[i] - a.top[i];
                        full = fits && h0 > whole + EPS && a.top[i] + h0 >= cut + limit - EPS;
                        single = fits && (full || Math.abs(h0 - whole) <= EPS);
                        if (!single) r = null;
                    }
                }
            }
            if (r == null) return false;
            nOpen = 0; // LIMITATION(制約): 入れ子の段組と並ぶ float の切る原子は、行の列へ続けない
            if (j0 == 0) {
                if (atomRows == null) atomRows = new ColumnNest.Rows[to - from];
                atomRows[i - from] = r;
                max(a.top[i] + r.height(0));
            } else {
                max(cut + r.height(j0));
            }
            int last = r.count() - 1;
            for (int j = j0 + 1; j <= last && n < MAX_COLUMNS && n <= maxCols; j++) {
                ends[n - 1] = Float.POSITIVE_INFINITY;
                cut = j < last ? a.top[i] + r.offset(j) : a.bot[i] - r.height(j);
                open(i, cut, cut + r.height(j), j, r);
                colEnd[i - from] = n - 1;
                newFirst = i + 1;
                carried = true;
            }
            if (full && i + 1 < to && n < MAX_COLUMNS && n <= maxCols) {
                ends[n - 1] = Float.POSITIVE_INFINITY;
                open(i + 1, a.bot[i], a.bot[i], -1, null);
            }
            return true;
        }

        /** 原子 {@code q} の下端（入れ子の段組を行に分けた原子は、それを持つ列の下端の計算に行の高さを使う。それ以外は原子の下端）。 */
        private float nestBottom(int q) {
            ColumnNest.Rows r = atomRows != null ? atomRows[q - from] : null;
            return r == null || colStart[q - from] != colEnd[q - from] ? a.bot[q] : a.top[q] + r.height(0);
        }

        /**
         * 原子 {@code i} を列の下端で切るか: 高さで切ってよい原子で、{@code break-inside: avoid} の箱の中なら、列の上端から始まって列に収まらない
         * ときだけ（避けるのは好みで、次の列へ送っても収まらなければ切る。CSS Fragmentation 3 §3.2。列の途中なら丸ごと次の列へ送る）。
         */
        private boolean cuts(int i) {
            return a.cuttable[i] && !(a.avoidCut[i] && (a.bot[i] - a.top[i] <= fresh + EPS || a.top[i] > cut + EPS));
        }

        /** 区切り {@code nc} で、原子 {@code q}（今の列が持つ）を次の列へ続けるか。 */
        private boolean carries(int q, float nc) {
            // 平行の流れ（上端の順に詰めた並び）は、区切りの位置で全ての流れを切る（float と外の行・flex の列が同じ区切りで次の列へ移る）
            return cuts(q) && a.bot[q] > nc + EPS && (a.parallel() || a.bot[q] > cut + limit + EPS);
        }

        private void assign(int i) {
            colStart[i - from] = colEnd[i - from] = n - 1;
        }

        private void addOpen(int q) {
            if (nOpen == open.length) open = Arrays.copyOf(open, nOpen * 2);
            open[nOpen++] = q;
        }

        /** 入れ子の段組を列の残りから始めてよいか: 丸ごと収まるか、分けた最初の行に中身が入る（WPT multicol-nested-009）。 */
        private boolean startsHere(ColumnNest nest, int i, boolean first) {
            if (a.top[i] + nest.reach - cut <= limit + EPS) return true;
            ColumnNest.Rows r = nest.rows(cut + limit - a.top[i], limit, first && a.top[i] - cut <= EPS);
            return r.count() < 2 || r.startsWithContent();
        }

        /** 次の列を開く（最初の原子 {@code first}、上端 {@code c}、下端の初め {@code bottom}）。 */
        private void open(int first, float c, float bottom, int row, ColumnNest.Rows nest) {
            if (n == firsts.length) {
                int m = n * 2;
                firsts = Arrays.copyOf(firsts, m);
                rows = Arrays.copyOf(rows, m);
                cuts = Arrays.copyOf(cuts, m);
                ends = Arrays.copyOf(ends, m);
                bottoms = Arrays.copyOf(bottoms, m);
                if (nests != null) nests = Arrays.copyOf(nests, m);
            }
            firsts[n] = first;
            cuts[n] = c;
            ends[n] = Float.POSITIVE_INFINITY;
            bottoms[n] = bottom;
            rows[n] = row;
            if (nest != null) {
                if (nests == null) nests = new ColumnNest.Rows[firsts.length];
                nests[n] = nest;
            }
            n++;
            cut = c;
            newFirst = first;
            carried = false;
        }

        /** 開いている列の下端を {@code y} との大きい方にする。 */
        private void max(float y) {
            bottoms[n - 1] = Math.max(bottoms[n - 1], y);
        }
    }
}
