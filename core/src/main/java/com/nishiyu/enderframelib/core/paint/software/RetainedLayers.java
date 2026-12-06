package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.LayerContext;
import com.nishiyu.enderframelib.core.paint.LayerDamage;
import com.nishiyu.enderframelib.core.paint.SceneDamage;
import com.nishiyu.enderframelib.core.paint.SceneWalker.Resolved;
import com.nishiyu.enderframelib.core.paint.emit.Clip;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.ScissorSet;
import com.nishiyu.enderframelib.core.paint.scene.Layerization;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.util.Arrays;
import java.util.Objects;

/**
 * CPU の描画器の保つ層（M3g-3。計画書 §1.20 決定 CI〜CK・§2.3 の L4b）: 層割り（{@link Layerization}）の層ごとの画素（層の局所の座標）と、層の間の
 * 描画順の区間（段。画面と同じ座標）の画素を持ち、毎フレームは振り分けた範囲（{@link LayerDamage}・根の段の範囲）だけを描き直して、走査の後に
 * 段と層を描く順に画面へ重ねる。保つ層の変形・不透明度が変わっただけのフレームは、層の前と今の範囲を重ね直すだけで、層と段の中身を描かない。
 *
 * <p><b>鍵</b>: 画素の置き場は層割りの形（{@link Layerization#shape}）の鍵の列だけ。層が出入りすれば（鍵の列が違う）同じ鍵の置き場を移して
 * 全部を描き直す。倍率だけが違えばその層だけを描き直す（局所の姿勢が違う）。層ごとの画素は、
 * 層の画素の大きさと局所の姿勢が同じ間だけ使う（違えばその層を描き直す）。層の中身が変わったか（シーンの違い・補間・外の事情）は走査器が
 * 振り分けた範囲で決め、別の照合を持たない。重ねる範囲は、根の段の範囲と、姿勢・不透明度・クリップ・中身の変わった層の前と今の範囲。
 * 前のフレームの層の並び・姿勢・範囲は比べる相手として持つ（並びが変われば全部を描き直す）。</p>
 *
 * <p>見た目は Chrome の合成と同じ: 層の画素を双一次で写し、層自身のフィルターは局所の座標で 1 度だけかけて持ち、不透明度・混合・祖先の切り抜きは
 * 重ねるときに掛ける（{@link LayerComposite}）。スレッドセーフではない。</p>
 */
final class RetainedLayers {
    /**
     * 保つ層と段の画素のバイトの上限（決定 CK ④。M3g-3 の計測で決めた初めの値。M3g-4 で実際に持つ形で数える）: 段へ描く作業用の画素 1 枚と、
     * 段ごとに画面の大きさ（段の画素は描いた範囲の大きさだが、描く前に値で決めるので画面で抑える）、層ごとに包含矩形 × 倍率 × 画素の比（画素は
     * 画面に見える窓だけだが、窓は姿勢で変わるので包含矩形で抑える。フィルターは同じ画素にかけるので写しは無い）。
     */
    static final long MAX_BYTES = 64L << 20;

    /** 保つ層 1 つの画素と、今と前のフレームの重ね方。 */
    private static final class Surface {
        CpuRaster raster;
        Matrix2D local;
        int w, h;
        final DamageRegion damage = new DamageRegion();
        boolean partial, dirty;
        /**
         * 倍率が変わって外した 1 つ前の画素（補間が始まり直して倍率が 2 つの値を行き来するとき、確保し直さずに戻す）。持っている画素の
         * バイトが {@link #MAX_BYTES} に収まる間だけ持つ。
         */
        CpuRaster previous;
        boolean present, prevPresent;
        Matrix2D toScreen, prevToScreen;
        float opacity, prevOpacity;
        LayerSpec spec;
        Clip clip, prevClip;
        /** 重ねた画面の範囲（無ければ null）。{@link #spare} と入れ替えて使い回す。 */
        int[] bounds, prevBounds, spare = new int[4], spare2 = new int[4];
    }

