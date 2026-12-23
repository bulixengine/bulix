package io.github.bulixengine.core.paint;

import io.github.bulixengine.core.dom.element.ElementRole;
import io.github.bulixengine.core.layout.model.ScrollOffsets;
import io.github.bulixengine.core.paint.model.PaintItem;
import io.github.bulixengine.core.paint.model.ElementType;
import io.github.bulixengine.core.paint.scene.DisplayScene;
import io.github.bulixengine.core.paint.scene.DrawOps;
import io.github.bulixengine.core.paint.scene.LayerEffects;
import io.github.bulixengine.core.paint.scene.PropertyTrees;
import io.github.bulixengine.core.paint.scene.PlacedLayer;
import io.github.bulixengine.core.paint.scene.SceneChildren;
import io.github.bulixengine.core.paint.scene.SceneChunk;
import io.github.bulixengine.core.paint.scene.SceneLayer;
import io.github.bulixengine.core.paint.scene.ScrollLayering;
import io.github.bulixengine.core.paint.scene.StackingKind;

import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.Objects;

/**
 * 部分の描き直しの範囲（M3b-4b-3b。計画書 §3.4「M3b-4b の設計」）: 前のフレームと今のフレームの {@link DisplayScene} と動的な値
 * （スクロール量・ビューポート）から、絵が変わりうる範囲（CSS px のビューポート座標の矩形の和）を求める。表示項目の列を比べない。
 *
 * <p><b>求め方</b>: 2 つのシーンを根から対にしてたどり、{@link io.github.bulixengine.core.paint.scene.SceneEmitter} が使い回した層
 * （{@code ==}）で同じ位置のものは下りない。作り直した層は、位置・大きさ・変形・効果・切り抜きが同じなら自分の描画命令だけを比べて
 * 子へ下り（子は同一性・レイアウトの箱・節の順で対にする）、そうでなければ前後の部分木の範囲を丸ごと足す。消えた子・増えた子・
 * 描く順の入れ替わった子も部分木の範囲を足す。スクロール量の変わったコンテナは枠の範囲を丸ごと足す（中身は枠で切られる）。スクロールの中身の層に
 * なりうるコンテナは、中身の違いを今のスクロール量で並べてコンテナごとに別に持つ（{@link Rects#content}。M9-2K。走査器が層の範囲へ写す）。</p>
 *
 * <p>範囲は描画命令の矩形に、影のぼかし・文字の大きさの余白を足し、祖先の変形（回転は外接円）とフィルターの広がりで写した保守的な
 * 見積もり。全面になるのは: 初回・ビューポートの変化・文書のスクロール・アンカーの追従・{@code ::backdrop}・キャンバスの背景の変化・
 * せん断・入れ子の深すぎる部分木。補間（アニメーション）と外の事情で変わる項目は走査器が前の走査の記録から足す（{@code OutsideSceneRecord}。M3b-4.24a）。</p>
 *
 * <p><b>背景を読む効果</b>（{@code backdrop-filter}。M9-2I。以前はシーンのどこかにあれば全面）: 効果は貼る形の外もぼかしの届く幅だけ読み、範囲の外の
 * 画素は効果より上の中身も含む前のフレームの絵なので、効果を描き直すなら読む範囲をまるごと描き直す。足すのは、違いのある効果の新旧の読む範囲
 * （自分の描画を足すとき。祖先の両方向を切る箱の窓で切ってから広げる）と、動いた部分木・スクロールしたコンテナの中の、両方向を切る箱の下に
 * あって下りない効果の読む範囲（{@link #reads}。子孫に効果を持つ印 {@link SceneLayer#backdropBelow} の道だけを下りる）。変わらない効果の読む範囲に
 * 掛かる違いの広げは、走査器が前の走査の記録から足す（{@code BackdropRecord}）。</p>
 *
 * <p>覚えるのは前のフレームのシーンとスクロール量だけ（記憶の鍵ではなく、比べる相手）。スレッドセーフではない。</p>
 */
public final class SceneDamage {
    /** 描画命令の矩形に足す余白の最小（丸め・アンチエイリアスの縁。CSS px）。 */
    static final float PAD = DrawOps.INK_PAD;

    /** 描き直す範囲。全面（{@link #full}）か、CSS px の矩形の和。 */
    public static final class Rects {
        private float[] r = new float[32];
        private int n;
        private boolean full, everything;
        private String why;
        /** 今のシーンの、スクロール量の変わったコンテナとその祖先の層（M9-2F。保つ層の中でスクロールしたかを走査器が引く）。 */
        public final ScrolledLayers scrolled = new ScrolledLayers();
        /** スクロールの中身の層になりうるコンテナごとの、中身の違いの範囲（M9-2K。{@link ScrolledContent}）。 */
        public final ScrolledContent content = new ScrolledContent();

