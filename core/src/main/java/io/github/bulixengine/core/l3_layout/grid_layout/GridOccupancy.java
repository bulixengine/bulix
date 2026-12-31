package io.github.bulixengine.core.l3_layout.grid_layout;

/**
 * グリッドの自動配置の占有表（BX-333。CSS Grid §8.5）。1 回の配置の間だけの作業域。
 *
 * <p>自動配置が伸ばす軸の 1 本（行の向きなら行。ここでは「列（lane）」と呼ぶ）ごとに、もう一方の軸の位置（pos）を 64 個ずつのビット列で
 * 持つ。空きの探索は埋まった語・空の語を 1 度に飛ばす。lane は開番地法の表で引き、遠い座標の項目があっても最大の座標まで一括で確保しない
 * （語の配列はその lane で使った位置まで）。負の座標（サブグリッドの共有する軸の明示的なグリッドの前）のセルは自動配置が置く範囲の外なので
 * 持たない。</p>
 *
 * <p>dense の探索の手がかり: 占有は増えるだけなので、ある lane に幅 {@code span} の空きが無ければ以後も無い。位置を問わない探索は幅ごと、
 * 位置を固定した探索は（位置, 幅）ごとに、先頭から続く「入らないと分かった lane」の次を覚えて、埋まった行を毎回先頭から調べ直さない。</p>
 */
final class GridOccupancy {
    /** 位置を問わない探索の手がかりの鍵（{@link #key} の位置の欄）。 */
    private static final int ANY = -1;

    private final Table lanes = new Table();
    private final Table hints = new Table();
    /** 調べた語の数（計算量の試験が読む。この表の寿命の間だけの値）。 */
    long visits;

    /** lane {@code lane} から {@code laneSpan} 本、位置 {@code pos} から {@code span} 個のセルを埋める。 */
    void mark(int lane, int laneSpan, int pos, int span) {
        int from = Math.max(0, pos), to = pos + span; // [from, to)
        if (to <= from) return;
        for (int l = Math.max(0, lane); l < lane + laneSpan; l++) {
            long[] w = lanes.get(l);
            int need = ((to - 1) >>> 6) + 1;
            if (w == null || w.length < need) {
                long[] grown = new long[Math.max(need, w == null ? 1 : Math.min(Integer.MAX_VALUE >>> 6, w.length * 2))];
                if (w != null) System.arraycopy(w, 0, grown, 0, w.length);
                lanes.put(l, w = grown);
            }
            int a = from >>> 6, b = (to - 1) >>> 6;
            long head = -1L << (from & 63), tail = -1L >>> (63 - ((to - 1) & 63));
            if (a == b) {
                w[a] |= head & tail;
                continue;
            }
            w[a] |= head;
            for (int i = a + 1; i < b; i++) w[i] = -1L;
            w[b] |= tail;
        }
    }

    /** lane {@code lane} から {@code laneSpan} 本、位置 {@code pos} から {@code span} 個のセルが全て空いているか。 */
    boolean free(int lane, int laneSpan, int pos, int span) {
        int from = Math.max(0, pos);
        long need = (long) pos + span - from; // 負の位置のセルは持たないので、0 以上の部分だけを調べる
        return need <= 0 || nextUsed(lane, laneSpan, from) - from >= need;
    }

    /**
     * lane {@code lane} から {@code laneSpan} 本に共通する、位置 {@code from} 以降で最初の {@code span} 個の連続した空き（終わりは
     * {@code limit} 以下）。無ければ -1。
     */
    int run(int lane, int laneSpan, int from, int span, int limit) {
        long p = Math.max(0, from);
        while (p + span <= limit) {
            long q = nextFree(lane, laneSpan, (int) p);
            if (q + span > limit) return -1;
            long r = nextUsed(lane, laneSpan, (int) q);
            if (r - q >= span) return (int) q;
            p = r;
        }
        return -1;
    }

    /**
     * dense の位置を問わない探索（行の向きなら最初の行の最初の空き。§8.5 の dense）: lane の並びの先頭から、{@code laneSpan} 本に共通する
     * 幅 {@code span} の空き（終わりは {@code limit} 以下）。返り値は {lane, pos}。
     */
    int[] firstFit(int laneSpan, int span, int limit) {
        limit = Math.max(limit, span); // 幅より狭い上限は無い（呼び手は伸ばさない方の軸の数を全ての項目の幅以上にする）
        long[] h = hint(ANY, span);
        int lane = (int) h[0];
        while (run(lane, 1, 0, span, limit) < 0) lane++; // 1 本でも入らない lane は以後も入らない
        h[0] = lane;
        for (;; lane++) {
            int p = run(lane, laneSpan, 0, span, limit);
            if (p >= 0) return new int[]{lane, p};
        }
    }