    private final SceneRasterizer r;
    private final int w, h;
    /** 描画器の画面の範囲（保つ層の無いフレームの描き直す範囲。走査の後に戻す）。 */
    private final DamageRegion screenDamage;
    private final DamageRegion rootDamage = new DamageRegion();
    /** 段の画素（描いた範囲の大きさ。段へは作業用の画素 1 枚に描く。M3g-4）。 */
    private final RetainedSegments segments;
    private final ScissorSet region = new ScissorSet();
    private Surface[] layers = new Surface[0];
    private Layerization.Shape shape;
    private int[] order = new int[8], prevOrder = new int[8];
    private int orderN, prevOrderN, seg;
    /** このフレームは層を保つ・根の段を全部描き直す・層の画素も全部描き直す・形が変わった後か描き終えなかった後で前の画素が無い。 */
    private boolean active, full, layersFull, fresh = true;
    /**
     * 走査の後に層の並びが前のフレームと違った（{@link #finish} が偽）。同じフレームの描き直しは段だけを全面にし、層は 1 度目の走査で描いた
     * 中身のまま使う（層の中身は並びに依らない）。描き直しの {@link #begin} が読んで下ろす。
     */
    private boolean reordered, keepLayers;
    private LayerDamage damage;
    private final double[] scratch4 = new double[4];
    private final float[] repaint = new float[4];
    /** 層を保つか（既定は真。比較の基準を作る切り替え {@code SoftwareRenderBackend#retainLayers}）。 */
    boolean enabled = true;
    /** 保つ層を画面に見える窓だけ画素にするか（既定は真。比較の基準を作る切り替え {@code SoftwareRenderBackend#layerWindows}）。 */
    boolean windows = true;

    RetainedLayers(SceneRasterizer r) {
        this.r = r;
        this.w = r.screen.width();
        this.h = r.screen.height();
        this.screenDamage = r.damage;
        this.segments = new RetainedSegments(w, h, r.screen.pool(), r.screen.filterScratch()); // 作業用の画素は画面と分け合う
    }

    /**
     * 層割り {@code wanted} のうち保つ層（走査の始め）: 採る順に、段 1 枚と層の画素のバイトを足して {@link #MAX_BYTES} に収まる所まで
     * （{@link Layerization#first}）。値だけで決まる（同じ層割り・画面・画素の比なら同じ形）。
     */
    Layerization afford(Layerization wanted) {
        if (wanted.isEmpty() || !enabled) return Layerization.NONE;
        long screen = 4L * w * h, used = 2 * screen; // 作業用の画素と初めの段
        float dpr = r.dpr;
        int n = 0;
        for (; n < wanted.size(); n++) {
            int i = wanted.byPriority(n);
            var l = wanted.layer(i);
            float k = wanted.scale(i) * dpr;
            long lw = Math.min(WALK_MAX_PX, (long) Math.ceil((l.boundsMaxX - l.boundsMinX) * k) + 4);
            long lh = Math.min(WALK_MAX_PX, (long) Math.ceil((l.boundsMaxY - l.boundsMinY) * k) + 4);
            long cost = screen + 4L * lw * lh;
            if (used + cost > MAX_BYTES) break;
            used += cost;
        }
        return wanted.first(n);
    }

    /** 層の画素の 1 辺の上限（走査器の {@code WalkPoses.MAX_PX} と同じ）。 */
    private static final int WALK_MAX_PX = 8192;

    /** 保つ層の窓を決める合成の先（画面）の大きさ（{@code Painter#compositeSize}。窓を絞らない切り替えなら null）。 */
    int[] compositeSize() { return windows ? new int[]{w, h} : null; }

    /** このフレームが層を保っているか（{@link #begin} から {@link #end} まで）。 */
    boolean active() { return active; }

    /**
     * 走査器が範囲を決めた（{@code rects} は根の段の範囲。null なら全面）。層割りが空なら保たない（前に保っていたら画素を捨て、根の段の範囲を
     * 全面にする）で偽を返す。そうでなければ根の段の範囲を段の画素から消し、描く先を最初の段にして真を返す。
     */
    boolean begin(SceneDamage.Rects rects, LayerDamage ld) {
        Layerization lz = ld.layers();
        if (lz.isEmpty()) {
            if (shape != null) {
                drop();
                if (rects != null) rects.setFull("layers-left"); // 画面は層を重ねた絵なので、根だけの絵へ描き直す
            }
            return false;
        }
        if (shape == null || !Arrays.equals(lz.shape().keys(), shape.keys())) {
            // 層が出入りした: 段と、同じ鍵の層の画素の置き場は使い回し、全部を描き直す（補間の始まりと終わりのたびに確保しない）
            remap(lz.shape());
            fresh = true;
        } // 倍率だけが違えば、その層だけが局所の姿勢の違いで作り直す（走査器の範囲も全面。LayerDamage）
        shape = lz.shape();
        if (layers.length != lz.size()) layers = Arrays.copyOf(layers, lz.size());
        active = true;
        full = fresh || reordered || rects == null || rects.full();
        layersFull = fresh; // 根が全面でも、層の中身は走査器が振り分けた範囲で決める（層の全面は LayerDamage が持つ）
        keepLayers = reordered && !fresh;
        fresh = false;
        reordered = false;
        damage = ld;
        rootDamage.reset(w, h);
        if (!full) {
            float dpr = r.dpr;
            for (int k = 0, n = rects.size(); k < n; k++) {
                rootDamage.add((int) Math.floor(rects.x0(k) * dpr) - 1, (int) Math.floor(rects.y0(k) * dpr) - 1,
                        (int) Math.ceil(rects.x1(k) * dpr) + 1, (int) Math.ceil(rects.y1(k) * dpr) + 1);
            }
            rootDamage.seal();
        }
        segments.begin(full, rootDamage); // 全面なら段の範囲を描いた範囲から数え直す。差分なら範囲のタイルを消す
        int[] t = prevOrder;
        prevOrder = order;
        order = t;
        prevOrderN = orderN;
        orderN = 0;
        seg = 0;
        for (Surface l : layers) if (l != null) l.present = false;
        useRoot();
        return true;
    }