        public void clear() { n = 0; full = false; everything = false; why = null; scrolled.clear(); content.clear(); }
        /** 全面にする（{@code why} は診断用の理由）。保つ層の中身は層ごとの範囲で決める（M3g）。 */
        public void setFull(String why) { if (!full) this.why = why; full = true; n = 0; }
        /**
         * 全面にし、保つ層の中身も全部描き直す（フレームの単位の理由: 差分描画を切った・利用者の平行移動・除く節・準備していない。M3g-3）。
         * シーンの違いの途中で全面にした理由（ビューポート・文書のスクロールほか）は根の段だけで、層の中身の違いは層の実体の違いが表す。
         */
        public void setEverything(String why) { setFull(why); everything = true; }
        public boolean full() { return full; }
        /** {@link #setEverything} で全面にしたか。 */
        public boolean everything() { return everything; }
        /** 全面にした理由（診断用。全面でなければ null）。 */
        public String fullReason() { return why; }
        public int size() { return n; }
        public boolean isEmpty() { return !full && n == 0; }
        public float x0(int i) { return r[i * 4]; }
        public float y0(int i) { return r[i * 4 + 1]; }
        public float x1(int i) { return r[i * 4 + 2]; }
        public float y1(int i) { return r[i * 4 + 3]; }

        /** 矩形を足す（空・非有限は捨てる。非有限は全面にする）。 */
        public void add(float x0, float y0, float x1, float y1) {
            if (full) return;
            if (!Float.isFinite(x0) || !Float.isFinite(y0) || !Float.isFinite(x1) || !Float.isFinite(y1)) { setFull("non-finite"); return; }
            if (x1 <= x0 || y1 <= y0) return;
            if (n * 4 == r.length) r = Arrays.copyOf(r, r.length * 2);
            int b = n++ * 4;
            r[b] = x0; r[b + 1] = y0; r[b + 2] = x1; r[b + 3] = y1;
        }

        /** 点（画素の中心 {@code (px, py)}）が範囲に入るか。 */
        public boolean covers(float px, float py) {
            if (full) return true;
            for (int i = 0, b = 0; i < n; i++, b += 4) {
                if (px >= r[b] && px < r[b + 2] && py >= r[b + 1] && py < r[b + 3]) return true;
            }
            return false;
        }

        /** 矩形と交わるか。 */
        public boolean intersects(float x0, float y0, float x1, float y1) {
            if (full) return true;
            for (int i = 0, b = 0; i < n; i++, b += 4) {
                if (x1 > r[b] && x0 < r[b + 2] && y1 > r[b + 1] && y0 < r[b + 3]) return true;
            }
            return false;
        }

        /** 外接矩形 {@code {x0, y0, x1, y1}}（空なら null）。 */
        public float[] bounds() {
            if (n == 0) return null;
            float x0 = Float.POSITIVE_INFINITY, y0 = x0, x1 = Float.NEGATIVE_INFINITY, y1 = x1;
            for (int i = 0, b = 0; i < n; i++, b += 4) {
                x0 = Math.min(x0, r[b]); y0 = Math.min(y0, r[b + 1]); x1 = Math.max(x1, r[b + 2]); y1 = Math.max(y1, r[b + 3]);
            }
            return new float[]{x0, y0, x1, y1};
        }
    }

    private DisplayScene prevScene;
    private PropertyTrees prevDyn;
    private ScrollOffsets prevScroll = ScrollOffsets.EMPTY;
    private final Rects result = new Rects();
    /** 範囲を足す先（ふだんは {@link #result}。スクロールの中身を比べる間はコンテナの入れ物。{@link #content}）。 */
    private Rects out = result;
    private final ScrollChanges scrolled = new ScrollChanges();
    private final DamageChain chain = new DamageChain();
    /** 層の命令を読むカーソル（使い回す）。 */
    private final DrawOps.Cursor cursor = new DrawOps.Cursor();
    /** たどっている間の前（{@code a} の側）と今（{@code b} の側）の動的な値。 */
    private PropertyTrees dynA, dynB;
    private int depth;
    /** 診断用: 下りた対の数（前のフレームの使い回しで飛ばした部分木は数えない）。 */
    private long visitedPairs;
    /** 診断用: 前と同じ位置の同じチャンクで、中へ下りずに飛ばした数。 */
    private long skippedChunks;

    /** 前のフレームを忘れる（次は全面）。 */
    public void reset() {
        prevScene = null;
        prevDyn = null;
        prevScroll = ScrollOffsets.EMPTY;
    }

