package com.nishiyu.enderframelib.core.paint.software;

import com.nishiyu.enderframelib.core.paint.LayerContext;
import com.nishiyu.enderframelib.core.paint.LayerDamage;
import com.nishiyu.enderframelib.core.paint.SceneDamage;
import com.nishiyu.enderframelib.core.paint.SceneWalker.Resolved;
import com.nishiyu.enderframelib.core.paint.emit.Clip;
import com.nishiyu.enderframelib.core.paint.emit.SoftShapes;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.model.PaintItem;
import com.nishiyu.enderframelib.core.paint.model.ScissorSet;
import com.nishiyu.enderframelib.core.paint.scene.Layerization;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;

import java.util.Arrays;
import java.util.Objects;

/**
 * CPU の描画器の保つ層（M3g-3・M3g-5。計画書 §1.20 決定 CI〜CN・§2.3 の L4b）: 層割り（{@link Layerization}）の層ごとの画素（層の局所の座標）と、
 * 層の間の描画順の区間（段。画面と同じ座標）の画素を疎なタイルの面 {@link TileSurface} に持ち、毎フレームは振り分けた範囲（{@link LayerDamage}・
 * 根の段の範囲）だけを描き直して、走査の後に段と層を描く順に画面へ重ねる。保つ層の変形・不透明度が変わっただけのフレームは、層の前と今の範囲を
 * 重ね直すだけで、層と段の中身を描かない。
 *
 * <p><b>鍵</b>: 画素の置き場は層割りの形（{@link Layerization#shape}）の鍵の列だけ。層が出入りすれば（鍵の列が違う）同じ鍵の置き場を移して
 * 全部を描き直す。倍率だけが違えばその層だけを描き直す（局所の姿勢が違う）。層ごとの画素は、層の画素の大きさと局所の姿勢が同じ間だけ使う
 * （違えばその層を描き直す）。層の中身が変わったか（シーンの違い・補間・外の事情）は走査器が振り分けた範囲で決め、別の照合を持たない。重ねる
 * 範囲は、根の段の範囲と、姿勢・不透明度・クリップ・中身の変わった層の前と今の範囲。前のフレームの層の並び・動く範囲・姿勢・範囲は比べる相手
 * として持つ（並びか動く範囲の掛かるタイルが変われば全部を描き直す。段のタイルの併合〈{@link RetainedSegments}〉は動く範囲の掛かるタイルで
 * 決まるので、動く範囲はタイルの格子へ外へ広げて持つ。M3g-7: 遷移が始まり直すたびに画素の単位で数画素ずれる動く範囲で全面にしない）。</p>
 *
 * <p><b>画素</b>（M3g-5）: 層の中身を描くフレームだけ層の大きさの作業用の画素を借り（{@link LayerScratch}）、走査の後に層自身のフィルターを
 * かけてからタイルへ詰めて返す。ぼかした層は走査器が縮めた倍率で画素にする（{@code WalkPoses}。LOD）。</p>
 *
 * <p>見た目は Chrome の合成と同じ: 層の画素を双一次で写し、層自身のフィルターは局所の座標で 1 度だけかけて持ち、不透明度・混合・祖先の切り抜きは
 * 重ねるときに掛ける（{@link LayerComposite}）。重ねは画面の 64×64 のタイルごとに L1 に収まる作業用の画素の上で段と層を全部重ねてから画面へ
 * 写し、並列のバリアは 1 フレームに 1 つ（{@link TileCompositor}。M3g-6）。スレッドセーフではない。</p>
 */
final class RetainedLayers {
    /**
     * 保つ層と段の画素のバイトの上限（決定 CK ④。M3g-8 で見積もりを今の持ち方に合わせ、64 → 128 MB）: 描く前に値で決める上からの見積もりで、
     * 初めの段は画面、層の上の段は層の画面の大きさ（画面で抑える）、層は窓で切った包含矩形 × 倍率 × 画素の比（ぼかしの縮めた倍率を含む）、
     * 層を描く作業用の画素は層の間で使い回す 1 枚。タイルは透明なら持たないので、実際に持つのは見積もりより小さい（`backdrop-filter` 抜きの
     * showcase の 26 層で見積もり 87 MB・実際 11.7 MB。900×600）。
     */
    static final long MAX_BYTES = 128L << 20;

