package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.OofBases;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.MovingLayers;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollTree;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.TransformTree;
import java.util.ArrayList;
import java.util.List;

/**
 * 1 回の当たり判定・スクロールコンテナ列挙の作業用の値（BX-197）。{@link SceneHitTest.Context} が予備を 1 つ持ち、
 * 同じ文脈（= 同じビュー）の次の問い合わせで使い回す。並行に呼ばれたときは新しく作るだけで共有しない
 * （静的状態・{@code ThreadLocal} は持たない）。
 */
final class HitScratch {
    /** 問う文脈と、その木（{@link #bind}。前の文脈から受け継いだ作業域は、問う前に今の文脈へ付け替える）。 */
    SceneHitTest.Context ctx;
    PropertyTrees dyn;
    /** 問うシーン（3D の窓に当たったとき、板の層をここから引く）と、問うた点。 */
    DisplayScene scene;
    double askedX, askedY;
    /** スクロールの木（層を置く式 {@link ScrollTree#place} の持ち主）と、その出力 {x, y, stickyDy}。 */
    ScrollTree scroll;
    final float[] res3 = new float[3];
    double ptX, ptY;
    /** 変形の木から読む今の姿勢（{@link TransformTree#POSE}）と逆写像の出力。 */
    final float[] pose = new float[TransformTree.POSE];
    /** 動く層の姿勢を引くときの、変形を掛け合わせる作業域（BX-329 ⑤。動く層があって初めて要るときに作る）。 */
    private io.github.bulixengine.core.l2_document.css.animation.PoseScratch poseScratch;
    final double[] pt2 = new double[2];
    int[] visited;
    /**
     * 今たどっている文脈の点が、受ける切り抜きの中か（BX-313D。{@link ClipScope}）: 子の並びを調べる間は親の子の切り抜き、子を調べる間はその子が
     * 受ける切り抜き（流れの子は親の子の切り抜き、流れの外の子は包含ブロックの層の子の切り抜き）。外の層は自分に当たらず、通す列を受けた層
     * （{@link SceneLayer#passesOof}）だけが外でも子孫へ下りる。以前は「通した層だけを探す」走査の例外 {@code routesOnly} だった。
     */
    boolean inside = true;
    /** 包含ブロックになれる祖先の層の子の切り抜きの中か（{@link ClipScope}。子の枠を作る所で {@link #enter} が足し、子をたどり終えたら戻す）。 */
    ClipScope scope;
    /** ホイールの的を集める問いか（自分の当たりの代わりにスクロールできる箱を集め、止まらない。BX-313D）。 */
    boolean scrollMode;
    /**
     * スクロールバーに当たった重ねの文脈のスクロールコンテナの、スクロールバーより上に描く最初の子（{@link ScrollbarOrder#firstEscaper}）と、
     * その子を調べ終えたら返すスクロールバーの当たり（BX-313D。無ければ null）。調べる間はカリングしない（{@link #noCull}。その子を必ず通る）。
     */
    SceneLayer barsSlot;
    SceneHit barsHit;
    boolean noCull;
    /**
     * 今たどっている層が受けた、祖先の基準の層の子の原点（{@link OofBases}。BX-313C）。子の枠を作る所で {@link #enterBases} が子へ渡す列に替え、
     * 子をたどり終えたら戻す。
     */
    OofBases bases;
    /** 補間が動いている節から根までの層（カリングで飛ばさない。BX-236。{@link SceneHitTest.Context#movingNodes} から問いごとに引く）。 */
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
        /** 集めたときの子の {@link #inside} と、{@link #scope}・{@link #bases}。 */
        boolean inside;
        ClipScope scope;
        OofBases bases;
    }

    HitScratch(SceneHitTest.Context ctx) {
        bind(ctx);
    }

    /** 文脈 {@code ctx} で問う（作業域は木に依らないので、文脈が替わっても使い回せる）。 */
    void bind(SceneHitTest.Context ctx) {
        this.ctx = ctx;
        this.dyn = ctx.properties;
        this.scroll = dyn.scroll;
    }

    /** シーン {@code scene} の点 {@code (x, y)} を問い始める。 */
    void ask(DisplayScene scene, double x, double y) {
        this.scene = scene;
        this.askedX = x;
        this.askedY = y;
    }

    /** 問い合わせを終えた後に呼ぶ。scene を握り続けないよう参照を外す。 */
    void reset() {
        scene = null;
        visited = null;
        moving = MovingLayers.NONE;
        inside = true;
        scope = null;
        scrollMode = false;
        barsSlot = null;
        barsHit = null;
        noCull = false;
        bases = null;
        firstScroll = null;
        moreScrolls = null;
        for (int i = 0; i < zHigh; i++) {
            z[i].layer = null;
            z[i].bases = null;
            z[i].scope = null;
        }
        zSize = 0;
        zHigh = 0;
    }

    void pushZ(SceneLayer layer, boolean layerInside, float lx, float ly, float originX, float originY,
               float portX, float portY, float portW, float portH, double px, double py) {
        if (zSize == z.length) z = java.util.Arrays.copyOf(z, z.length * 2);
        ZNode e = z[zSize];
        if (e == null) z[zSize] = e = new ZNode();
        e.layer = layer;
        e.lx = lx; e.ly = ly; e.originX = originX; e.originY = originY;
        e.portX = portX; e.portY = portY; e.portW = portW; e.portH = portH;
        e.px = px; e.py = py;
        e.inside = layerInside;
        e.scope = scope;
        e.bases = bases;
        if (++zSize > zHigh) zHigh = zSize;
    }

    /** 層 {@code l}（子の原点 {@code (ox, oy)}）の子へ渡す列に替え、前の列を返す（呼び手が子をたどり終えたら戻す）。 */
    OofBases enterBases(SceneLayer l, float ox, float oy) {
        OofBases before = bases;
        bases = OofBases.enter(l, ox, oy, before);
        return before;
    }

    /**
     * 層 {@code l}（子の原点 {@code (ox, oy)}）の子をたどる文脈に入る: 基準の列と包含ブロックの列を子へ渡す値に替え、子の並びの {@link #inside} を
     * {@code childrenInside} にする。前の値は呼び手が {@link #leave} で戻す。
     */
    void enter(SceneLayer l, float ox, float oy, boolean childrenInside) {
        bases = OofBases.enter(l, ox, oy, bases);
        scope = ClipScope.enter(l, childrenInside, scope);
        inside = childrenInside;
    }

    void leave(OofBases outerBases, ClipScope outerScope, boolean outerInside) {
        bases = outerBases;
        scope = outerScope;
        inside = outerInside;
    }

    /** 子 {@code c} の点が受ける切り抜きの中か（今の文脈は {@code c} の親の子の並び）。 */
    boolean insideOf(SceneLayer c) {
        return ClipScope.insideFor(c, inside, scope);
    }

    /** {@code c} がスクロールバーの位置の子なら、待っていたスクロールバーの当たりを返す（1 度だけ）。 */
    SceneHit barsAfter(SceneLayer c) {
        if (c != barsSlot || barsHit == null) return null;
        SceneHit h = barsHit;
        barsHit = null;
        return h;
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

    /** 変形の木の曲線を引く作業域（曲線が無ければ null。初めて要るときに作り、この作業用の値の間は使い回す）。 */
    io.github.bulixengine.core.l2_document.css.animation.PoseScratch poseScratch() {
        if (dyn.transform.motion().isEmpty()) return null;
        if (poseScratch == null) poseScratch = new io.github.bulixengine.core.l2_document.css.animation.PoseScratch();
        return poseScratch;
    }
}