    /**
     * 持っている画素のバイト（段と作業用の画素・層の画素と戻す画素。作業用のプールは画面と分け合うので数えない。M3g-4 ④。計測と上限）。
     */
    long heldBytes() {
        long n = segments.bytes();
        for (Surface l : layers) {
            if (l == null) continue;
            if (l.raster != null && l.raster.isRootAllocated()) n += 4L * l.w * l.h;
            if (l.previous != null && l.previous.isRootAllocated()) n += 4L * l.previous.width() * l.previous.height();
        }
        return n;
    }

    /** 段の画素（試験）。 */
    RetainedSegments segments() { return segments; }

    /** 走査がたどる範囲（{@code Painter#repaintBounds}）: 全面なら null、根の段の範囲が空ならどこでもない所（動く層の中身だけをたどる）。 */
    float[] repaintBounds() {
        if (full) return null;
        float dpr = r.dpr;
        boolean none = rootDamage.isEmpty();
        repaint[0] = none ? -1e9f : rootDamage.x0() / dpr;
        repaint[1] = none ? -1e9f : rootDamage.y0() / dpr;
        repaint[2] = none ? -1e9f : rootDamage.x1() / dpr;
        repaint[3] = none ? -1e9f : rootDamage.y1() / dpr;
        return repaint; // 走査器は写して使う（次の呼び出しまで有効）
    }

    /** 次に描く項目の属する保つ層（根の段は -1）。 */
    void target(int layer) {
        if (!active) return;
        r.queue.flush();
        if (layer < 0 || layer >= layers.length || layers[layer] == null) useRoot();
        else use(layers[layer].raster, layers[layer].damage, layers[layer].partial, true);
    }