    /** 保つ層 1 つの画素と、今と前のフレームの重ね方。 */
    private static final class Surface {
        TileSurface tiles;
        /** 中身を描く先（{@link #tiles} と同じ大きさ。根の画素は描くフレームだけ借りる）。 */
        CpuRaster draw;
        Matrix2D local;
        int w, h;
        final DamageRegion damage = new DamageRegion();
        boolean partial, dirty;
        boolean present, prevPresent;
        Matrix2D toScreen, prevToScreen;
        float opacity, prevOpacity;
        LayerSpec spec;
        Clip clip, prevClip;
        /** 重ねた画面の範囲（無ければ null）。{@link #spare} と入れ替えて使い回す。 */
        int[] bounds, prevBounds, spare = new int[4], spare2 = new int[4];
        /** 重ねる範囲が走査器の動く範囲を越えた（越えた層は形が変わるまで画面の全部を動く範囲にする）。 */
        boolean escaped;
        /** グループの効果の内側の層（段を区切らず、祖先のグループの層へ描く順の所で写す。{@link #paste}。M3g-8）。 */
        boolean nested;
    }

    private final SceneRasterizer r;
    private final int w, h;
    /** 描画器の画面の範囲（保つ層の無いフレームの描き直す範囲。走査の後に戻す）。 */
    private final DamageRegion screenDamage;
    private final DamageRegion rootDamage = new DamageRegion();
    /** このフレームの層の動く範囲が掛かるタイル（{@link #composite}。印だけを使い、外接矩形は使わない）。 */
    private final DamageRegion envTiles = new DamageRegion();
    /** このフレームに重ねる範囲が掛かるタイル（{@link #composite}。印だけを使う）。 */
    private final DamageRegion regionTiles = new DamageRegion();
    /** 段と層をタイルごとに重ねる器（M3g-6。並列の数ごとの 16 KB の作業用の画素を持つ）。 */
    private final TileCompositor compositor;
    /** このフレームに重ねたタイルの画素の数（診断）。 */
    private long composedPixels;
    /** 段と層のタイルの空き（全ての面で分け合う）。 */
    private final TileSurface.Pool tilePool;
    private final LayerScratch scratch = new LayerScratch();
    /** 段の画素（疎なタイル。段へは画面の描き直すタイルに描いて詰める）。 */
    private final RetainedSegments segments;
    private final ScissorSet region = new ScissorSet();
    private Surface[] layers = new Surface[0];
    private Layerization.Shape shape;
    private int[] order = new int[8], prevOrder = new int[8];
    /** 描く順の位置ごとの層の動く範囲（4 語ずつ）と前のフレームのもの。 */
    private int[] envs = new int[32], prevEnvs = new int[32];
    private int orderN, prevOrderN, seg;
    /** このフレームは層を保つ・根の段を全部描き直す・層の画素も全部描き直す・形が変わった後か描き終えなかった後で前の画素が無い。 */
    private boolean active, full, layersFull, fresh = true;
    /**
     * 走査の後に層の並びか動く範囲が前のフレームと違った（{@link #finish} が偽）。同じフレームの描き直しは段だけを全面にし、層は 1 度目の走査で
     * 描いた中身のまま使う（層の中身は並びに依らない）。描き直しの {@link #begin} が読んで下ろす。
     */
    private boolean reordered, keepLayers;
    private LayerDamage damage;
    private final double[] scratch4 = new double[4];
    private final float[] repaint = new float[4];
    /** 層を保つか（既定は真。比較の基準を作る切り替え {@code SoftwareRenderBackend#retainLayers}）。 */
    boolean enabled = true;
    /** 保つ層を画面に見える窓だけ画素にするか（既定は真。比較の基準を作る切り替え {@code SoftwareRenderBackend#layerWindows}）。 */
    boolean windows = true;
    /** 保つ値打ちのある層だけを保つか（既定は真。比較の基準を作る切り替え {@code SoftwareRenderBackend#promoteByCost}）。 */
    boolean byCost = true;
    /** 重ねる範囲が動く範囲を越えた数（診断と試験。0 であるべき）。 */
    long escapes;
    /**
     * 根へ直に重ねる {@code backdrop-filter} の背景を作る口（M3g-9。{@link #below}）。走査の間だけ画面の描画先に付ける。読む範囲が根の段の描き直す
     * 範囲に収まらなかった（{@link #missed}）か、背景が不透明でなかった（{@link #translucentRead}）フレームは描き直す。
     */
    private final CpuRaster.BackdropSource backdrops = this::below;
    private boolean missed;
    /**
     * 背景のフィルターが不透明でない背景を読んだ（M3g-9）: 段へ貼った背景の絵を下の段と層の上へ重ねると同じ絵にならないので、以後
     * {@code backdrop-filter} のあるシーンでは層を保たない。
     */
    private boolean translucentRead;
    /** 背景の読む範囲と描いた範囲（{@link #below} の作業用）。 */
    private final int[] belowIn = new int[4], belowOut = new int[4];
    /** 前のフレームの層の動く範囲（CSS px。{@link #movingBounds}）。 */
    private float[] moving = new float[0];

