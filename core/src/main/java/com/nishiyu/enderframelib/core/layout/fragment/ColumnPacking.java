package com.nishiyu.enderframelib.core.layout.fragment;

import java.util.Arrays;

/**
 * 原子の範囲 {@code [from, to)}（{@link ColumnAtoms}。1 つの列の並び）を列の高さ {@code limit} で上から詰めた結果（{@link Multicol}。M3c・M8-7）:
 * 原子ごとの始まる列と、列ごとの原子の範囲 {@code [first, last)}・上端・下端（次の列が原子を切って始まるときの切った位置。それ以外は無限）。
 * 高さで切ってよい原子は列の下端で切り、残りを次の列の上端から続ける（切った原子は両方の列が持つ）。列の最初の原子は超えても置く。
 */
record ColumnPacking(int from, int[] col, int[] firsts, int[] lasts, float[] cuts, float[] ends, int used, float height) {
    static final float EPS = 0.01f;
    /** 列の数の上限（低い列に高い原子を切って詰めるときの止め）。 */
    private static final int MAX_COLUMNS = 1000;

    /** 列の高さの上限（列に収まる最小の高さ、または確定した高さ）。 */
    static float limit(ColumnAtoms atoms, int from, int to, float start, int count, float limitH, boolean fillAuto) {
        if (!Float.isNaN(limitH) && fillAuto) return Math.max(limitH, 0.01f);
        float balanced = balanced(atoms, from, to, start, count);
        return Float.isNaN(limitH) ? balanced : Math.min(balanced, Math.max(limitH, 0.01f));
    }

    /** 列の数 {@code count} に収まる最小の列の高さ（二分探索）。 */
    private static float balanced(ColumnAtoms atoms, int from, int to, float start, int count) {
        float total = atoms.bottom(from, to) - start;
        if (count <= 1) return total;
        float lo = total / count, hi = total;
        if (of(atoms, from, to, start, lo).used <= count) return lo;
        for (int i = 0; i < 24 && hi - lo > 0.01f; i++) {
            float mid = (lo + hi) / 2;
            if (of(atoms, from, to, start, mid).used <= count) hi = mid;
            else lo = mid;
        }
        return hi;
    }

    static ColumnPacking of(ColumnAtoms a, int from, int to, float start, float limit) {
        int[] col = new int[to - from];
        IntSeq firsts = new IntSeq(), lasts = new IntSeq();
        FloatSeq cuts = new FloatSeq(), ends = new FloatSeq(), bottoms = new FloatSeq();
        float cut = start;
        firsts.add(from);
        cuts.add(start);
        bottoms.add(start);
        for (int i = from; i < to; i++) {
            while (firsts.n < MAX_COLUMNS) {
                int colFirst = firsts.v[firsts.n - 1];
                boolean cutsHere = a.cuttable[i] && a.top[i] < cut + limit - EPS;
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
                lasts.add(brk); // 次の列の上端から
                ends.add(Float.POSITIVE_INFINITY);
                bottoms.v[firsts.n - 1] = cuts.v[firsts.n - 1];
                for (int q = colFirst; q < brk; q++) bottoms.v[firsts.n - 1] = Math.max(bottoms.v[firsts.n - 1], a.bot[q]);
                cut = a.top[brk];
                firsts.add(brk);
                cuts.add(cut);
                bottoms.add(cut);
                for (int q = brk; q < i; q++) {
                    col[q - from] = firsts.n - 1;
                    bottoms.max(a.bot[q]);
                }
            }
            col[i - from] = firsts.n - 1;
            while (a.cuttable[i] && a.bot[i] - cut > limit + EPS && firsts.n < MAX_COLUMNS) { // 列の下端で切って次の列へ続ける
                float y = cut + limit;
                bottoms.max(y);
                lasts.add(i + 1);
                ends.add(y);
                cut = y;
                firsts.add(i);
                cuts.add(cut);
                bottoms.add(cut);
            }
            bottoms.max(a.bot[i]);
        }
        lasts.add(to);
        ends.add(Float.POSITIVE_INFINITY);
        int used = firsts.n;
        float h = 0;
        for (int c = 0; c < used; c++) h = Math.max(h, bottoms.v[c] - cuts.v[c]);
        return new ColumnPacking(from, col, firsts.array(), lasts.array(), cuts.array(), ends.array(), used, h);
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

    /** 伸びる int の並び（詰める間だけの作業域）。 */
    private static final class IntSeq {
        int[] v = new int[8];
        int n;

        void add(int x) {
            if (n == v.length) v = Arrays.copyOf(v, n * 2);
            v[n++] = x;
        }

        int[] array() {
            return Arrays.copyOf(v, n);
        }
    }

    /** 伸びる float の並び（詰める間だけの作業域）。 */
    private static final class FloatSeq {
        float[] v = new float[8];
        int n;

        void add(float x) {
            if (n == v.length) v = Arrays.copyOf(v, n * 2);
            v[n++] = x;
        }

        /** 最後の値を {@code x} との大きい方にする。 */
        void max(float x) {
            v[n - 1] = Math.max(v[n - 1], x);
        }

        float[] array() {
            return Arrays.copyOf(v, n);
        }
    }
}
