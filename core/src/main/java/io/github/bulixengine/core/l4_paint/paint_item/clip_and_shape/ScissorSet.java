package io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape;

import io.github.bulixengine.platform.gpu.GpuFrame;

/**
 * 描き直す範囲を、互いに重ならない {@link #MAX} 個までの矩形（GPU の鋏）にまとめる（BX-276。計画書 §3.5b）。以前は範囲の外接矩形 1 つで描いたので、
 * 動く部品がページに散ると、止まっている間の画素まで描き直していた（{@code animation_test.html} で面の 81%）。
 *
 * <p><b>規則</b>: 足した矩形と重なる塊は外接矩形へ合わせる（合わせた塊が別の塊と重なればそれも合わせる）。塊が {@link #MAX} 個あるときは、合わせて
 * 増える面積が最も小さい塊と合わせる。結果の和は足した矩形の和を覆い、塊は互いに重ならない（装置は描く命令を鋏の矩形ごとに繰り返すので、重なると
 * 同じ画素へ 2 度重ねる）。接するだけの塊は合わせない。鋏の形は RHI と同じ {@code {x, y, 幅, 高さ}} を並べた {@code int[]}（デバイス画素）。</p>
 *
 * <p>1 フレームの間だけ使い、スレッドセーフではない。</p>
 */
public final class ScissorSet {
    /** 塊の数の上限（RHI の鋏の矩形の数の上限と同じ）。 */
    public static final int MAX = GpuFrame.MAX_SCISSOR_RECTS;

    /** 塊の辺 {@code {x0, y0, x1, y1}} を {@link #n} 個。 */
    private final int[] e = new int[4 * MAX];
    private int n, width, height;

    /** 描画先の大きさを決めて空にする。 */
    public void reset(int w, int h) {
        n = 0;
        width = Math.max(0, w);
        height = Math.max(0, h);
    }

    /** 範囲 {@code [x0, x1) × [y0, y1)} を足す（描画先の外は切り、空なら何もしない）。 */
    public void add(int x0, int y0, int x1, int y1) {
        x0 = Math.max(0, x0);
        y0 = Math.max(0, y0);
        x1 = Math.min(width, x1);
        y1 = Math.min(height, y1);
        if (x1 <= x0 || y1 <= y0) return;
        while (true) {
            int hit = -1;
            for (int i = 0; i < n && hit < 0; i++) {
                int o = 4 * i;
                if (x0 < e[o + 2] && e[o] < x1 && y0 < e[o + 3] && e[o + 1] < y1) hit = i;
            }
            if (hit < 0 && n < MAX) {
                int o = 4 * n++;
                e[o] = x0;
                e[o + 1] = y0;
                e[o + 2] = x1;
                e[o + 3] = y1;
                return;
            }
            if (hit < 0) hit = cheapest(x0, y0, x1, y1);
            int o = 4 * hit;
            x0 = Math.min(x0, e[o]);
            y0 = Math.min(y0, e[o + 1]);
            x1 = Math.max(x1, e[o + 2]);
            y1 = Math.max(y1, e[o + 3]);
            remove(hit);
        }
    }

    /**
     * 辺を丸ごと共有して接する 2 つの塊（和がちょうど矩形になる）を合わせ、なくなるまで繰り返す（面積は変わらない。塊ごとに描く支度を繰り返す
     * 描画側が、横に並んだ塊にまたがる項目を塊の数だけ支度しないため。BX-313K）。
     */
    public void joinAligned() {
        for (boolean joined = true; joined; ) {
            joined = false;
            for (int i = 0; i < n && !joined; i++) {
                for (int j = i + 1; j < n && !joined; j++) {
                    int a = 4 * i, b = 4 * j;
                    boolean rows = e[a + 1] == e[b + 1] && e[a + 3] == e[b + 3] && (e[a + 2] == e[b] || e[b + 2] == e[a]);
                    boolean cols = e[a] == e[b] && e[a + 2] == e[b + 2] && (e[a + 3] == e[b + 1] || e[b + 3] == e[a + 1]);
                    if (!rows && !cols) continue;
                    e[a] = Math.min(e[a], e[b]);
                    e[a + 1] = Math.min(e[a + 1], e[b + 1]);
                    e[a + 2] = Math.max(e[a + 2], e[b + 2]);
                    e[a + 3] = Math.max(e[a + 3], e[b + 3]);
                    remove(j);
                    joined = true;
                }
            }
        }
    }