    /**
     * 保つ層 {@code i} の錨（描く順）: 層の画素を用意して振り分けた範囲を消し（大きさか局所の姿勢が変われば作り直して全面）、重ね方（根の座標への
     * 姿勢・不透明度・混合・祖先の切り抜き）を決め、根の段を次へ進める。
     */
    void layer(int i, PaintItem anchor, LayerContext.Item ctx, Matrix2D local, int lw, int lh) {
        if (!active || i >= layers.length) return;
        r.queue.flush();
        Surface l = layers[i];
        if (l == null) l = layers[i] = new Surface();
        boolean rebuild = l.raster == null || l.w != lw || l.h != lh || !local.equals(l.local);
        if (rebuild) {
            CpuRaster back = l.previous != null && l.previous.width() == lw && l.previous.height() == lh ? l.previous : null;
            // 倍率が変わって大きさが変わったときだけ前の画素を戻す候補に残す（窓が動いて大きさが変わったなら、前の大きさへ戻ることは少ない）
            boolean rescaled = l.local != null && (l.local.a() != local.a() || l.local.d() != local.d());
            if (l.raster != null && (l.w != lw || l.h != lh)) l.previous = rescaled ? l.raster : null;
            else if (back != null) l.previous = null;
            l.raster = back != null ? back : l.raster != null && l.w == lw && l.h == lh ? l.raster : new CpuRaster(lw, lh, r.screen.filterScratch());
            l.w = lw;
            l.h = lh;
            l.local = local;
            if (l.previous != null && heldBytes() > MAX_BYTES) l.previous = null; // 戻す画素は上限に収まる間だけ
        }
        SceneDamage.Rects d = damage.of(i);
        // 層自身のフィルターは画素にその場でかけて持つ（かける前の画素を持たない）ので、中身が少しでも変われば全部を描き直す
        boolean filters = anchor.layer() != null && !anchor.layer().filters().isEmpty();
        if (keepLayers && !rebuild) { // 並びが変わった描き直し: 層の中身は 1 度目の走査で描いた（何も描かない）
            l.damage.reset(lw, lh);
            l.damage.seal();
            l.partial = true;
        } else if (layersFull || rebuild || d.full() || (filters && d.size() > 0)) {
            if (l.raster.isRootAllocated()) Arrays.fill(l.raster.root().pixels(), 0);
            l.partial = false;
            l.dirty = true;
        } else {
            l.damage.reset(lw, lh);
            for (int k = 0, n = d.size(); k < n; k++) {
                l.damage.add((int) Math.floor(d.x0(k)) - 1, (int) Math.floor(d.y0(k)) - 1, (int) Math.ceil(d.x1(k)) + 1, (int) Math.ceil(d.y1(k)) + 1);
            }
            l.damage.seal();
            l.partial = true;
            if (!l.damage.isEmpty()) {
                if (l.raster.isRootAllocated()) l.raster.clearTiles(l.damage, 0);
                l.dirty = true;
            }
        }
        Resolved dev = ctx.resolved();
        Matrix2D inv = local.invert();
        l.toScreen = inv != null ? dev.pose().multiply(inv) : null;
        l.opacity = dev.opacity();
        l.spec = anchor.layer();
        useRoot(); // 祖先の切り抜きは根の座標（画面の大きさ）で組む
        r.clips.context(ctx);
        try {
            l.clip = r.clips.build(anchor, ctx.anim());
        } finally {
            r.clips.context(null);
        }
        int[] into = l.spare == l.prevBounds ? l.spare2 : l.spare; // 前のフレームの範囲（比べる相手）は書き換えない
        l.bounds = l.toScreen != null ? screenBounds(l.toScreen, lw, lh, l.clip, into) : null;
        l.present = l.bounds != null;
        if (orderN == order.length) order = Arrays.copyOf(order, orderN * 2);
        order[orderN++] = i;
        seg++;
        useRoot();
    }

    /**
     * 走査の後: 層の並びが前のフレームと違えば（段の区切りが変わった）偽を返す（描画器は全面で描き直す）。そうでなければ中身の変わった層の
     * フィルターをかけ直し、重ねる範囲を段と層の描く順に画面へ重ねる。
     */
    boolean finish(int clearColor) {
        if (!active) return true;
        r.queue.flush();
        if (!full && (orderN != prevOrderN || !Arrays.equals(order, 0, orderN, prevOrder, 0, prevOrderN))) {
            reordered = true;
            return false;
        }
        segments.close();
        for (Surface l : layers) {
            if (l == null || !l.present || !l.dirty || l.spec == null || l.spec.filters().isEmpty() || !l.raster.isRootAllocated()) continue;
            // 層自身のフィルターを局所の座標で 1 度だけ、層の画素へその場でかける（倍率は局所の姿勢から。描き直したのは層の全部）
            LayerFx.filter(l.raster.root(), new int[]{0, 0, l.w, l.h}, l.spec.filters(), new double[]{l.local.a(), l.local.b(), l.local.c(), l.local.d()},
                    l.raster.filterScratch());
        }
        region.reset(w, h);
        if (full) {
            region.add(0, 0, w, h);
        } else {
            if (!rootDamage.isEmpty()) region.add(rootDamage.x0(), rootDamage.y0(), rootDamage.x1(), rootDamage.y1());
            for (Surface l : layers) {
                if (l == null) continue;
                boolean moved = l.present != l.prevPresent || l.dirty || (l.present && (!Objects.equals(l.toScreen, l.prevToScreen)
                        || l.opacity != l.prevOpacity || !Objects.equals(l.clip, l.prevClip)));
                if (!moved) continue;
                if (l.prevPresent) region.add(l.prevBounds[0], l.prevBounds[1], l.prevBounds[2], l.prevBounds[3]);
                if (l.present) region.add(l.bounds[0], l.bounds[1], l.bounds[2], l.bounds[3]);
            }
        }
        composite(clearColor);
        if (full) r.fullFrames++; // 診断の数え（重ねた範囲の外の画素は前のフレームのまま）
        else {
            r.partialFrames++;
            r.untouchedPixels += (long) w * h - region.area();
        }
        for (Surface l : layers) {
            if (l == null) continue;
            l.prevPresent = l.present;
            l.prevToScreen = l.toScreen;
            l.prevOpacity = l.opacity;
            l.prevClip = l.clip;
            l.prevBounds = l.bounds;
            l.dirty = false;
        }
        segments.finish(seg + 1); // 使わなくなった段の画素を放す
        return true;
    }

