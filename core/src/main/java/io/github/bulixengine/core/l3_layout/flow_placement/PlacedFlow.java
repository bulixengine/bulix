package io.github.bulixengine.core.l3_layout.flow_placement;

import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import java.util.Arrays;

/**
 * 器で組んだ断片の並び（列・行に置いた子の断片と位置。BX-309 ⑧）。1 つの塊の流れにする（塊は使い回さない）。断片化の器で区切ったなら、器ごとの
 * 塊にする（{@link #segment}）。
 */
public final class PlacedFlow {
    LayoutFragment[] f;

    public LayoutFragment[] f() { return f; }
    float[] x, y;

    public float[] y() { return y; }

    public float[] x() { return x; }
    int n;

    public int n() { return n; }

    public void n(int v) { n = v; }
    /** 器ごとの区切り: 2 つ目以降の器の最初の断片の番号と、その器の上端（内容ボックス基準）。 */
    private int[] segFirst;
    private float[] segTop;
    private int segs;

    public PlacedFlow(int cap) {
        f = new LayoutFragment[Math.max(1, cap)];
        x = new float[f.length];
        y = new float[f.length];
    }

    public void add(LayoutFragment frag, float px, float py) {
        if (n == f.length) {
            f = Arrays.copyOf(f, n * 2);
            x = Arrays.copyOf(x, n * 2);
            y = Arrays.copyOf(y, n * 2);
        }
        f[n] = frag;
        x[n] = px;
        y[n++] = LayoutUnit.snap(py);
    }

    /** 次の器を上端 {@code top}（内容ボックス基準）から始める（後で足す断片は次の塊に入る）。 */
    public void segment(float top) {
        if (segFirst == null) {
            segFirst = new int[4];
            segTop = new float[4];
        } else if (segs == segFirst.length) {
            segFirst = Arrays.copyOf(segFirst, segs * 2);
            segTop = Arrays.copyOf(segTop, segs * 2);
        }
        segFirst[segs] = n;
        segTop[segs++] = top;
    }

    /**
     * 内容ボックス基準の位置のまま流れにする（先頭の余白の相殺の補正は無い）。器で区切ったなら器ごとの塊にし、塊の中の位置は器の上端から。
     */
    public ChunkedFlow flow(ConstraintSpace space) {
        if (segs == 0) return new ChunkedFlow(new FlowChunk[]{chunk(space, 0, n, 0)}, new float[]{0});
        FlowChunk[] cs = new FlowChunk[segs + 1];
        float[] cy = new float[segs + 1];
        for (int k = 0; k <= segs; k++) {
            int a = k == 0 ? 0 : segFirst[k - 1], b = k == segs ? n : segFirst[k];
            cy[k] = k == 0 ? 0 : segTop[k - 1];
            cs[k] = chunk(space, a, b, cy[k]);
        }
        return new ChunkedFlow(cs, cy);
    }

    private FlowChunk chunk(ConstraintSpace space, int a, int b, float top) {
        float h = 0;
        float[] ys = new float[b - a];
        for (int i = a; i < b; i++) {
            ys[i - a] = y[i] - top;
            h = Math.max(h, ys[i - a] + f[i].height);
        }
        return new FlowChunk(space, Arrays.copyOfRange(f, a, b), Arrays.copyOfRange(x, a, b), ys, LayoutUnit.snap(h), null);
    }
}