    public long visitedPairs() { return visitedPairs; }

    public long skippedChunks() { return skippedChunks; }

    /**
     * 前に渡したフレームから、{@code scene} と {@code dyn} のフレームまでに描き直す範囲を返し、今のフレームを覚える。返す値は次の呼び出しまで有効。
     */
    public Rects next(DisplayScene scene, PropertyTrees dyn) {
        Objects.requireNonNull(scene, "scene");
        PropertyTrees cur = PropertyTrees.orStatic(scene, dyn);
        ScrollOffsets curScroll = cur.scroll.offsets(); // フレームの値の不変の写し（M4-5a。以前はフレームごとにライブの表を写していた）
        result.clear();
        out = result;
        try {
            compute(scene, cur, curScroll);
        } finally {
            out = result;
            scrolled.clear();
            chain.n = 0;
            depth = 0;
            prevScene = scene;
            prevScroll = curScroll;
            prevDyn = cur; // 不変の値なので、そのまま覚える
        }
        return result;
    }

    private void compute(DisplayScene scene, PropertyTrees cur, ScrollOffsets curScroll) {
        boolean local = prevScene == null || scrolled.collect(scene, prevScene, curScroll, prevScroll);
        if (!scrolled.isEmpty()) scrolled.markLayers(scene, out.scrolled); // 根が全面でも、保つ層の中のスクロールは層の範囲に要る（M9-2F）
        if (prevScene == null || prevDyn.viewportW() != cur.viewportW() || prevDyn.viewportH() != cur.viewportH()
                || prevScene.viewportScrollbars != scene.viewportScrollbars) { out.setFull("first-or-viewport"); return; }
        if (!local) { out.setFull("document-scroll-or-anchor"); return; }
        if (prevScene == scene && scrolled.isEmpty()) return;
        if (!scrolled.isEmpty()) {
            scrolled.markPaths(prevScene);
            scrolled.markPaths(scene);
        }
        SceneLayer prevCanvas = isRoot(prevScene.root) ? PaintSupport.canvasBackgroundSource(prevScene.root) : null;
        SceneLayer curCanvas = isRoot(scene.root) ? PaintSupport.canvasBackgroundSource(scene.root) : null;
        if ((prevCanvas == null) != (curCanvas == null) || (prevCanvas != null && (prevCanvas.style.typed().visual != curCanvas.style.typed().visual
                || prevCanvas.style.typed().backgroundColor() != curCanvas.style.typed().backgroundColor()))) { // 塗る色は currentcolor を解いた値（M9-1 ⑥）
            out.setFull("canvas-background");
            return;
        }
        if (curCanvas != null && !PaintSupport.sameCanvasImages(PaintSupport.rootElement(prevScene.root), PaintSupport.rootElement(scene.root),
                prevCanvas, curCanvas)) { // キャンバスの全面に敷く画像の基準の箱・画像が変わった（M9-3B ②）
            out.setFull("canvas-background-images");
            return;
        }
        this.dynA = prevDyn;
        this.dynB = cur;
        try {
            diff(PlacedLayer.root(prevScene.root, prevDyn), PlacedLayer.root(scene.root, cur), null);
        } finally {
            this.dynA = null;
            this.dynB = null;
        }
    }

    /** 3D の板（P6c）か: 2D には描かないので、中の違いは画面を汚さない（板を根にしたシーンの比較では、根は祖先を持たない）。 */
    private boolean inPanel(SceneLayer l) { return chain.n > 0 && l.def.role() == ElementRole.SCENE_PANEL; }

    private static boolean isRoot(SceneLayer l) {
        return l.def.role() == ElementRole.DOCUMENT;
    }

    // ---- 対にしてたどる ----

