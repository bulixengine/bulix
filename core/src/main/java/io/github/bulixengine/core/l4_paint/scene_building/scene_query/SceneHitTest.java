package io.github.bulixengine.core.l4_paint.scene_building.scene_query;

import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.OofBases;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChildren;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneChunk;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.SceneLayer;
import io.github.bulixengine.core.l4_paint.scene_building.scene_layer.layer_parts.StackingKind;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.ViewportContent;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.ScrollTree;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;

import static io.github.bulixengine.core.l4_paint.scene_building.scene_query.SceneHitGeometry.*;

/**
 * 不変の {@link DisplayScene} と {@link PropertyTrees} に対する直接の当たり判定とホイールの的の列挙（BX-197。計画書 §3.4）。
 *
 * <p>描画 {@code SceneTraversal} と同じ決定元を後ろから読む（BX-313D）: z の段の順は {@link SceneLayer#compareStackOrder}、子が受ける切り抜きは
 * {@link ClipScope}（流れの外の子は包含ブロックの子の切り抜き）、スクロールバーの位置は {@link ScrollbarOrder}、位置は {@link ScrollTree#place}。
 * 入力に固有の判定（{@code pointer-events}・{@code inert}・不透明か・スクロールできるか）は候補を選ぶ所（{@link SceneHitGeometry#hitSelf}）だけで行う。</p>
 *
 * <p>CSS 2.2 付録 E の描画順の完全な逆順（手前から奥）で木を走査し、{@link SceneChildren#monotonicY} の二分探索による
 * {@code O(log(N/32))} チャンクカリングと {@link SceneChildren#unculledChunks} による動的境界（sticky・変形・
 * アニメーション・アンカー追従・Top Layer）の回収を行う。旧 {@code HitTestIndex} を置き換える。</p>
 */
public final class SceneHitTest {
    private SceneHitTest() { }

    /**
     * 当たり判定の入力コンテキスト（スレッドローカルや静的状態を持たない）。ビューが持ち回す前提で、作業用の値
     * （{@link HitScratch}）の予備を 1 つ持つ。並行に使われたときは予備を取れなかった側が新しく作る。カリングから外す層の列は、フレームの木の
     * 変形の木が持つ不変の値（{@code TransformTree#unculled}。BX-283）を読む（文脈は記憶を持たない）。
     */
    public static final class Context {
        public final PropertyTrees properties;
        public final Predicate<SceneLayer> accept;
        public final boolean allowCull;
        private final Scene3DSnapshots worlds;
        private final AtomicReference<HitScratch> spare = new AtomicReference<>();

        private Context(PropertyTrees properties, Predicate<SceneLayer> accept, boolean allowCull, Scene3DSnapshots worlds) {
            this.properties = properties;
            this.accept = accept;
            this.allowCull = allowCull;
            this.worlds = worlds;
        }

        public PropertyTrees properties() { return properties; }
        public Predicate<SceneLayer> accept() { return accept; }
        public boolean allowCull() { return allowCull; }
        /** フレームの 3D ワールドの写し（板の中を当てる。無ければ空）。 */
        Scene3DSnapshots worlds() { return worlds; }

        HitScratch acquire(int[] visited) {
            HitScratch s = spare.getAndSet(null);
            if (s == null) s = new HitScratch(this);
            else if (s.ctx != this) s.bind(this);
            s.visited = visited;
            return s;
        }

        void release(HitScratch s) {
            s.reset();
            spare.set(s);
        }

        public static Context of(PropertyTrees properties) {
            return new Context(properties, null, true, Scene3DSnapshots.EMPTY);
        }

        /** 文脈。曲線を持つ節から根まで（{@code properties} の {@code TransformTree#unculled}）はカリングで飛ばさない。 */
        public static Context of(PropertyTrees properties, Predicate<SceneLayer> accept, boolean allowCull) {
            return new Context(properties, accept, allowCull, Scene3DSnapshots.EMPTY);
        }

        /** 同上。3D の板の中も当てる（{@code worlds} はフレームの 3D ワールドの写し）。 */
        public static Context of(PropertyTrees properties, Predicate<SceneLayer> accept, boolean allowCull, Scene3DSnapshots worlds) {
            return new Context(properties, accept, allowCull, worlds);
        }

        /**
         * 同じビューの次のフレームの文脈: 前の文脈 {@code previous}（null 可）の予備の作業域を受け継ぐ（BX-353。作業域は木に依らない。スクロールの
         * たびに木が替わり、ポインタの下を問い直すたびに作業域を作り直していた）。{@code previous} の予備は取り上げる（前の文脈で問えば新しく作る）。
         */
        public static Context of(PropertyTrees properties, Predicate<SceneLayer> accept, boolean allowCull, Scene3DSnapshots worlds, Context previous) {
            Context c = new Context(properties, accept, allowCull, worlds);
            HitScratch old = previous != null ? previous.spare.getAndSet(null) : null;
            if (old != null) c.spare.set(old);
            return c;
        }
    }

    /** {@code ctx}（null 可）に、木が無ければシーンの根の大きさの静的な木を入れた文脈。 */
    private static Context effective(DisplayScene scene, Context ctx) {
        PropertyTrees dyn = PropertyTrees.orStatic(scene, ctx != null ? ctx.properties : null);
        if (ctx == null) return Context.of(dyn);
        return ctx.properties == dyn ? ctx : new Context(dyn, ctx.accept, ctx.allowCull, ctx.worlds);
    }