    RetainedLayers(SceneRasterizer r) {
        this.r = r;
        this.w = r.screen.width();
        this.h = r.screen.height();
        this.screenDamage = r.damage;
        this.tilePool = TileSurface.Pool.forScreen(w, h);
        this.segments = new RetainedSegments(r.screen, tilePool); // 段は画面の描き直すタイルへ描いてから詰める
        this.compositor = new TileCompositor(w, h);
    }

    /**
     * 層割り {@code wanted} のうち保つ層（走査の始め）: 保つ値打ちのある層（{@link Layerization#promoted}）を、採る順に、層の上の段と層の画素の
     * バイトの見積もり（{@link #MAX_BYTES}）を足して上限に収まる所まで（{@link Layerization#first}）。値だけで決まる（同じ層割り・画面・画素の比なら同じ形）。
     */
    Layerization afford(Layerization wanted) {
        if (wanted.isEmpty() || !enabled || (translucentRead && wanted.readsBackdrop())) return Layerization.NONE;
        if (byCost) wanted = wanted.promoted(); // 保つ値打ちのある重い層だけ（M3g-5 ④）
        if (wanted.isEmpty()) return Layerization.NONE;
        long screen = 4L * w * h, used = screen, work = 0L; // 初めの段と、層を描く作業用の画素（層の間で 1 枚を使い回す）
        float dpr = r.dpr;
        double diag = Math.hypot(w, h);
        int n = 0;
        for (; n < wanted.size(); n++) {
            int i = wanted.byPriority(n);
            var l = wanted.layer(i);
            double bw = l.boundsMaxX - l.boundsMinX, bh = l.boundsMaxY - l.boundsMinY;
            double kd = wanted.scale(i) * dpr, k = kd / Layerization.blurDivisor(l, kd);
            // 層の画素は窓（画面を層の画素へ逆に写した外接矩形 + 余白・格子）で切る
            long side = (long) Math.ceil(diag * k / dpr) + 2L * (WINDOW_MARGIN + WINDOW_GRID);
            long lw = Math.min(Math.min(WALK_MAX_PX, (long) Math.ceil(bw * k) + 4), side);
            long lh = Math.min(Math.min(WALK_MAX_PX, (long) Math.ceil(bh * k) + 4), side);
            // 層の上の段は、層の動く範囲に掛かるタイルだけを持つ（ほかは下の段へ併合する。M3g-5）: 画面で抑えた層の画面の大きさ
            long seg = Math.min(screen, 4L * (long) Math.ceil(bw * kd + 2 * TileSurface.SIZE) * (long) Math.ceil(bh * kd + 2 * TileSurface.SIZE));
            long px = 4L * lw * lh, cost = seg + px + Math.max(0L, px - work);
            if (used + cost > MAX_BYTES) break;
            used += cost;
            work = Math.max(work, px);
        }
        return wanted.first(n);
    }