    /**
     * 対にした箱 {@code a}（前）・{@code b}（今）の違いを足す。鎖は {@code b} の祖先のもの（同じ枠の対だけが下りるので前も同じ）。
     * {@code window} は祖先の両方向を切るコンテナの窓（{@link LayerFrames#windowFor}。無ければ null）で、窓の外のチャンクは対にしない。
     */
    private void diff(PlacedLayer a, PlacedLayer b, float[] window) {
        if (out.full) return;
        visitedPairs++;
        SceneLayer la = a.layer, lb = b.layer;
        if (inPanel(lb)) return;
        // 使い回した層が同じ位置: 部分木ごと同じ（スクロール量の変わったコンテナを含む部分木だけは、そこまで下りる）
        if (la == lb && a.x == b.x && a.y == b.y && !scrolled.onPath(lb)) return;
        if (!LayerFrames.sameFrame(a, b)) {
            subtree(a, dynA, window);
            subtree(b, dynB, window);
            return;
        }
        int mark = chain.n;
        try {
            push(b);
            boolean scrolledHere = lb.isScrollContainer() && scrolled.scrolled(lb.node);
            if (scrolledHere) {
                if ((lb.propagatedLayers & SceneLayer.LAYER_HOIST) != 0) { out.setFull("hoisted-in-scroller"); return; }
                if (!la.clipsDescendants() || !lb.clipsDescendants()) { // 片方の軸だけ切る・通した流れの外の層: 中身が枠の外へはみ出す
                    subtree(a, dynA, window);
                    subtree(b, dynB, window);
                    return;
                }
                own(a, window);
                own(b, window);
                box(b); // 中身は枠で切られる: 枠を丸ごと描き直す
                float[] inner = LayerFrames.windowFor(b, window);
                reads(a, dynA, inner); // 中の効果が動いた: 枠の外まで読む範囲（M9-2I）
                reads(b, dynB, inner);
                if (a.x == b.x && a.y == b.y) content(a, b, true); // 中身の層の範囲（今のスクロール量で比べる。M9-2K）
                return;
            }
            if (la != lb && ownDiffers(la, lb)) {
                own(a, window);
                own(b, window);
            } else if (la != lb && (la.scrollWidth != lb.scrollWidth || la.scrollHeight != lb.scrollHeight)) {
                scrollbars(a); // スクロールできる範囲だけが変わった: つまみの大きさと位置が変わる（溝の帯）
                scrollbars(b);
            }
            if (la.children != lb.children || scrolled.onPath(lb)) {
                float[] inner = LayerFrames.windowFor(b, window);
                Rects c = (dynB.scroll.scrollX(lb) != 0f || dynB.scroll.scrollY(lb) != 0f) && ScrollLayering.eligible(lb)
                        ? content(a, b, false) : null; // 中身の層になりうる: 中身の違いを層の範囲にも残す（M9-2K）
                if (c != null) copyInto(c, chain.n == 0 ? inner : null);
                else children(a, b, inner);
            }
        } finally {
            chain.n = mark;
        }
    }

    /**
     * 子を対にする: 同じ層 → 同じレイアウトの箱 → 同じ節。対にならない子・描く順の入れ替わった子は部分木を足す。
     * 前と同じ位置の同じチャンク（{@code ==}。{@code SceneEmitter} が使い回したもの）は、中の層が全部自分と同じ位置で対になり違いが
     * 無いので下りない（スクロール量の変わったコンテナへの道の層を含むチャンクは下りる）。親が同じ位置（{@link LayerFrames#sameFrame}）で、
     * 原点の箱のスクロールが変わっていない（変わったコンテナは {@link #diff} が中へ下りない）ので、チャンクの中の子の位置も前と同じ。
     * 子を対にする表は、違うチャンクがあるときだけ作る。違うチャンクでも子は前と同じ順に並ぶことが多い（段組の列は毎フレーム新しいチャンクに
     * なるが、中の段落の層は同じ順に並ぶ）ので、子ごとに先に前の側の次の子（最後に対にした子の次）が同じ層・同じ箱・同じ節かを見て、外れたときだけ表を作る。
     *
     * <p><b>窓の外のチャンクは対にしない</b>（M3b-4.29。決定 Y）: 祖先の両方向を切るコンテナの窓 {@code window} があれば、前と今のどちらでも
     * 包含矩形（塗る範囲）が窓の外のチャンクは、中の子が見えない（前も今も）ので、対にも表にも入れない。窓の中の子の相手が窓の外のチャンクに
     * あれば、相手の無い子として部分木を足す（保守的）。費用は窓にかかるチャンクに比例する（以前は中身の伸びたコンテナを枠ごと足して下りず、
     * 範囲をつまみの帯に絞ると、窓の外でずれた子を全部対にしていた）。</p>
     */
    private void children(PlacedLayer a, PlacedLayer b, float[] window) {
        SceneChildren ac = a.layer.children, bc = b.layer.children;
        int an = ac.size;
        int[] aBase = new int[ac.chunks.length + 1];
        for (int k = 0; k < ac.chunks.length; k++) aBase[k + 1] = aBase[k] + ac.chunks[k].layers.length;
        boolean[] aSeen = window == null ? null : new boolean[ac.chunks.length];
        if (aSeen != null) for (int k = 0; k < ac.chunks.length; k++) aSeen[k] = !outside(a, ac, k, dynA, window);
        boolean[] used = new boolean[an];
        Index ix = null;
        int lastMatched = -1;
        for (int k = 0; k < bc.chunks.length && !out.full; k++) {
            SceneChunk ck = bc.chunks[k];
            if (k < ac.chunks.length && ac.chunks[k] == ck && ac.chunkX[k] == bc.chunkX[k] && ac.chunkY[k] == bc.chunkY[k]
                    && aBase[k] > lastMatched && unusedRange(used, aBase[k], aBase[k + 1]) && !scrolled.onPathIn(ck)) {
                for (int i = aBase[k]; i < aBase[k + 1]; i++) used[i] = true;
                if (aBase[k + 1] > aBase[k]) lastMatched = aBase[k + 1] - 1;
                skippedChunks++;
                continue;
            }
            if (window != null && outside(b, bc, k, dynB, window)) { // 今は見えない（前の子の跡は前の側の窓の中のチャンクが足す）
                skippedChunks++;
                continue;
            }
            for (SceneLayer l : ck.layers) {
                if (out.full) return;
                PlacedLayer nb = b.child(l, bc.chunkX[k], bc.chunkY[k], dynB);
                int i = next(ac, aBase, aSeen, used, lastMatched, l);
                if (i < 0 && ix == null) ix = Index.of(ac, aBase, aSeen);
                if (i < 0) i = take(ix.byLayer, l, used);
                if (i < 0 && l.frag != null && l.frag.box != null) i = take(ix.byBox, l.frag.box, used);
                if (i < 0 && l.node != null && !l.anonymous()) i = take(ix.byNode, l.node, used);
                if (i < 0) {
                    subtree(nb, dynB, window);
                    continue;
                }
                used[i] = true;
                PlacedLayer na = childAt(a, aBase, i);
                if (i < lastMatched) { // 描く順が入れ替わった（重なりの順が変わりうる）
                    subtree(na, dynA, window);
                    subtree(nb, dynB, window);
                    continue;
                }
                lastMatched = i;
                diff(na, nb, LayerFrames.windowOfChild(l, window));
            }
        }
        for (int k = 0; k < ac.chunks.length && !out.full; k++) {
            if (aSeen != null && !aSeen[k]) continue; // 前も見えなかった
            for (int i = aBase[k]; i < aBase[k + 1] && !out.full; i++) if (!used[i]) subtree(childAt(a, aBase, i), dynA, window);
        }
    }