    /** 最前面の対話・遮蔽要素を探す。無ければ {@code null}。 */
    public static SceneHit hitTest(DisplayScene scene, Context ctx, double pixelX, double pixelY) {
        return hitTest(scene, ctx, pixelX, pixelY, null);
    }

    /** {@code visitedChunksOut}（長さ 1 の配列、null 可）へ、チャンク走査の訪問回数を記録する。 */
    public static SceneHit hitTest(DisplayScene scene, Context ctx, double pixelX, double pixelY, int[] visitedChunksOut) {
        if (scene == null || !Double.isFinite(pixelX) || !Double.isFinite(pixelY)) return null;
        Context effective = effective(scene, ctx);
        HitScratch s = effective.acquire(visitedChunksOut);
        try {
            s.moving = effective.properties.transform.unculled();
            return hitRoot(scene, pixelX, pixelY, s);
        } finally {
            effective.release(s);
        }
    }

    /** カリングを無効化した基準の線形走査（単体テストでカリングとの全点一致を検証する用）。 */
    public static SceneHit hitTestLinear(DisplayScene scene, Context ctx, double pixelX, double pixelY) {
        if (scene == null || !Double.isFinite(pixelX) || !Double.isFinite(pixelY)) return null;
        PropertyTrees dyn = PropertyTrees.orStatic(scene, ctx != null ? ctx.properties : null);
        Context linear = ctx != null
                ? (!ctx.allowCull && ctx.properties == dyn ? ctx : new Context(dyn, ctx.accept, false, ctx.worlds))
                : new Context(dyn, null, false, Scene3DSnapshots.EMPTY);
        HitScratch s = linear.acquire(null);
        try {
            return hitRoot(scene, pixelX, pixelY, s);
        } finally {
            linear.release(s);
        }
    }

    /** 点が対話・遮蔽要素の上にあるか。 */
    public static boolean isPointerOverUi(DisplayScene scene, Context ctx, double pixelX, double pixelY) {
        return hitTest(scene, ctx, pixelX, pixelY) != null;
    }

    /**
     * 点の下にあるスクロール可能なコンテナを手前から順に返す（ホイール配送用）。当たり判定と同じ走査（順・座標の逆変換・切り抜き）で、各層の自分の
     * 当たりの代わりにスクロールできる箱を集め、止まらない（BX-313D。以前は描く段を無視した子の逆順の別の走査だった）。
     */
    public static List<SceneHit> scrollContainersAt(DisplayScene scene, Context ctx, double pixelX, double pixelY) {
        if (scene == null || !Double.isFinite(pixelX) || !Double.isFinite(pixelY)) return List.of();
        Context effective = effective(scene, ctx);
        HitScratch s = effective.acquire(null);
        try {
            s.moving = effective.properties.transform.unculled();
            s.scrollMode = true;
            hitRoot(scene, pixelX, pixelY, s);
            return s.scrollResult();
        } finally {
            effective.release(s);
        }
    }

    /**
     * 画面座標 {@code (pixelX, pixelY)} を要素 {@code target} の局所座標に変換する。見つからなければ {@code null}。{@code number} は要素の節の
     * 番号（層の番号の範囲で部分木を絞る。0 なら絞らない）。
     */
    public static SceneHit localCoords(DisplayScene scene, Context ctx, HtmlNode target, int number, double pixelX, double pixelY) {
        if (scene == null || target == null) return null;
        Context effective = effective(scene, ctx);
        PropertyTrees dyn = effective.properties;
        HitScratch s = effective.acquire(null);
        try {
            s.moving = dyn.transform.unculled();
            s.ask(scene, pixelX, pixelY);
            return findLocalCoords(scene.root, 0f, 0f, 0f, 0f, 0f, 0f, dyn.viewportW(), dyn.viewportH(), pixelX, pixelY, target, number, s);
        } finally {
            effective.release(s);
        }
    }


    // ------------------------------------------------------------------
    // 逆スタッキング順走査（描く順のたどり SceneTraversal の完全な双対）
    // ------------------------------------------------------------------