    /** dense の位置を固定した探索: lane の並びの先頭から、位置 {@code pos} から {@code span} 個が {@code laneSpan} 本とも空く最初の lane。 */
    int firstLaneAt(int pos, int laneSpan, int span) {
        long[] h = hint(pos, span);
        int lane = (int) h[0];
        while (!free(lane, 1, pos, span)) lane++;
        h[0] = lane;
        while (!free(lane, laneSpan, pos, span)) lane++;
        return lane;
    }

    /** 位置を固定した lane の配置のカーソル（dense でない伸ばさない方の軸を固定した項目。§8.5 の 2）。返り値の [0] を書き換えて使う。 */
    long[] cursor(int lane) {
        return hint(Integer.MIN_VALUE, lane);
    }

    private long[] hint(int pos, int span) {
        long k = key(pos, span);
        long[] h = hints.get(k);
        if (h == null) hints.put(k, h = new long[1]);
        return h;
    }

    private static long key(int hi, int lo) {
        return ((long) hi << 32) | (lo & 0xFFFFFFFFL);
    }

    /** 位置 {@code p} 以降で、lane {@code lane} から {@code laneSpan} 本の全てで空いている最初の位置。 */
    private long nextFree(int lane, int laneSpan, int p) {
        long q = p;
        boolean moved = true;
        while (moved) {
            moved = false;
            for (int l = lane; l < lane + laneSpan; l++) {
                long n = nextClear(l, q);
                if (n != q) {
                    q = n;
                    moved = true;
                }
            }
        }
        return q;
    }

    /** 位置 {@code p} 以降で、lane {@code lane} から {@code laneSpan} 本のどれかで埋まっている最初の位置（無ければ {@code Long#MAX_VALUE}）。 */
    private long nextUsed(int lane, int laneSpan, int p) {
        long best = Long.MAX_VALUE;
        for (int l = lane; l < lane + laneSpan; l++) best = Math.min(best, nextSet(l, p));
        return best;
    }

    private long nextClear(int lane, long p) {
        long[] w = lane < 0 ? null : lanes.get(lane);
        int i = (int) (p >>> 6);
        if (w == null || i >= w.length) return p;
        long word = ~w[i] & (-1L << (p & 63));
        visits++;
        while (word == 0) {
            if (++i >= w.length) return (long) i << 6;
            visits++;
            word = ~w[i];
        }
        return ((long) i << 6) + Long.numberOfTrailingZeros(word);
    }

    private long nextSet(int lane, long p) {
        long[] w = lane < 0 ? null : lanes.get(lane);
        int i = (int) (p >>> 6);
        if (w == null || i >= w.length) return Long.MAX_VALUE;
        long word = w[i] & (-1L << (p & 63));
        visits++;
        while (word == 0) {
            if (++i >= w.length) return Long.MAX_VALUE;
            visits++;
            word = w[i];
        }
        return ((long) i << 6) + Long.numberOfTrailingZeros(word);
    }

    /** {@code long} の鍵から {@code long[]} への開番地法の表（箱にした鍵を作らない）。 */
    private static final class Table {
        private long[] keys = new long[16];
        private long[][] vals = new long[16][];
        private int size;

        long[] get(long k) {
            int m = keys.length - 1;
            for (int i = slot(k, m); vals[i] != null; i = (i + 1) & m) if (keys[i] == k) return vals[i];
            return null;
        }

        void put(long k, long[] v) {
            int m = keys.length - 1;
            for (int i = slot(k, m); ; i = (i + 1) & m) {
                if (vals[i] == null) {
                    keys[i] = k;
                    vals[i] = v;
                    if (++size * 2 > keys.length) grow();
                    return;
                }
                if (keys[i] == k) {
                    vals[i] = v;
                    return;
                }
            }
        }

        private void grow() {
            long[] ok = keys;
            long[][] ov = vals;
            keys = new long[ok.length * 2];
            vals = new long[ok.length * 2][];
            size = 0;
            for (int i = 0; i < ok.length; i++) if (ov[i] != null) put(ok[i], ov[i]);
        }

        private static int slot(long k, int m) {
            long h = k * 0x9E3779B97F4A7C15L;
            return (int) (h ^ (h >>> 32)) & m;
        }
    }
}