    /** 層の画素の 1 辺の上限（走査器の {@code WalkPoses.MAX_PX} と同じ）。 */
    private static final int WALK_MAX_PX = 8192;
    /** 層の窓の格子と余白（層の画素。走査器の {@code WalkPoses.WINDOW_GRID}・{@code WINDOW_MARGIN} と同じ）。 */
    private static final int WINDOW_GRID = 256, WINDOW_MARGIN = 64;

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
        segments.begin(full, rootDamage); // 全面なら段のタイルを全部消す。差分なら範囲のタイルを消す
        missed = false;
        r.screen.backdropSource = backdrops;
        int[] t = prevOrder;
        prevOrder = order;
        order = t;
        t = prevEnvs;
        prevEnvs = envs;
        envs = t;
        prevOrderN = orderN;
        orderN = 0;
        seg = 0;
        for (Surface l : layers) if (l != null) l.present = false;
        useRoot();
        return true;
    }

    /**
     * 持っている画素のバイト（段のタイル・層のタイル・持ち越す作業用の画素・空きのタイル・合成の並列の数ごとの 16 KB のタイル。段は画面へ描き、
     * 作業用のプールは画面と分け合うので数えない。計測と上限）。
     */
    long heldBytes() {
        long n = segments.bytes() + scratch.bytes() + tilePool.bytes() + compositor.bytes();
        for (Surface l : layers) if (l != null && l.tiles != null) n += l.tiles.bytes();
        return n;
    }

    /** 段のタイルを下の段へ併合するか（既定は真。比較の基準を作る切り替え {@code SoftwareRenderBackend#squashSegments}）。 */
    void squash(boolean on) { segments.squash = on; }

    /** フレームをまたいで持ち越す作業用の画素のバイト（試験。毎フレーム描き直す層が無ければ 0）。 */
    long scratchBytes() { return scratch.bytes(); }

    /** 描く順の位置 {@code m} の保つ層の動く範囲（画面の画素 {@code {x0, y0, x1, y1}}。試験）。 */
    int[] envelopeAt(int m) { return m < orderN ? Arrays.copyOfRange(envs, 4 * m, 4 * m + 4) : null; }

    /** 段の画素（試験）。 */
    RetainedSegments segments() { return segments; }

    /** 保つ層 {@code i} のタイルの面（無ければ null。試験）。 */
    TileSurface layerTiles(int i) { return i < layers.length && layers[i] != null ? layers[i].tiles : null; }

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
        else use(layers[layer].draw, layers[layer].damage, layers[layer].partial, true);
    }

    /**
     * 保つ層 {@code i} の錨（描く順）: 層のタイルを用意して振り分けた範囲を消し（大きさか局所の姿勢が変われば作り直して全面）、描くなら作業用の
     * 画素を借り、重ね方（根の座標への姿勢・不透明度・混合・祖先の切り抜き）と動く範囲 {@code envelope}（画面の画素。null なら画面の全部）を
     * 決め、根の段を次へ進める。
     */
    void layer(int i, PaintItem anchor, LayerContext.Item ctx, Matrix2D local, int lw, int lh, int[] envelope) {
        if (!active || i >= layers.length) return;
        r.queue.flush();
        Surface l = layers[i];
        if (l == null) l = layers[i] = new Surface();
        boolean rebuild = l.tiles == null || l.w != lw || l.h != lh || !local.equals(l.local);
        if (rebuild) {
            if (l.tiles != null) l.tiles.clearAll();
            if (l.tiles == null || l.w != lw || l.h != lh) {
                l.tiles = new TileSurface(lw, lh, tilePool);
                l.draw = new CpuRaster(lw, lh, r.screen.filterScratch());
            }
            l.w = lw;
            l.h = lh;
            l.local = local;
        }
        SceneDamage.Rects d = damage.of(i);
        // 層自身のフィルターは画素にかけてから詰める（かける前の画素を持たない）ので、中身が少しでも変われば全部を描き直す
        boolean filters = anchor.layer() != null && !anchor.layer().filters().isEmpty();
        if (keepLayers && !rebuild) { // 並びが変わった描き直し: 層の中身は 1 度目の走査で描いた（何も描かない）
            l.damage.reset(lw, lh);
            l.damage.seal();
            l.partial = true;
        } else if (layersFull || rebuild || d.full() || (filters && d.size() > 0)) {
            l.tiles.clearAll();
            l.partial = false;
            l.dirty = true;
            borrow(l);
        } else {
            l.damage.reset(lw, lh);
            for (int k = 0, n = d.size(); k < n; k++) {
                l.damage.add((int) Math.floor(d.x0(k)) - 1, (int) Math.floor(d.y0(k)) - 1, (int) Math.ceil(d.x1(k)) + 1, (int) Math.ceil(d.y1(k)) + 1);
            }
            l.damage.seal();
            l.partial = true;
            if (!l.damage.isEmpty()) {
                l.tiles.clearTiles(l.damage);
                l.dirty = true;
                borrow(l);
            }
        }
        Resolved dev = ctx.resolved();
        Matrix2D inv = local.invert();
        l.toScreen = inv != null ? dev.pose().multiply(inv) : null;
        l.nested = damage.layers().nested(i);
        // グループの内側の層は自分の不透明度だけを掛けて写す（祖先の不透明度はグループの層が掛ける）
        l.opacity = l.nested ? (dev.anim() != null ? dev.anim().opacity() : 1f) : dev.opacity();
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
        if (l.nested) { // 段を区切らない（描く先は根の段のまま。祖先のグループの層は開いている）
            useRoot();
            return;
        }
        if (orderN == order.length) order = Arrays.copyOf(order, orderN * 2);
        if (4 * orderN + 4 > envs.length) envs = Arrays.copyOf(envs, envs.length * 2);
        if (l.present && envelope != null && !l.escaped && (l.bounds[0] < envelope[0] || l.bounds[1] < envelope[1]
                || l.bounds[2] > envelope[2] || l.bounds[3] > envelope[3])) {
            l.escaped = true; // 走査器の動く範囲の見積もりの外へ出た: 形が変わるまで画面の全部を動く範囲にする（並びの比べで全面になる）
            escapes++;
        }
        boolean all = envelope == null || l.escaped;
        int o = 4 * orderN; // タイルの格子へ外へ広げる（使う所は全てタイルの単位。比べる値も同じ単位にする）
        envs[o] = all ? 0 : Math.max(0, envelope[0]) >> TileSurface.SHIFT << TileSurface.SHIFT;
        envs[o + 1] = all ? 0 : Math.max(0, envelope[1]) >> TileSurface.SHIFT << TileSurface.SHIFT;
        envs[o + 2] = all ? w : Math.min(w, (Math.max(0, envelope[2]) + TileSurface.SIZE - 1) >> TileSurface.SHIFT << TileSurface.SHIFT);
        envs[o + 3] = all ? h : Math.min(h, (Math.max(0, envelope[3]) + TileSurface.SIZE - 1) >> TileSurface.SHIFT << TileSurface.SHIFT);
        segments.envelope(orderN, Arrays.copyOfRange(envs, o, o + 4));
        order[orderN++] = i;
        seg++;
        useRoot();
    }

    /**
     * グループの効果の内側の層 {@code i} の中身を描き終えた（M3g-8。Chrome の render surface）: 描いた画素を詰め、今の描く先（根の段の一番内側の
     * グループの層）へ層の画素を写す。写すのは根の段の描き直す範囲（フィルターのグループの中はフィルターの届く幅だけ広げた範囲）の中だけ（範囲の
     * 外の画面は前のフレームの絵のまま。全面のフレームは層の範囲の全部）。祖先の効果は、グループを閉じるときに写した画素の束にかかる。
     */
    void paste(int i) {
        if (!active || i < 0 || i >= layers.length || layers[i] == null || !layers[i].nested) return;
        Surface l = layers[i];
        r.queue.flush();
        pack(l);
        if (!l.present || l.tiles == null) return;
        CpuRaster dst = r.raster;
        int[] b = l.bounds;
        int x0 = b[0], y0 = b[1], x1 = b[2], y1 = b[3];
        if (r.partialActive) {
            DamageRegion d = r.damage;
            if (d.isEmpty()) return;
            int e = r.filterReach();
            x0 = Math.max(x0, d.x0() - e);
            y0 = Math.max(y0, d.y0() - e);
            x1 = Math.min(x1, d.x1() + e);
            y1 = Math.min(y1, d.y1() + e);
        }
        if (x1 <= x0 || y1 <= y0) return;
        compositor.paste(l.tiles, l.toScreen, l.opacity, l.spec != null ? l.spec.blend() : null, l.clip, b, dst.target(), x0, y0, x1, y1);
        dst.touched(x0, y0, x1, y1);
    }

    /** 層 {@code l} の中身を描く作業用の画素を借りる（このフレームでまだ借りていなければ）。 */
    private void borrow(Surface l) {
        if (!l.draw.isRootAllocated()) l.draw.adopt(scratch.take(l.w, l.h));
    }

    /**
     * 走査の後: 描いた層の画素にフィルターをかけてタイルへ詰める。層の並びか動く範囲が前のフレームと違えば（段の区切りかタイルの併合が
     * 変わった）偽を返す（描画器は全面で描き直す。層は描き直さない）。そうでなければ重ねる範囲を段と層の描く順に画面へ重ねる。
     */
    boolean finish(int clearColor) {
        if (!active) return true;
        r.queue.flush();
        packLayers();
        if (missed && translucentRead) { // 不透明でない背景を読んだ: 層を保たずに描き直す（afford が保たない）
            end(false);
            drop();
            return false;
        }
        if (missed || !full && (orderN != prevOrderN || !Arrays.equals(order, 0, orderN, prevOrder, 0, prevOrderN)
                || !Arrays.equals(envs, 0, 4 * orderN, prevEnvs, 0, 4 * orderN))) {
            reordered = true;
            return false;
        }
        segments.close();
        region.reset(w, h);
        if (full) {
            region.add(0, 0, w, h);
        } else {
            if (!rootDamage.isEmpty()) region.add(rootDamage.x0(), rootDamage.y0(), rootDamage.x1(), rootDamage.y1());
            for (Surface l : layers) {
                if (l == null || l.nested) continue; // グループの内側の層の範囲は、走査器が根の段の範囲に入れた
                boolean moved = l.present != l.prevPresent || l.dirty || (l.present && (!Objects.equals(l.toScreen, l.prevToScreen)
                        || l.opacity != l.prevOpacity || !Objects.equals(l.clip, l.prevClip)));
                if (!moved) continue;
                if (l.prevPresent) region.add(l.prevBounds[0], l.prevBounds[1], l.prevBounds[2], l.prevBounds[3]);
                if (l.present) region.add(l.bounds[0], l.bounds[1], l.bounds[2], l.bounds[3]);
            }
        }
        composite(clearColor);
        if (full) r.fullFrames++; // 診断の数え（重ねたタイルの外の画素は前のフレームのまま）
        else {
            r.partialFrames++;
            r.untouchedPixels += Math.max(0L, (long) w * h - composedPixels);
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
        segments.finish(seg + 1); // 使わなくなった段のタイルを空きへ返す
        return true;
    }

    /**
     * この走査で描いた層: 層自身のフィルターを局所の座標で 1 度だけかけ（倍率は局所の姿勢から。描き直したのは層の全部）、全面ならタイルを全部、
     * 差分なら振り分けた範囲のタイルを詰め、作業用の画素を透明へ戻して返す。
     */
    private void packLayers() {
        for (Surface l : layers) if (l != null) pack(l);
    }

    /** 層 {@code l} を、この走査で描いていれば詰めて作業用の画素を返す（{@link #packLayers}）。 */
    private void pack(Surface l) {
        if (l.draw == null || !l.draw.isRootAllocated()) return;
        l.draw.endFrame(); // 開いたままのグループの層を返す
        boolean filtered = l.dirty && l.spec != null && !l.spec.filters().isEmpty();
        Pixmap pm = l.draw.root();
        int[] drawn = l.draw.dirtyBounds();
        if (filtered) {
            LayerFx.filter(pm, new int[]{0, 0, l.w, l.h}, l.spec.filters(), new double[]{l.local.a(), l.local.b(), l.local.c(), l.local.d()},
                    l.draw.filterScratch());
            drawn = new int[]{0, 0, l.w, l.h};
        }
        if (l.dirty && drawn != null) {
            int[] src = pm.pixels();
            int x0 = Math.max(0, drawn[0]), y0 = Math.max(0, drawn[1]), x1 = Math.min(l.w, drawn[2]), y1 = Math.min(l.h, drawn[3]);
            for (int ty = y0 >> TileSurface.SHIFT, tye = (y1 - 1) >> TileSurface.SHIFT; y1 > y0 && ty <= tye; ty++) {
                for (int tx = x0 >> TileSurface.SHIFT, txe = (x1 - 1) >> TileSurface.SHIFT; x1 > x0 && tx <= txe; tx++) {
                    if (l.partial && !l.damage.isTileDirty(tx, ty)) continue; // 範囲の外は前のまま
                    l.tiles.put(tx, ty, src, l.w);
                }
            }
        }
        giveBack(l, filtered || drawn == null ? null : drawn);
    }

    /** 層 {@code l} の作業用の画素を透明へ戻して返す（{@code drawn} は描いた範囲。null なら全部を消す）。 */
    private void giveBack(Surface l, int[] drawn) {
        Pixmap pm = l.draw.release();
        if (pm == null) return;
        int[] px = pm.pixels();
        if (drawn == null) {
            Arrays.fill(px, 0);
        } else {
            for (int y = Math.max(0, drawn[1]), ye = Math.min(l.h, drawn[3]); y < ye; y++) {
                Arrays.fill(px, y * l.w + Math.max(0, drawn[0]), y * l.w + Math.min(l.w, drawn[2]), 0);
            }
        }
        scratch.give(pm);
    }

    /** フレームの終わり（例外でも）: 描く先を画面へ戻す。描き終えていなければ画素は不定なので次は全面。 */
    void end(boolean done) {
        if (!active) return;
        if (!done) segments.abandon();
        for (Surface l : layers) {
            if (l == null || l.draw == null) continue;
            l.draw.endFrame();
            if (l.draw.isRootAllocated()) giveBack(l, null); // 描き終えなかった層の作業用の画素
        }
        scratch.endFrame();
        tilePool.trim();
        use(r.screen, screenDamage, false, false);
        r.screen.backdropSource = null;
        active = false;
        damage = null;
        if (!done) fresh = true;
        reordered = false;
        keepLayers = false;
    }

    // ---- 合成 ----

    /**
     * 段と層を描く順に合成の器 {@link TileCompositor} へ登録し、重ねる範囲が掛かる画面のタイルを 1 度に重ねる（M3g-6。バリア 1 つ）。差分の
     * フレームは、どの層の動く範囲にも掛からず描き直してもいないタイル（画面の絵が前のフレームから変わらない。塊は外接矩形へ合わさるので範囲に
     * 入りうる）を飛ばす。重ねた後、動く範囲に掛からないタイルを段から放す（画面がそのタイルの絵を持ち、描き直すまで重ね直さない。Chrome の根の
     * 層の画素を画面が兼ねる形）。
     */
    private void composite(int clearColor) {
        envTiles.reset(w, h);
        for (int m = 0; m < orderN; m++) envTiles.add(envs[4 * m], envs[4 * m + 1], envs[4 * m + 2], envs[4 * m + 3]);
        compositor.begin();
        for (int e = 0; e <= orderN; e++) {
            TileSurface sg = segments.surface(e);
            if (sg != null) compositor.segment(sg);
            if (e == orderN) break;
            Surface l = layers[order[e]];
            if (l == null || !l.present || l.tiles == null) continue;
            compositor.layer(l.tiles, l.toScreen, l.opacity, l.spec != null ? l.spec.blend() : null, l.clip, l.bounds);
        }
        if (full) {
            compositor.allTiles();
        } else {
            regionTiles.reset(w, h);
            for (int k = 0, n = region.size(); k < n; k++) regionTiles.add(region.x0(k), region.y0(k), region.x1(k), region.y1(k));
            if (!regionTiles.isEmpty()) {
                for (int ty = regionTiles.y0() >> TileSurface.SHIFT, tye = (regionTiles.y1() - 1) >> TileSurface.SHIFT; ty <= tye; ty++) {
                    for (int tx = regionTiles.x0() >> TileSurface.SHIFT, txe = (regionTiles.x1() - 1) >> TileSurface.SHIFT; tx <= txe; tx++) {
                        if (regionTiles.isTileDirty(tx, ty) && !held(tx, ty)) compositor.tile(tx, ty);
                    }
                }
            }
        }
        long before = compositor.composited;
        compositor.run(r.screen.root(), clearColor);
        composedPixels = compositor.composited - before;
        segments.dropStill(envTiles, full ? null : rootDamage);
    }

    /**
     * 根へ直に重ねる {@code backdrop-filter} の背景（{@link CpuRaster.BackdropSource}。M3g-9）: 描く順で前の段と層（この走査で描いた層は詰める）を
     * 塗りの色の上に重ね、画面にある今の段の中身を上に重ねた絵を、読む範囲 {@code in} の掛かるタイルだけ {@code into} へ描く。Chrome が背景の
     * フィルターの下の絵を合成の途中の絵から読むのと同じ。読む範囲が根の段の描き直す範囲のタイルに収まらなければ（前の段と今の段のタイルが前の
     * フレームの絵のまま）、背景に不透明でない画素があれば（段へ貼った絵を下の上へ重ねても同じ絵にならない）、このフレームを描き直させる。
     */
    private int[] below(Pixmap into, int[] areas) {
        int[] in = belowIn;
        System.arraycopy(areas, 4, in, 0, 4);
        r.queue.flush();
        for (int m = 0; m < orderN; m++) if (layers[order[m]] != null) pack(layers[order[m]]);
        int tx0 = Math.max(0, in[0]) >> TileSurface.SHIFT, ty0 = Math.max(0, in[1]) >> TileSurface.SHIFT;
        int tx1 = (Math.min(w, in[2]) - 1) >> TileSurface.SHIFT, ty1 = (Math.min(h, in[3]) - 1) >> TileSurface.SHIFT;
        int[] out = belowOut;
        out[0] = tx0 << TileSurface.SHIFT;
        out[1] = ty0 << TileSurface.SHIFT;
        out[2] = Math.min(w, (tx1 + 1) << TileSurface.SHIFT);
        out[3] = Math.min(h, (ty1 + 1) << TileSurface.SHIFT);
        if (tx1 < tx0 || ty1 < ty0) return out;
        if (!full && !covered(tx0, ty0, tx1, ty1)) {
            missed = true; // 前の段と今の段の、範囲の外のタイルは前のフレームの絵（このフレームの中身ではない）
        }
        compositor.begin();
        for (int e = 0; e < seg; e++) {
            TileSurface sg = segments.surface(e);
            if (sg != null) compositor.segment(sg);
            Surface l = e < orderN ? layers[order[e]] : null;
            if (l != null && l.present && l.tiles != null) compositor.layer(l.tiles, l.toScreen, l.opacity, l.spec != null ? l.spec.blend() : null, l.clip, l.bounds);
        }
        for (int ty = ty0; ty <= ty1; ty++) for (int tx = tx0; tx <= tx1; tx++) compositor.tile(tx, ty);
        compositor.run(into, r.clearColor());
        int[] bp = into.pixels(), sp = r.screen.root().pixels();
        boolean opaque = true;
        for (int y = Math.max(0, in[1]), ye = Math.min(h, in[3]); y < ye; y++) {
            for (int x = Math.max(0, in[0]), xe = Math.min(w, in[2]), i = y * w + x; x < xe; x++, i++) {
                int c = sp[i];
                int b = c == 0 ? bp[i] : SoftShapes.over(c, bp[i]);
                bp[i] = b;
                if ((b >>> 24) != 0xFF) opaque = false;
            }
        }
        if (!opaque) {
            translucentRead = true;
            missed = true;
        }
        return out;
    }

    /** タイル {@code [tx0, tx1] × [ty0, ty1]} が全て根の段の描き直す範囲に入っているか。 */
    private boolean covered(int tx0, int ty0, int tx1, int ty1) {
        for (int ty = ty0; ty <= ty1; ty++) for (int tx = tx0; tx <= tx1; tx++) if (!rootDamage.isTileDirty(tx, ty)) return false;
        return true;
    }

    /**
     * 前のフレームの、段を区切る保つ層の動く範囲（CSS px の矩形を 4 語ずつ。無ければ null。M3g-9）: 走査器は、背景のフィルターの読む範囲が
     * これに掛かれば、その要素を描き直す範囲に入れる（下の層が動けば背景が変わる）。
     */
    float[] movingBounds() {
        if (!enabled || shape == null || orderN == 0) return null;
        if (moving.length != 4 * orderN) moving = new float[4 * orderN];
        float dpr = r.dpr;
        for (int k = 0; k < 4 * orderN; k++) moving[k] = envs[k] / dpr;
        return moving;
    }

    /** 差分のフレームで、タイル {@code (tx, ty)} の画面の絵が前のフレームのままか（どの層の動く範囲にも掛からず、描き直していない）。 */
    private boolean held(int tx, int ty) {
        return !envTiles.isTileDirty(tx, ty) && !rootDamage.isTileDirty(tx, ty);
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

    /** 描く先を今の根の段にする。 */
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

    /** 形 {@code next} の位置へ、同じ鍵の層の置き場を移す（中身は描き直す。前のフレームの並びは比べない。越えた印は下ろす）。 */
    private void remap(Layerization.Shape next) {
        Surface[] out = new Surface[next.keys().length];
        if (shape != null) {
            for (int i = 0; i < layers.length; i++) {
                int j = Arrays.binarySearch(next.keys(), shape.keys()[i]);
                if (j >= 0) out[j] = layers[i];
                else if (layers[i] != null && layers[i].tiles != null) layers[i].tiles.clearAll();
            }
        }
        for (Surface l : out) if (l != null) l.escaped = false;
        layers = out;
        orderN = 0;
        prevOrderN = 0;
    }

    /** 画素を全て捨てる（層を保たなくなった・描き終えなかった）。次に保つフレームは全面。 */
    private void drop() {
        segments.drop();
        for (Surface l : layers) if (l != null && l.tiles != null) l.tiles.clearAll();
        layers = new Surface[0];
        scratch.drop();
        tilePool.trim();
        shape = null;
        orderN = 0;
        prevOrderN = 0;
        fresh = true;
    }
}