    private static SceneHit hitRoot(DisplayScene scene, double px, double py, HitScratch s) {
        SceneLayer root = scene.root;
        s.ask(scene, px, py);
        if (root.def().role() == io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole.SCENE_PANEL) { // 3D の板の中（BX-213J。描く側と同じく重ねの文脈）
            return hitStacking(root, 0f, 0f, 0f, 0f, 0f, 0f, s.dyn.viewportW(), s.dyn.viewportH(), px, py, s);
        }
        toLayerSpace(root, 0f, 0f, px, py, s);
        double cpx = s.ptX, cpy = s.ptY;
        float cox = s.scroll.childOriginX(root, 0f, 0f);
        float coy = s.scroll.childOriginY(root, 0f, 0f);
        float pw = s.dyn.viewportW(), ph = s.dyn.viewportH();
        int kl = root.children.propagatedLayers;
        SceneHit h;
        // ビューポートのスクロールバーは全ての中身の上（描画と同じ。BX-356）
        if (root.wantsScrollbars() && scene.viewportScrollbars && (h = hitScrollbars(root, 0f, 0f, cpx, cpy, s)) != null) return h;
        s.enter(root, cox, coy, true); // 根の子の列（問いの終わりに reset が外す）
        if ((kl & SceneLayer.LAYER_AFTER) != 0 && (h = hitAfterPass(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, s)) != null) return h;
        if ((kl & SceneLayer.LAYER_HOIST) != 0 && (h = hitZPass(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, SceneLayer.LAYER_HOIST, s)) != null) return h;
        if ((kl & SceneLayer.LAYER_POSZ) != 0 && (h = hitZPass(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, SceneLayer.LAYER_POSZ, s)) != null) return h;
        if ((kl & SceneLayer.LAYER_POS0) != 0 && (h = hitPos0Pass(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, s)) != null) return h;
        if ((kl & SceneLayer.LAYER_INLINE) != 0 && (h = hitInlinesPass(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, s)) != null) return h;
        if ((kl & SceneLayer.LAYER_FLOAT) != 0 && (h = hitFloatsPass(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, s)) != null) return h;
        if ((kl & SceneLayer.LAYER_BLOCK) != 0 && (h = hitBlocksPass(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, s)) != null) return h;
        if ((kl & SceneLayer.LAYER_NEG) != 0 && (h = hitZPass(root, 0f, 0f, cox, coy, 0f, 0f, pw, ph, cpx, cpy, SceneLayer.LAYER_NEG, s)) != null) return h;
        return hitSelf(root, 0f, 0f, 0f, 0f, cpx, cpy, s); // 根はホイールの的の最後（ビューポート。BX-356。ふつうの当たりは無い）
    }