    /**
     * 原点の箱 {@code p} の子の {@code k} 番目のチャンクの包含矩形（塗る範囲）が、窓 {@code window} の外か（根の子は外としない）。包含矩形が塗る位置を表さないチャンク
     * （{@code hasDynamicBounds}・sticky・アンカーの追従を持つもの）とスクロール量の変わったコンテナへの道を含むチャンクは外としない。
     */
    private boolean outside(PlacedLayer p, SceneChildren sc, int k, PropertyTrees dyn, float[] window) {
        // 根の子のチャンクは数が少なく、ビューポートに留まる fixed の層（スクロールを引かない位置）を含みうるので窓で切らない（M8-23 ④）
        if (!p.layer.isOrigin() || p.layer.stackingKind == StackingKind.ROOT) return false;
        SceneChunk c = sc.chunks[k];
        if (c.layers.length == 0 || c.hasDynamicBounds || c.anchoredBelow || (c.stickyDescendants != null && c.stickyDescendants.length > 0) || scrolled.onPathIn(c)) return false;
        float bx = p.x, by = p.y;
        if (p.layer.isScrollContainer()) {
            bx -= dyn.scroll.scrollX(p.layer);
            by -= dyn.scroll.scrollY(p.layer);
        }
        bx += sc.chunkX[k];
        by += sc.chunkY[k];
        return bx + c.maxX < window[0] || bx + c.minX > window[2] || by + c.maxY < window[1] || by + c.minY > window[3];
    }

    private static boolean unusedRange(boolean[] used, int from, int to) {
        for (int i = from; i < to; i++) if (used[i]) return false;
        return true;
    }

    /**
     * スクロールの中身の層になりうるコンテナ {@code b}（前は {@code a}。同じ位置）の中身の違いを、コンテナの入れ物（{@link ScrolledContent}）へ
     * 書く（M9-2K）。窓はコンテナの枠とビューポートを広げた所まで（中身の層の窓を含む。祖先が変形すれば窓を外す）。{@code atNow} なら前の中身も
     * 今のスクロール量で並べる（コンテナがスクロールしたフレーム。中のスクロールが変われば層は全部を描き直す）。全面になれば覚えず null。
     */
    private Rects content(PlacedLayer a, PlacedLayer b, boolean atNow) {
        SceneLayer c = b.layer;
        Rects bucket = result.content.begin(c);
        float[] box = LayerFrames.windowFor(b, null);
        float[] window = chain.n > 0 ? null : ScrolledContent.grown(new float[]{box[0], box[1],
                Math.max(box[2], dynB.viewportW()), Math.max(box[3], dynB.viewportH())});
        Rects outer = out;
        PropertyTrees was = dynA;
        out = bucket;
        if (atNow) dynA = dynB;
        try {
            children(a, b, window);
        } finally {
            out = outer;
            dynA = was;
        }
        if (bucket.full()) {
            result.content.drop(c);
            return null;
        }
        return bucket;
    }

