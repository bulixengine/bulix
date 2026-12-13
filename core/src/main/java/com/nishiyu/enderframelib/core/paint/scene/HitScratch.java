package com.nishiyu.enderframelib.core.paint.scene;

import java.util.ArrayList;
import java.util.List;

/**
 * 1 回の当たり判定・スクロールコンテナ列挙の作業用の値（M3b-3）。{@link SceneHitTest.Context} が予備を 1 つ持ち、
 * 同じ文脈（= 同じビュー）の次の問い合わせで使い回す。並行に呼ばれたときは新しく作るだけで共有しない
 * （静的状態・{@code ThreadLocal} は持たない）。
 */
final class HitScratch {
    final SceneHitTest.Context ctx;
    final PropertyTrees dyn;
    /** スクロールの木（層を置く式 {@link ScrollTree#place} の持ち主）と、その出力 {x, y, stickyDy}。 */
    final ScrollTree scroll;
    final float[] res3 = new float[3];
    double ptX, ptY;
    /** 変形の木から読む今の姿勢（{@link TransformTree#POSE}）と逆写像の出力。 */
    final float[] pose = new float[TransformTree.POSE];
    final double[] pt2 = new double[2];
    int[] visited;
    /**
     * 祖先の切り抜きの外を下りているか（M9-2 ①）: 通す列を受けた層（{@link SceneLayer#routes}）の切り抜きの外では、その層が通した流れの外の層だけを
     * 探しに下りる（道の層と主の自分・ほかの子孫は切り抜きの外なので当たらない）。通された層に入ったら偽に戻す。
     */
    boolean routesOnly;
    /**
     * 今たどっている層が受けた、祖先の基準の層の子の原点（{@link OofBases}。M9-2C）。子の枠を作る所で {@link #enterBases} が子へ渡す列に替え、
     * 子をたどり終えたら戻す。
     */
    OofBases bases;
    /** 補間が動いている節から根までの層（カリングで飛ばさない。M3b-4.26。{@link SceneHitTest.Context#movingNodes} から問いごとに引く）。 */
    MovingLayers moving = MovingLayers.NONE;
    /** z-index の回で集めた子。{@code [base, zSize)} を 1 回ぶんとして積み、終わったら {@code zSize = base} に戻す。 */
    private ZNode[] z = new ZNode[8];
    int zSize;
    private int zHigh;
    private SceneHit firstScroll;
    private ArrayList<SceneHit> moreScrolls;

    /** z-index の回で後から辿る子とその位置（使い回すので可変）。 */
    static final class ZNode {
        SceneLayer layer;
        float lx, ly, originX, originY, portX, portY, portW, portH;
        double px, py;
        /** 集めたときの {@link #routesOnly} と {@link #bases}。 */
        boolean routesOnly;
        OofBases bases;
    }

    HitScratch(SceneHitTest.Context ctx) {
        this.ctx = ctx;
        this.dyn = ctx.properties;
        this.scroll = dyn.scroll;
    }

    /** 問い合わせを終えた後に呼ぶ。scene を握り続けないよう参照を外す。 */
    void reset() {
        visited = null;
        moving = MovingLayers.NONE;
        routesOnly = false;
        bases = null;
        firstScroll = null;
        moreScrolls = null;
        for (int i = 0; i < zHigh; i++) {
            z[i].layer = null;
            z[i].bases = null;
        }
        zSize = 0;
        zHigh = 0;
    }

    void pushZ(SceneLayer layer, float lx, float ly, float originX, float originY,
               float portX, float portY, float portW, float portH, double px, double py) {
        if (zSize == z.length) z = java.util.Arrays.copyOf(z, z.length * 2);
        ZNode e = z[zSize];
        if (e == null) z[zSize] = e = new ZNode();
        e.layer = layer;
        e.lx = lx; e.ly = ly; e.originX = originX; e.originY = originY;
        e.portX = portX; e.portY = portY; e.portW = portW; e.portH = portH;
        e.px = px; e.py = py;
        e.routesOnly = routesOnly;
        e.bases = bases;
        if (++zSize > zHigh) zHigh = zSize;
    }

    /** 層 {@code l}（子の原点 {@code (ox, oy)}）の子へ渡す列に替え、前の列を返す（呼び手が子をたどり終えたら戻す）。 */
    OofBases enterBases(SceneLayer l, float ox, float oy) {
        OofBases before = bases;
        bases = OofBases.enter(l, ox, oy, before);
        return before;
    }

    ZNode z(int i) {
        return z[i];
    }

    /** {@code [from, to)} を重なりの順（{@link SceneLayer#compareStackOrder}）に安定に並べる（確保しない挿入ソート）。 */
    void sortZ(int from, int to) {
        for (int i = from + 1; i < to; i++) {
            ZNode e = z[i];
            int j = i - 1;
            while (j >= from && SceneLayer.compareStackOrder(z[j].layer, e.layer) > 0) {
                z[j + 1] = z[j];
                j--;
            }
            z[j + 1] = e;
        }
    }

    void addScrollHit(SceneHit h) {
        if (firstScroll == null) {
            firstScroll = h;
            return;
        }
        if (moreScrolls == null) {
            moreScrolls = new ArrayList<>(4);
            moreScrolls.add(firstScroll);
        }
        moreScrolls.add(h);
    }

    List<SceneHit> scrollResult() {
        return moreScrolls != null ? moreScrolls : firstScroll != null ? List.of(firstScroll) : List.of();
    }

    void countChunk() {
        if (visited != null && visited.length > 0) visited[0]++;
    }
}