    /**
     * 重ねの文脈 {@code l}。自分が受ける切り抜きの外（{@link HitScratch#inside} が偽）なら、中を通る流れの外の層（{@link SceneLayer#passesOof}）だけを
     * 探す。スクロールバーは描く位置（{@link ScrollbarOrder}）で調べる: 上に描く子が無ければ最初、あればその子を調べた直後。
     */
    private static SceneHit hitStacking(SceneLayer l, float lx, float ly, float originX, float originY,
                                        float portX, float portY, float portW, float portH,
                                        double px, double py, HitScratch s) {
        boolean given = s.inside;
        if (!given && !l.passesOof()) return null;
        toLayerSpace(l, lx, ly, px, py, s);
        double cpx = s.ptX, cpy = s.ptY;
        boolean cut = clippedOut(l, lx, ly, cpx, cpy), self = given && !cut;
        // clip-path の外は自分にも子孫にも当たらない（BX-322 ⑥）。古い clip は切り抜きの列なので、受けない流れの外の子孫（固定配置）は当たる
        if (cut && !(l.cutsRect() && l.passesOof())) return null;
        if (!paintsValue(l)) {
            SceneHit h, bars = self && l.wantsScrollbars() ? hitScrollbars(l, lx, ly, cpx, cpy, s) : null;
            SceneLayer slot = bars != null ? ScrollbarOrder.firstEscaper(l) : null;
            if (bars != null && slot == null) return bars;
            boolean inner = self && withinChildClip(l, lx, ly, cpx, cpy);
            if (inner || l.passesOof()) {
                OofBases outerBases = s.bases;
                ClipScope outerScope = s.scope;
                SceneLayer outerSlot = s.barsSlot;
                SceneHit outerBars = s.barsHit;
                boolean outerNoCull = s.noCull;
                try {
                    int kl = l.children.propagatedLayers;
                    float cox = s.scroll.childOriginX(l, lx, originX);
                    float coy = s.scroll.childOriginY(l, ly, originY);
                    s.enter(l, cox, coy, inner);
                    if (slot != null) {
                        s.barsSlot = slot;
                        s.barsHit = bars;
                        s.noCull = true; // スクロールバーの位置の子を必ず通る
                    }
                    float npx = ScrollTree.childPortX(l, lx, portX);
                    float npy = ScrollTree.childPortY(l, ly, portY);
                    float npw = ScrollTree.childPortW(l, portW);
                    float nph = ScrollTree.childPortH(l, portH);
                    // 子の切り抜きの外では流れの段の子は当たらない（流れの外の層は配置の段と z の段にだけいる）
                    if (inner && (kl & SceneLayer.LAYER_AFTER) != 0 && (h = hitAfterPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s)) != null) return h;
                    if ((kl & SceneLayer.LAYER_POSZ) != 0 && (h = hitZPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, SceneLayer.LAYER_POSZ, s)) != null) return h;
                    if ((kl & SceneLayer.LAYER_POS0) != 0 && (h = hitPos0Pass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s)) != null) return h;
                    if (inner && (kl & SceneLayer.LAYER_INLINE) != 0 && (h = hitInlinesPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s)) != null) return h;
                    if (inner && (kl & SceneLayer.LAYER_FLOAT) != 0 && (h = hitFloatsPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s)) != null) return h;
                    if (inner && (kl & SceneLayer.LAYER_BLOCK) != 0 && (h = hitBlocksPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s)) != null) return h;
                    if ((kl & SceneLayer.LAYER_NEG) != 0 && (h = hitZPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, SceneLayer.LAYER_NEG, s)) != null) return h;
                    if (slot != null && s.barsHit == bars) return bars; // 位置の子を通らなかった（描く側も最後に描く）
                } finally {
                    s.leave(outerBases, outerScope, given);
                    s.barsSlot = outerSlot;
                    s.barsHit = outerBars;
                    s.noCull = outerNoCull;
                }
            }
        }
        return self ? hitSelf(l, lx, ly, originX, originY, cpx, cpy, s) : null;
    }

    private static SceneHit hitPlain(SceneLayer l, float lx, float ly, float originX, float originY,
                                     float portX, float portY, float portW, float portH,
                                     double px, double py, HitScratch s) {
        if (!s.inside) return null; // 受ける切り抜きの外: 自分の中身と流れの子孫は当たらない（配置の段の子孫は呼び手が探した）
        toLayerSpace(l, lx, ly, px, py, s);
        double cpx = s.ptX, cpy = s.ptY;
        if (clippedOut(l, lx, ly, cpx, cpy)) return null; // 古い clip の外
        SceneHit h;
        if (!paintsValue(l)) {
            if (l.wantsScrollbars() && (h = hitScrollbars(l, lx, ly, cpx, cpy, s)) != null) return h;
            if (withinChildClip(l, lx, ly, cpx, cpy)) {
                int kl = l.children.propagatedLayers;
                float cox = s.scroll.childOriginX(l, lx, originX);
                float coy = s.scroll.childOriginY(l, ly, originY);
                float npx = ScrollTree.childPortX(l, lx, portX);
                float npy = ScrollTree.childPortY(l, ly, portY);
                float npw = ScrollTree.childPortW(l, portW);
                float nph = ScrollTree.childPortH(l, portH);
                OofBases outerBases = s.enterBases(l, cox, coy);
                try {
                    if ((kl & SceneLayer.LAYER_AFTER) != 0 && (h = hitAfterPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s)) != null) return h;
                    if ((kl & SceneLayer.LAYER_INLINE) != 0 && (h = hitInlinesPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s)) != null) return h;
                    if ((kl & SceneLayer.LAYER_FLOAT) != 0 && (h = hitFloatsPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s)) != null) return h;
                    if ((kl & SceneLayer.LAYER_BLOCK) != 0 && (h = hitBlocksPass(l, lx, ly, cox, coy, npx, npy, npw, nph, cpx, cpy, s)) != null) return h;
                } finally {
                    s.bases = outerBases;
                }
            }
        }
        return hitSelf(l, lx, ly, originX, originY, cpx, cpy, s);
    }

    private static SceneHit hitZPass(SceneLayer root, float rx, float ry, float cox, float coy,
                                     float px, float py, float pw, float ph,
                                     double cpx, double cpy, int mask, HitScratch s) {
        if ((root.children.propagatedLayers & mask) == 0) return null;
        int base = s.zSize;
        collectZPass(root, rx, ry, cox, coy, px, py, pw, ph, cpx, cpy, mask, s);
        int end = s.zSize;
        if (end == base) return null;
        try {
            s.sortZ(base, end); // Top Layer の段も表示順に（BX-313A。以前は文書の順のまま）
            for (int i = end - 1; i >= base; i--) {
                HitScratch.ZNode e = s.z(i);
                OofBases outerBases = s.bases;
                ClipScope outerScope = s.scope;
                boolean outerInside = s.inside;
                s.bases = e.bases;
                s.scope = e.scope;
                s.inside = e.inside;
                SceneHit h;
                try {
                    h = hitStacking(e.layer, e.lx, e.ly, e.originX, e.originY, e.portX, e.portY, e.portW, e.portH, e.px, e.py, s);
                } finally {
                    s.leave(outerBases, outerScope, outerInside);
                }
                if (h == null) h = s.barsAfter(e.layer);
                if (h != null) return h;
            }
            return null;
        } finally {
            s.zSize = base;
        }
    }

    /** 容器 {@code container} の子孫の z の段 {@code mask} の重ねの文脈を集める（重ねの文脈でない子は下りる）。 */
    private static void collectZPass(SceneLayer container, float cx, float cy, float cox, float coy,
                                     float portX, float portY, float portW, float portH,
                                     double cpx, double cpy, int mask, HitScratch s) {
        SceneChildren sc = container.children;
        boolean hoistOnly = mask == SceneLayer.LAYER_HOIST; // Top Layer は祖先の切り抜きを受けない
        for (int k = 0; k < sc.chunks.length; k++) {
            SceneChunk chunk = sc.chunks[k];
            if ((chunk.propagatedLayers & mask) == 0) continue;
            float chx = sc.chunkX[k], chy = sc.chunkY[k];
            for (SceneLayer child : chunk.layers) {
                if ((child.propagatedLayers() & mask) == 0) continue;
                boolean ci = s.insideOf(child);
                if (!hoistOnly && !ci && !child.passesOof() && child != s.barsSlot) continue; // 受ける切り抜きの外（中を通る層も無い）
                s.scroll.place(container, cx, cy, cox, coy, portX, portY, portW, portH, chx, chy, child, s.bases, s.res3);
                float lx = s.res3[0], ly = s.res3[1];
                if (!isVisible(child, lx, ly, s.dyn)) continue;
                collectZChild(child, ci, lx, ly, cox + chx, coy + chy, portX, portY, portW, portH, cpx, cpy, mask, s);
            }
        }
    }

    /** 子 {@code child}（点が受ける切り抜きの中なら {@code ci}）を z の段に集めるか、重ねの文脈でなければ子孫の z の段を集めに下りる。 */
    private static void collectZChild(SceneLayer child, boolean ci, float lx, float ly, float cox, float coy,
                                      float portX, float portY, float portW, float portH,
                                      double cpx, double cpy, int mask, HitScratch s) {
        boolean hoistOnly = mask == SceneLayer.LAYER_HOIST;
        if (child.stackingKind() == StackingKind.STACKING) {
            boolean topLayer = child.isTopLayer();
            int z = child.zIndex();
            boolean matches = topLayer ? (mask & SceneLayer.LAYER_HOIST) != 0
                    : z < 0 ? (mask & SceneLayer.LAYER_NEG) != 0
                    : z > 0 && (mask & SceneLayer.LAYER_POSZ) != 0;
            if (matches) s.pushZ(child, ci, lx, ly, cox, coy, portX, portY, portW, portH, cpx, cpy);
            if (hoistOnly && !paintsValue(child) && (child.children.propagatedLayers & SceneLayer.LAYER_HOIST) != 0) {
                descendForZ(child, true, lx, ly, cox, coy, portX, portY, portW, portH, cpx, cpy, mask, s);
            }
        } else if (!paintsValue(child)) {
            toLayerSpace(child, lx, ly, cpx, cpy, s);
            boolean inner = hoistOnly || (ci && withinChildClip(child, lx, ly, s.ptX, s.ptY));
            if (inner || child.passesOof()) descendForZ(child, inner, lx, ly, cox, coy, portX, portY, portW, portH, cpx, cpy, mask, s);
        }
    }

    private static void descendForZ(SceneLayer child, boolean inner, float lx, float ly, float cox, float coy,
                                    float portX, float portY, float portW, float portH,
                                    double cpx, double cpy, int mask, HitScratch s) {
        toLayerSpace(child, lx, ly, cpx, cpy, s);
        double lpx = s.ptX, lpy = s.ptY;
        float ncox = s.scroll.childOriginX(child, lx, cox);
        float ncoy = s.scroll.childOriginY(child, ly, coy);
        float npx = ScrollTree.childPortX(child, lx, portX);
        float npy = ScrollTree.childPortY(child, ly, portY);
        float npw = ScrollTree.childPortW(child, portW);
        float nph = ScrollTree.childPortH(child, portH);
        OofBases outerBases = s.bases;
        ClipScope outerScope = s.scope;
        boolean outerInside = s.inside;
        s.enter(child, ncox, ncoy, inner);
        try {
            collectZPass(child, lx, ly, ncox, ncoy, npx, npy, npw, nph, lpx, lpy, mask, s);
        } finally {
            s.leave(outerBases, outerScope, outerInside);
        }
    }

    private static final int PASS_BLOCK = 0, PASS_FLOAT = 1, PASS_INLINE = 2, PASS_POS0 = 3, PASS_AFTER = 4;

    private static int maskForPass(int passKind) {
        return switch (passKind) {
            case PASS_BLOCK -> SceneLayer.LAYER_BLOCK;
            case PASS_FLOAT -> SceneLayer.LAYER_FLOAT;
            case PASS_INLINE -> SceneLayer.LAYER_INLINE;
            case PASS_POS0 -> SceneLayer.LAYER_POS0;
            default -> SceneLayer.LAYER_AFTER;
        };
    }

    private static SceneHit visitChildrenReverse(SceneLayer container, float cx, float cy, float cox, float coy,
                                                 float portX, float portY, float portW, float portH,
                                                 double cpx, double cpy, int passKind, HitScratch s) {
        SceneChildren sc = container.children;
        int n = sc.chunks.length;
        int mask = maskForPass(passKind);
        if (n == 0 || (sc.propagatedLayers & mask) == 0) return null;
        boolean cull = s.ctx.allowCull && container.isOrigin() && !s.noCull;
        // 根の子は数が少なく、ビューポートに留まる fixed の層（スクロールを引かない位置。ScrollTree#place）を含みうるので、並びを 1 つずつ見る（BX-356 ④）
        boolean root = container.stackingKind() == StackingKind.ROOT;
        double relX = cpx - cox, relY = cpy - coy;
        if (!cull || root || !sc.monotonicY || s.moving.contains(container)) { // 曲線を持つ節を含む並びは全部のチャンクを見る（BX-236・BX-283）
            for (int k = n - 1; k >= 0; k--) {
                SceneChunk c = sc.chunks[k];
                if (c.layers.length == 0 || (c.propagatedLayers & mask) == 0) continue;
                float chx = sc.chunkX[k], chy = sc.chunkY[k];
                if (cull && !c.hasDynamicBounds && !s.moving.contains(c) && !(root && pins(container, c)) && !chunkContains(c, chx, chy, relX, relY)) continue;
                SceneHit h = visitChunkLayersReverse(c, chx, chy, relX, relY, mask, cull, passKind,
                        container, cx, cy, cox, coy, portX, portY, portW, portH, cpx, cpy, s);
                if (h != null) return h;
            }
            return null;
        }
        int lo = sc.firstVisibleChunk((float) relY);
        int hi = sc.lastVisibleChunk((float) relY);
        int[] unc = sc.unculledChunks;
        int ui = unc.length - 1;
        int vi = hi;
        while (vi >= lo || ui >= 0) {
            int k;
            if (ui < 0) k = vi--;
            else if (vi < lo) k = unc[ui--];
            else {
                int u = unc[ui];
                if (u > vi) { k = u; ui--; }
                else if (u == vi) { k = vi--; ui--; }
                else k = vi--;
            }
            SceneChunk c = sc.chunks[k];
            if (c.layers.length == 0 || (c.propagatedLayers & mask) == 0) continue;
            float chx = sc.chunkX[k], chy = sc.chunkY[k];
            if (!c.hasDynamicBounds && (relX < chx + c.minX || relX > chx + c.maxX)) continue;
            SceneHit h = visitChunkLayersReverse(c, chx, chy, relX, relY, mask, true, passKind,
                    container, cx, cy, cox, coy, portX, portY, portW, portH, cpx, cpy, s);
            if (h != null) return h;
        }
        return null;
    }

    private static SceneHit visitChunkLayersReverse(SceneChunk c, float chx, float chy, double relX, double relY,
                                                    int mask, boolean cull, int passKind,
                                                    SceneLayer container, float cx, float cy, float cox, float coy,
                                                    float portX, float portY, float portW, float portH,
                                                    double cpx, double cpy, HitScratch s) {
        s.countChunk();
        SceneLayer[] ls = c.layers;
        for (int i = ls.length - 1; i >= 0; i--) {
            SceneLayer child = ls[i];
            if ((child.propagatedLayers() & mask) == 0) continue;
            SceneHit h = null;
            boolean ci = s.insideOf(child);
            boolean pinned = ViewportContent.pinned(container, container, child); // 根の子の留まる層はスクロールを引かない位置にある
            if ((ci || child.passesOof()) && !(cull && !pinned && culledOut(child, chx, chy, relX, relY, s))) { // 受ける切り抜きの外は中を通る層だけ
                s.scroll.place(container, cx, cy, cox, coy, portX, portY, portW, portH, chx, chy, child, s.bases, s.res3);
                float lx = s.res3[0], ly = s.res3[1];
                if (isVisible(child, lx, ly, s.dyn)) {
                    boolean outer = s.inside;
                    s.inside = ci;
                    float ox = cox + chx, oy = coy + chy; // 子の座標の原点（ScrollTree#childOriginX）
                    try {
                        h = switch (passKind) {
                            case PASS_BLOCK -> hitBlockChild(child, lx, ly, ox, oy, portX, portY, portW, portH, cpx, cpy, s);
                            case PASS_FLOAT -> hitFloatChild(child, lx, ly, ox, oy, portX, portY, portW, portH, cpx, cpy, s);
                            case PASS_INLINE -> hitInlineChild(child, lx, ly, ox, oy, portX, portY, portW, portH, cpx, cpy, s);
                            case PASS_POS0 -> hitPos0Child(child, lx, ly, ox, oy, portX, portY, portW, portH, cpx, cpy, s);
                            default -> hitAfterChild(child, lx, ly, ox, oy, portX, portY, portW, portH, cpx, cpy, s);
                        };
                    } finally {
                        s.inside = outer;
                    }
                }
            }
            if (h == null && passKind == PASS_POS0) h = s.barsAfter(child); // スクロールバーより上に描く最初の子の後（ScrollbarOrder）
            if (h != null) return h;
        }
        return null;
    }

    /** 動かない原点の層 {@code child} の包含矩形が点 {@code (relX, relY)}（並びの座標）を含まないか（カリング）。 */
    private static boolean culledOut(SceneLayer child, float chx, float chy, double relX, double relY, HitScratch s) {
        if (child.hasDynamicBounds() || s.moving.contains(child) || !child.isOrigin()
                || (child.isScrollContainer() && !(child.clipsX() && child.clipsY()))) return false;
        double lxRel = relX - chx - child.x, lyRel = relY - chy - child.y;
        return lxRel < child.boundsMinX || lxRel > child.boundsMaxX || lyRel < child.boundsMinY || lyRel > child.boundsMaxY;
    }

    /** 根 {@code root} の子のチャンク {@code c} がビューポートに留まる層を含むか。 */
    private static boolean pins(SceneLayer root, SceneChunk c) {
        for (SceneLayer l : c.layers) if (ViewportContent.pinned(root, root, l)) return true;
        return false;
    }

    private static boolean chunkContains(SceneChunk c, float cx, float cy, double relX, double relY) {
        return relX >= cx + c.minX && relX <= cx + c.maxX && relY >= cy + c.minY && relY <= cy + c.maxY;
    }

    /**
     * 子 {@code child}（その座標の原点 {@code lx}・{@code ly}、点は子の座標 {@code lpx}・{@code lpy}）の中へ下りて段 {@code pass} を当てる。
     * 子の原点と表示領域（{@link ScrollTree} の式）を求め、流れの外の基準へ子を入れ、戻ったら外の基準へ戻す。ブロック・浮動・行内・後描きの
     * 4 つの段が共有する（BX-357 C5。節ごとの作業配列は作らない）。重なりの段（{@code descendForZ}・{@code pos0Below}）は切り抜きの範囲も
     * 入れ替えて例外でも戻すので別に持つ。
     */
    private static SceneHit descendPass(SceneLayer child, float lx, float ly, float cox, float coy,
                                        float portX, float portY, float portW, float portH,
                                        double lpx, double lpy, int pass, HitScratch s) {
        float ncox = s.scroll.childOriginX(child, lx, cox);
        float ncoy = s.scroll.childOriginY(child, ly, coy);
        float npx = ScrollTree.childPortX(child, lx, portX);
        float npy = ScrollTree.childPortY(child, ly, portY);
        float npw = ScrollTree.childPortW(child, portW);
        float nph = ScrollTree.childPortH(child, portH);
        OofBases outerBases = s.enterBases(child, ncox, ncoy);
        SceneHit found = visitChildrenReverse(child, lx, ly, ncox, ncoy, npx, npy, npw, nph, lpx, lpy, pass, s);
        s.bases = outerBases;
        return found;
    }

    private static SceneHit hitBlocksPass(SceneLayer container, float cx, float cy, float cox, float coy,
                                          float portX, float portY, float portW, float portH,
                                          double cpx, double cpy, HitScratch s) {
        return visitChildrenReverse(container, cx, cy, cox, coy, portX, portY, portW, portH, cpx, cpy, PASS_BLOCK, s);
    }

    private static SceneHit hitBlockChild(SceneLayer child, float lx, float ly, float cox, float coy,
                                          float portX, float portY, float portW, float portH,
                                          double cpx, double cpy, HitScratch s) {
        StackingKind k = child.stackingKind();
        if (k == StackingKind.BLOCK) {
            toLayerSpace(child, lx, ly, cpx, cpy, s);
            double lpx = s.ptX, lpy = s.ptY;
            if (!paintsValue(child) && (child.children.propagatedLayers & SceneLayer.LAYER_BLOCK) != 0
                    && withinChildClip(child, lx, ly, lpx, lpy)) {
                SceneHit h = descendPass(child, lx, ly, cox, coy, portX, portY, portW, portH, lpx, lpy, PASS_BLOCK, s);
                if (h != null) return h;
            }
            return hitSelf(child, lx, ly, cox, coy, lpx, lpy, s);
        }
        if (k == StackingKind.INLINE && !paintsValue(child)
                && (child.children.propagatedLayers & SceneLayer.LAYER_BLOCK) != 0) {
            toLayerSpace(child, lx, ly, cpx, cpy, s);
            double lpx = s.ptX, lpy = s.ptY;
            if (withinChildClip(child, lx, ly, lpx, lpy)) {
                return hitBlocksPass(child, lx, ly, cox, coy, portX, portY, portW, portH, lpx, lpy, s);
            }
        }
        return null;
    }

    private static SceneHit hitFloatsPass(SceneLayer container, float cx, float cy, float cox, float coy,
                                          float portX, float portY, float portW, float portH,
                                          double cpx, double cpy, HitScratch s) {
        return visitChildrenReverse(container, cx, cy, cox, coy, portX, portY, portW, portH, cpx, cpy, PASS_FLOAT, s);
    }

    private static SceneHit hitFloatChild(SceneLayer child, float lx, float ly, float cox, float coy,
                                          float portX, float portY, float portW, float portH,
                                          double cpx, double cpy, HitScratch s) {
        StackingKind k = child.stackingKind();
        if (k == StackingKind.FLOAT) {
            return hitPlain(child, lx, ly, cox, coy, portX, portY, portW, portH, cpx, cpy, s);
        }
        if ((k == StackingKind.BLOCK || k == StackingKind.INLINE) && !paintsValue(child)) {
            toLayerSpace(child, lx, ly, cpx, cpy, s);
            double lpx = s.ptX, lpy = s.ptY;
            if (withinChildClip(child, lx, ly, lpx, lpy)) {
                SceneHit found = descendPass(child, lx, ly, cox, coy, portX, portY, portW, portH, lpx, lpy, PASS_FLOAT, s);
                return found;
            }
        }
        return null;
    }

    private static SceneHit hitInlinesPass(SceneLayer container, float cx, float cy, float cox, float coy,
                                           float portX, float portY, float portW, float portH,
                                           double cpx, double cpy, HitScratch s) {
        return visitChildrenReverse(container, cx, cy, cox, coy, portX, portY, portW, portH, cpx, cpy, PASS_INLINE, s);
    }

    private static SceneHit hitInlineChild(SceneLayer child, float lx, float ly, float cox, float coy,
                                           float portX, float portY, float portW, float portH,
                                           double cpx, double cpy, HitScratch s) {
        StackingKind k = child.stackingKind();
        if (k == StackingKind.ATOMIC) {
            return hitPlain(child, lx, ly, cox, coy, portX, portY, portW, portH, cpx, cpy, s);
        }
        if (k == StackingKind.INLINE) {
            toLayerSpace(child, lx, ly, cpx, cpy, s);
            double lpx = s.ptX, lpy = s.ptY;
            if (!paintsValue(child) && (child.children.propagatedLayers & SceneLayer.LAYER_INLINE) != 0
                    && withinChildClip(child, lx, ly, lpx, lpy)) {
                SceneHit h = hitInlinesPass(child, lx, ly, cox, coy, portX, portY, portW, portH, lpx, lpy, s);
                if (h != null) return h;
            }
            return hitSelf(child, lx, ly, cox, coy, lpx, lpy, s);
        }
        if (k == StackingKind.BLOCK && !paintsValue(child)) {
            toLayerSpace(child, lx, ly, cpx, cpy, s);
            double lpx = s.ptX, lpy = s.ptY;
            if (withinChildClip(child, lx, ly, lpx, lpy)) {
                SceneHit found = descendPass(child, lx, ly, cox, coy, portX, portY, portW, portH, lpx, lpy, PASS_INLINE, s);
                return found;
            }
        }
        return null;
    }

    private static SceneHit hitPos0Pass(SceneLayer container, float cx, float cy, float cox, float coy,
                                        float portX, float portY, float portW, float portH,
                                        double cpx, double cpy, HitScratch s) {
        return visitChildrenReverse(container, cx, cy, cox, coy, portX, portY, portW, portH, cpx, cpy, PASS_POS0, s);
    }

    private static SceneHit hitPos0Child(SceneLayer child, float lx, float ly, float cox, float coy,
                                         float portX, float portY, float portW, float portH,
                                         double cpx, double cpy, HitScratch s) {
        StackingKind k = child.stackingKind();
        if (k == StackingKind.STACKING) {
            if (!child.isTopLayer() && child.zIndex() == 0) {
                return hitStacking(child, lx, ly, cox, coy, portX, portY, portW, portH, cpx, cpy, s);
            }
            return null;
        }
        if (k == StackingKind.POSITIONED) {
            if (!paintsValue(child) && (child.children.propagatedLayers & SceneLayer.LAYER_POS0) != 0) {
                SceneHit h = pos0Below(child, lx, ly, cox, coy, portX, portY, portW, portH, cpx, cpy, s);
                if (h != null) return h;
            }
            return hitPlain(child, lx, ly, cox, coy, portX, portY, portW, portH, cpx, cpy, s);
        }
        return paintsValue(child) ? null : pos0Below(child, lx, ly, cox, coy, portX, portY, portW, portH, cpx, cpy, s);
    }

    /**
     * 層 {@code child} の子孫の配置の段（z-index の無い位置指定の箱）。子の切り抜きの外でも、中を通る流れの外の層があれば下りる（その層は包含ブロックの
     * 切り抜きを受ける。{@link ClipScope}）。
     */
    private static SceneHit pos0Below(SceneLayer child, float lx, float ly, float cox, float coy,
                                      float portX, float portY, float portW, float portH,
                                      double cpx, double cpy, HitScratch s) {
        toLayerSpace(child, lx, ly, cpx, cpy, s);
        double lpx = s.ptX, lpy = s.ptY;
        boolean inner = s.inside && withinChildClip(child, lx, ly, lpx, lpy);
        if (!inner && !child.passesOof()) return null;
        OofBases outerBases = s.bases;
        ClipScope outerScope = s.scope;
        boolean outerInside = s.inside;
        try {
            float ncox = s.scroll.childOriginX(child, lx, cox);
            float ncoy = s.scroll.childOriginY(child, ly, coy);
            float npx = ScrollTree.childPortX(child, lx, portX);
            float npy = ScrollTree.childPortY(child, ly, portY);
            float npw = ScrollTree.childPortW(child, portW);
            float nph = ScrollTree.childPortH(child, portH);
            s.enter(child, ncox, ncoy, inner);
            return hitPos0Pass(child, lx, ly, ncox, ncoy, npx, npy, npw, nph, lpx, lpy, s);
        } finally {
            s.leave(outerBases, outerScope, outerInside);
        }
    }

    private static SceneHit hitAfterPass(SceneLayer container, float cx, float cy, float cox, float coy,
                                         float portX, float portY, float portW, float portH,
                                         double cpx, double cpy, HitScratch s) {
        return visitChildrenReverse(container, cx, cy, cox, coy, portX, portY, portW, portH, cpx, cpy, PASS_AFTER, s);
    }

    private static SceneHit hitAfterChild(SceneLayer child, float lx, float ly, float cox, float coy,
                                          float portX, float portY, float portW, float portH,
                                          double cpx, double cpy, HitScratch s) {
        StackingKind k = child.stackingKind();
        if ((k == StackingKind.BLOCK || k == StackingKind.INLINE) && !paintsValue(child)) {
            toLayerSpace(child, lx, ly, cpx, cpy, s);
            double lpx = s.ptX, lpy = s.ptY;
            SceneHit h;
            if (child.wantsScrollbars() && (h = hitScrollbars(child, lx, ly, lpx, lpy, s)) != null) return h;
            if ((child.children.propagatedLayers & SceneLayer.LAYER_AFTER) != 0 && withinChildClip(child, lx, ly, lpx, lpy)) {
                SceneHit found = descendPass(child, lx, ly, cox, coy, portX, portY, portW, portH, lpx, lpy, PASS_AFTER, s);
                return found;
            }
        }
        return null;
    }
}