    /** 中身の違い {@code c} を今の範囲へ足す（{@code clip}〈コンテナの子の窓〉があれば切る。中身はコンテナの枠の外に見えない）。 */
    private void copyInto(Rects c, float[] clip) {
        for (int i = 0, n = c.size(); i < n; i++) {
            float x0 = c.x0(i), y0 = c.y0(i), x1 = c.x1(i), y1 = c.y1(i);
            if (clip != null) {
                x0 = Math.max(x0, clip[0]);
                y0 = Math.max(y0, clip[1]);
                x1 = Math.min(x1, clip[2]);
                y1 = Math.min(y1, clip[3]);
            }
            out.add(x0, y0, x1, y1);
        }
    }

    /** 前の側の {@code i} 番目の子の置き場所。 */
    private PlacedLayer childAt(PlacedLayer a, int[] aBase, int i) {
        SceneChildren ac = a.layer.children;
        int k = 0;
        while (aBase[k + 1] <= i) k++;
        return a.child(ac.chunks[k].layers[i - aBase[k]], ac.chunkX[k], ac.chunkY[k], dynA);
    }

    /** 前の側の子を対にする表: 層 → 番号・箱 → 番号・節 → 番号（窓の外のチャンクの子は入れない）。 */
    private record Index(IdentityHashMap<Object, Integer> byLayer, IdentityHashMap<Object, Integer> byBox, IdentityHashMap<Object, Integer> byNode) {
        static Index of(SceneChildren ac, int[] aBase, boolean[] aSeen) {
            int size = 0;
            for (int ak = 0; ak < ac.chunks.length; ak++) if (aSeen == null || aSeen[ak]) size += ac.chunks[ak].layers.length;
            Index x = new Index(new IdentityHashMap<>(size * 2), new IdentityHashMap<>(size * 2), new IdentityHashMap<>(size * 2));
            for (int ak = 0; ak < ac.chunks.length; ak++) {
                if (aSeen != null && !aSeen[ak]) continue;
                int i = aBase[ak];
                for (SceneLayer l : ac.chunks[ak].layers) {
                    x.byLayer.putIfAbsent(l, i);
                    if (l.frag != null && l.frag.box != null) x.byBox.putIfAbsent(l.frag.box, i);
                    if (l.node != null && !l.anonymous()) x.byNode.putIfAbsent(l.node, i);
                    i++;
                }
            }
            return x;
        }
    }

    /**
     * 前の側の次の子（{@code lastMatched} の次の番号）が今の子 {@code l} と同じ層・同じ箱・同じ節のどれかなら、その番号（違えば -1。窓の外のチャンクの子は対に
     * しない）。前と同じ順に並ぶ子は表を作らずに対にする。
     */
    private static int next(SceneChildren ac, int[] aBase, boolean[] aSeen, boolean[] used, int lastMatched, SceneLayer l) {
        int g = lastMatched + 1;
        if (g >= used.length || used[g]) return -1;
        int k = 0;
        while (aBase[k + 1] <= g) k++;
        if (aSeen != null && !aSeen[k]) return -1;
        SceneLayer al = ac.chunks[k].layers[g - aBase[k]];
        if (al == l) return g;
        if (l.frag != null && l.frag.box != null && al.frag != null && al.frag.box == l.frag.box) return g;
        return l.node != null && !l.anonymous() && al.node == l.node && !al.anonymous() ? g : -1; // 箱を作り直した節（編集した段落・その祖先）
    }

    private static int take(IdentityHashMap<Object, Integer> index, Object key, boolean[] used) {
        Integer i = index.get(key);
        return i != null && !used[i] ? i : -1;
    }