    /** フレームの終わり（例外でも）: 描く先を画面へ戻す。描き終えていなければ画素は不定なので次は全面。 */
    void end(boolean done) {
        if (!active) return;
        segments.work.endFrame();
        if (!done) segments.abandon();
        for (Surface l : layers) if (l != null && l.raster != null) l.raster.endFrame();
        use(r.screen, screenDamage, false, false);
        active = false;
        damage = null;
        if (!done) fresh = true;
        reordered = false;
        keepLayers = false;
    }

    // ---- 合成 ----

    /** 重ねる範囲の塊ごとに、塗りの色で消してから段と層を描く順に重ねる。 */
    private void composite(int clearColor) {
        Pixmap screen = r.screen.root();
        int[] px = screen.pixels();
        for (int k = 0, n = region.size(); k < n; k++) {
            int x0 = region.x0(k), y0 = region.y0(k), x1 = region.x1(k), y1 = region.y1(k);
            for (int y = y0; y < y1; y++) Arrays.fill(px, y * w + x0, y * w + x1, clearColor);
            for (int e = 0; e <= orderN; e++) {
                segments.composite(e, screen, x0, y0, x1, y1); // 段が描いた範囲だけ
                if (e == orderN) break;
                Surface l = layers[order[e]];
                if (l == null || !l.present || !l.raster.isRootAllocated()) continue;
                int[] b = l.bounds;
                int cx0 = Math.max(x0, b[0]), cy0 = Math.max(y0, b[1]), cx1 = Math.min(x1, b[2]), cy1 = Math.min(y1, b[3]);
                LayerComposite.layer(l.raster.root(), l.toScreen, l.opacity,
                        l.spec != null ? l.spec.blend() : null, l.clip, screen, cx0, cy0, cx1, cy1);
            }
        }
    }

    /** 層の画素 {@code lw × lh} を {@code toScreen} で写した画面の範囲（クリップと画面で切る。縁に 1 画素。{@code out} に入れて返す。空なら null）。 */
    private int[] screenBounds(Matrix2D toScreen, int lw, int lh, Clip clip, int[] out) {
        double[] b = ItemClips.deviceBounds(toScreen, 0, 0, lw, lh, scratch4);
        int x0 = Math.max(0, (int) Math.floor(b[0]) - 1), y0 = Math.max(0, (int) Math.floor(b[1]) - 1);
        int x1 = Math.min(w, (int) Math.ceil(b[2]) + 1), y1 = Math.min(h, (int) Math.ceil(b[3]) + 1);
        if (clip != null) {
            x0 = Math.max(x0, clip.x0());
            y0 = Math.max(y0, clip.y0());
            x1 = Math.min(x1, clip.x1());
            y1 = Math.min(y1, clip.y1());
        }
        if (x1 <= x0 || y1 <= y0) return null;
        out[0] = x0;
        out[1] = y0;
        out[2] = x1;
        out[3] = y1;
        return out;
    }

    // ---- 描く先 ----

    /** 描く先を今の根の段にする（段の画素は初めて描くときに確保する）。 */
    private void useRoot() {
        use(segments.open(seg), rootDamage, !full, false);
    }

    private void use(CpuRaster target, DamageRegion clamp, boolean partial, boolean local) {
        r.raster = target;
        r.damage = clamp;
        r.partialActive = partial;
        r.clips.target(target);
        r.clips.local(local);
    }

    /** 形 {@code next} の位置へ、同じ鍵の層の置き場を移す（中身は描き直す。前のフレームの並びは比べない）。 */
    private void remap(Layerization.Shape next) {
        Surface[] out = new Surface[next.keys().length];
        if (shape != null) {
            for (int i = 0; i < layers.length; i++) {
                int j = Arrays.binarySearch(next.keys(), shape.keys()[i]);
                if (j >= 0) out[j] = layers[i];
            }
        }
        layers = out;
        orderN = 0;
        prevOrderN = 0;
    }

    /** 画素を全て捨てる（層を保たなくなった・描き終えなかった）。次に保つフレームは全面。 */
    private void drop() {
        segments.drop();
        layers = new Surface[0];
        shape = null;
        orderN = 0;
        prevOrderN = 0;
        fresh = true;
    }
}