    /** 合わせて増える面積（外接矩形 − 塊 − 足す矩形）が最も小さい塊。 */
    private int cheapest(int x0, int y0, int x1, int y1) {
        int best = 0;
        long bestCost = Long.MAX_VALUE, mine = (long) (x1 - x0) * (y1 - y0);
        for (int i = 0; i < n; i++) {
            int o = 4 * i;
            long union = (long) (Math.max(x1, e[o + 2]) - Math.min(x0, e[o])) * (Math.max(y1, e[o + 3]) - Math.min(y0, e[o + 1]));
            long cost = union - mine - (long) (e[o + 2] - e[o]) * (e[o + 3] - e[o + 1]);
            if (cost < bestCost) {
                bestCost = cost;
                best = i;
            }
        }
        return best;
    }

    private void remove(int i) {
        n--;
        System.arraycopy(e, 4 * n, e, 4 * i, 4);
    }

    public boolean isEmpty() { return n == 0; }

    /** 塊の数。 */
    public int size() { return n; }

    /** 塊の面積の和（画素）。 */
    public long area() {
        long a = 0;
        for (int o = 0; o < 4 * n; o += 4) a += (long) (e[o + 2] - e[o]) * (e[o + 3] - e[o + 1]);
        return a;
    }

    /** {@code k} 番目の塊の辺 {@code x0}・{@code y0}・{@code x1}・{@code y1}。 */
    public int x0(int k) { return e[4 * k]; }

    public int y0(int k) { return e[4 * k + 1]; }

    public int x1(int k) { return e[4 * k + 2]; }

    public int y1(int k) { return e[4 * k + 3]; }

    /** 塊を RHI の鋏の形（{@code {x, y, 幅, 高さ}} を {@link #size} 個）で。 */
    public int[] toScissor() {
        int[] out = new int[4 * n];
        for (int o = 0; o < 4 * n; o += 4) {
            out[o] = e[o];
            out[o + 1] = e[o + 1];
            out[o + 2] = e[o + 2] - e[o];
            out[o + 3] = e[o + 3] - e[o + 1];
        }
        return out;
    }

    /** 鋏 {@code scissor} の矩形を {@code margin} 画素ずつ広げて描画先 {@code w}×{@code h} で切り、重なったものを合わせた鋏。 */
    public static int[] grow(int[] scissor, int margin, int w, int h) {
        ScissorSet s = new ScissorSet();
        s.reset(w, h);
        for (int o = 0; o + 3 < scissor.length; o += 4) {
            s.add(scissor[o] - margin, scissor[o + 1] - margin, scissor[o] + scissor[o + 2] + margin, scissor[o + 1] + scissor[o + 3] + margin);
        }
        return s.toScissor();
    }

    /**
     * 鋏 {@code scissor} と 1 つの矩形 {@code rect}（{@code {x, y, 幅, 高さ}}）の交わり（矩形ごとの交わりのうち空でないもの。互いに重ならないまま。
     * 何も交わらなければ長さ 0）。合わせて広げない（広げると鋏の外の、前のフレームの画素の上へ描いてしまう）。
     */
    public static int[] intersect(int[] scissor, int[] rect) {
        int[] out = new int[scissor.length];
        int m = 0;
        for (int o = 0; o + 3 < scissor.length; o += 4) {
            int x0 = Math.max(scissor[o], rect[0]), y0 = Math.max(scissor[o + 1], rect[1]);
            int x1 = Math.min(scissor[o] + scissor[o + 2], rect[0] + rect[2]), y1 = Math.min(scissor[o + 1] + scissor[o + 3], rect[1] + rect[3]);
            if (x1 <= x0 || y1 <= y0) continue;
            out[m++] = x0;
            out[m++] = y0;
            out[m++] = x1 - x0;
            out[m++] = y1 - y0;
        }
        return m == out.length ? out : java.util.Arrays.copyOf(out, m);
    }
}