    /**
     * 作り直した層の自分の描画が変わりうるか。描画命令（層の局所の座標・中身）で比べる。命令を持たない（毎フレーム作る）層は、
     * 描画が読む入力（スタイル・属性の写し・文字の断片）で比べる。キャンバスへ譲った背景（html / body）は {@link #compute} が先に比べる。
     */
    private static boolean ownDiffers(SceneLayer la, SceneLayer lb) {
        if (!la.ops().sameAs(lb.ops())) return true;
        if (la.backdrop() != lb.backdrop()) return true; // ::backdrop だけが変わる（値が同じなら箱の木が前の参照を使う。M9-1 ⑥）
        if (la.ops().isEmpty() && la.hasSelf()) {
            return la.style.typed() != lb.style.typed() || la.values() != lb.values(); // 断片は上の命令の列と一緒に比べた
        }
        return la.style.typed() != lb.style.typed() && (la.wantsScrollbars() || la.backdrop() != null || hasMask(la));
    }

    private static boolean hasMask(SceneLayer l) {
        return l.effects != null && l.effects.masked();
    }

    // ---- 範囲を足す ----

    /**
     * 箱の自分の描画の範囲: 描画命令と文字の断片の矩形。毎フレーム作る描画（命令を持たない層・スクロールバー・マスク・{@code ::backdrop}）は
     * 枠（border-box）。背景のフィルターは読む範囲（{@link #read}。{@code window} は箱の位置に掛かる祖先の窓。null 可）。
     */
    private void own(PlacedLayer box, float[] window) {
        if (out.full) return;
        SceneLayer l = box.layer;
        if (l.displayNone()) return;
        if (l.isTopLayer() && l.backdrop() != null) { out.setFull("backdrop-pseudo"); return; } // ::backdrop はビューポート全体を覆う
        if (l.effects != null && l.effects.hasBackdrop()) read(box, window);
        DrawOps ops = l.ops();
        if ((ops.isEmpty() && l.hasSelf()) || l.backdrop() != null || hasMask(l)) box(box);
        else if (l.wantsScrollbars()) scrollbars(box); // スクロールバーは毎フレーム作るが、描くのは溝の帯の中だけ（M3b-4.29）
        PlacedLayer op = box.originParent();
        float ox = op != null ? op.x : 0f, oy = op != null ? op.y : 0f;
        DrawOps.Cursor it = cursor.reset(ops); // メタはオブジェクトに戻さず語から読む（M3b-4.29）
        // 錨の記録は描かないので next が飛ばす（M3b-4.30a）。変形・不透明度・位置の変化は層の写し方（{@link LayerFrames#sameFrame}）が子孫ごと足す
        while (it.next()) {
            boolean fromOrigin = (it.flags() & DrawOps.BASE_ORIGIN_PARENT) != 0;
            float bx = fromOrigin ? ox : box.x, by = fromOrigin ? oy : box.y;
            float pad = it.inkPad();
            add(bx + it.x() - pad, by + it.y() - pad, bx + it.x() + it.w() + pad, by + it.y() + it.h() + pad);
        }
        for (int i = 0, n = ops.runCount(); i < n; i++) { // ブロックの文字の層の断片は層自身から（M3b-5b。SceneLayer#runsFromSelf）
            float rx = ops.runX(i) + (l.runsFromSelf() ? box.x - ox : 0f), ry = ops.runY(i) + (l.runsFromSelf() ? box.y - oy : 0f);
            float rw = ops.runW(i), rh = ops.runH(i), pad = DrawOps.runPad(rh);
            add(ox + rx - pad, oy + ry - pad, ox + rx + rw + pad, oy + ry + rh + pad);
        }
    }

    /** 箱のスクロールバーの溝の帯（つまみは溝の中を動く。{@link WalkSupport#verticalTrack}）。スクロールバーを持たない箱は何も足さない。 */
    private void scrollbars(PlacedLayer box) {
        SceneLayer l = box.layer;
        if (!l.wantsScrollbars()) return;
        float[] t = trackScratch;
        if (WalkSupport.verticalTrack(l, box.x, box.y, t)) add(t[0] - PAD, t[1] - PAD, t[0] + t[2] + PAD, t[1] + t[3] + PAD);
        if (WalkSupport.horizontalTrack(l, box.x, box.y, t)) add(t[0] - PAD, t[1] - PAD, t[0] + t[2] + PAD, t[1] + t[3] + PAD);
    }

    private final float[] trackScratch = new float[4];

    /** 箱の枠（border-box。マスク・{@code ::backdrop} は枠の中）。 */
    private void box(PlacedLayer box) {
        add(box.x - PAD, box.y - PAD, box.x + box.layer.w + PAD, box.y + box.layer.h + PAD);
    }

    /** 描く項目の余白（影のぼかし・文字の大きさ。描画命令の {@link DrawOps.Cursor#inkPad} と同じ規則）。 */
    static float padOf(PaintItem el) {
        String text = el.text();
        return DrawOps.inkPad(el.fontHeight(), el.shadowBlur(), text != null && !text.isEmpty(), el.height());
    }

    /** 部分木の範囲（自分・子孫。両方向を切る箱は子孫を枠で切るので下りない）。 */
    private void subtree(PlacedLayer box, PropertyTrees dyn, float[] window) {
        if (out.full || box.layer.displayNone() || inPanel(box.layer)) return;
        if (++depth > 256) { out.setFull("depth"); return; }
        int mark = chain.n;
        try {
            push(box);
            own(box, window);
            SceneLayer l = box.layer;
            if (l.clipsDescendants()) { // 両方向を切る箱の子孫は枠の中（背景を読む効果の読む範囲だけは枠の外へ出る。M9-2I）
                reads(box, dyn, LayerFrames.windowFor(box, window));
                return;
            }
            if (l.children.size == 0) return;
            SceneChildren sc = l.children;
            for (int k = 0; k < sc.chunks.length; k++) {
                if (window != null && outside(box, sc, k, dyn, window)) continue; // 見えない子は足さない（M3b-4.29）
                for (SceneLayer c : sc.chunks[k].layers) {
                    subtree(box.child(c, sc.chunkX[k], sc.chunkY[k], dyn), dyn, LayerFrames.windowOfChild(c, window));
                    if (out.full) return;
                }
            }
        } finally {
            chain.n = mark;
            depth--;
        }
    }

    /**
     * 箱 {@code p} の子孫の背景を読む効果の読む範囲を足す（M9-2I）: 子孫に効果を持つチャンク・層（{@link SceneLayer#backdropBelow}）だけを下りる
     * （費用は効果までの道の子の数）。{@code window} は {@code p} の子に掛かる窓（{@link LayerFrames#windowFor}。null 可）で、窓の外のチャンクは
     * 下りない（効果の貼る形は祖先の切り抜きの中だけで、窓の外の効果は何も読まない）。
     */
    private void reads(PlacedLayer p, PropertyTrees dyn, float[] window) {
        SceneChildren sc = p.layer.children;
        if (out.full || !sc.backdropBelow) return;
        if (++depth > 256) { out.setFull("depth"); return; }
        try {
            for (int k = 0; k < sc.chunks.length; k++) {
                SceneChunk c = sc.chunks[k];
                if (!c.backdropBelow || (window != null && outside(p, sc, k, dyn, window))) continue;
                for (SceneLayer l : c.layers) {
                    if (!l.backdropBelow() || l.displayNone()) continue;
                    PlacedLayer child = p.child(l, sc.chunkX[k], sc.chunkY[k], dyn);
                    float[] w = LayerFrames.windowOfChild(l, window);
                    int mark = chain.n;
                    try {
                        push(child);
                        if (l.effects != null && l.effects.hasBackdrop()) read(child, w);
                        reads(child, dyn, LayerFrames.windowFor(child, w));
                    } finally {
                        chain.n = mark;
                    }
                    if (out.full) return;
                }
            }
        } finally {
            depth--;
        }
    }

    /**
     * 背景のフィルターを持つ箱 {@code box} が読む範囲（M9-2I）: 枠（貼る形の外接矩形）を祖先の窓 {@code window}（null 可）で切り、読む幅
     * （{@link LayerEffects#backdropReachOf}）だけ広げて鎖で写し、写した後に丸めの余白を足す。窓の外なら何も読まない。
     */
    private void read(PlacedLayer box, float[] window) {
        SceneLayer l = box.layer;
        float x0 = box.x, y0 = box.y, x1 = box.x + l.w, y1 = box.y + l.h;
        if (window != null) {
            x0 = Math.max(x0, window[0]);
            y0 = Math.max(y0, window[1]);
            x1 = Math.min(x1, window[2]);
            y1 = Math.min(y1, window[3]);
            if (x1 <= x0 || y1 <= y0) return;
        }
        float r = LayerEffects.backdropReachOf(l.effects.backdropFilters());
        add(x0 - r, y0 - r, x1 + r, y1 + r, LayerEffects.BACKDROP_READ_PAD);
    }

    /** 箱の変形とフィルターの広がりを鎖に積む（自分の描画と子孫に掛かる）。 */
    private void push(PlacedLayer box) {
        chain.push(box);
    }

    /** 箱の座標の矩形を、鎖（内側から外へ）で写してから足す。 */
    private void add(float x0, float y0, float x1, float y1) {
        chain.add(out, x0, y0, x1, y1, 0f);
    }

    /** 箱の座標の矩形を、鎖で写し、{@code pad} だけ広げて足す。 */
    private void add(float x0, float y0, float x1, float y1, float pad) {
        chain.add(out, x0, y0, x1, y1, pad);
    }
}
