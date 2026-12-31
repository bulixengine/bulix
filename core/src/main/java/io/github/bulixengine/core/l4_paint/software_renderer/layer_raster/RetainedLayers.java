package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.DamageRegion;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.LayerScratch;
import io.github.bulixengine.core.l4_paint.software_renderer.pixel_effects.StageRanges;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.CpuRaster;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.strip_raster.ItemClips;
import io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor.TileSurface;
import io.github.bulixengine.core.l4_paint.scene_traversal.LayerContext;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.LayerDamage;
import io.github.bulixengine.core.l4_paint.scene_traversal.damage_tracking.SceneDamage;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Resolved;
import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ScissorSet;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuClip;
import io.github.bulixengine.core.l4_paint.renderer_ports.LayerStore;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.DisplayScene;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.LayerCost;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.PropertyTrees;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

import java.util.Arrays;
import java.util.Objects;

/**
 * 保つ層の簿記（BX-300〜BX-306 の CPU の描画器から、BX-296 で描画器に依らない形にした。計画書 §1.20 決定 CI〜CP・§2.3 の L4b）: 層割り
 * （{@link Layerization}）の層ごとの画素（層の局所の座標）と、層の間の描画順の区間（段。画面と同じ座標）の画素を置き場（{@link LayerStore}。CPU は
 * 疎なタイルの {@link CpuLayerStore}、GPU はテクスチャ）に持たせ、毎フレームは振り分けた範囲（{@link LayerDamage}・根の段の範囲）だけを描き直して、
 * 走査の後に段と層を描く順に重ねさせる。保つ層の変形・不透明度が変わっただけのフレームは、層の前と今の範囲を重ね直すだけで、層と段の中身を描かない。
 *
 * <p><b>鍵</b>: 置き場は層割りの形（{@link Layerization#shape}）の鍵の列だけ。層が出入りすれば（鍵の列が違う）同じ鍵の置き場を移して全部を描き直す。
 * 倍率だけが違えばその層だけを描き直す（局所の姿勢が違う）。層ごとの画素は、層の画素の大きさと局所の姿勢が同じ間だけ使う。層の中身が変わったかは
 * 走査器が振り分けた範囲で決め、別の照合を持たない。重ねる範囲は、根の段の範囲と、姿勢・不透明度・クリップ・中身の変わった層の前と今の範囲。前の
 * フレームの層の並び・動く範囲・姿勢・範囲は比べる相手として持つ（並びか動く範囲の掛かるタイルが変われば全部を描き直す。動く範囲はタイルの格子へ
 * 外へ広げて持つ。BX-306）。</p>
 *
 * <p><b>描く先</b>: 段の項目は画面と同じ座標の描画器の画面の画素（GPU では CPU が塗る項目の画素）へ、層の項目は層の大きさの描く先 {@link Surface#draw}
 * へ描く。置き場は描く先の切り替えを {@link LayerStore#openSegment}・{@link LayerStore#openLayer} で知る。見た目は Chrome の合成と同じ: 層の画素を
 * 双一次で写し、層自身のフィルターは局所の座標で 1 度だけかけて持ち、不透明度・混合・祖先の切り抜きは重ねるときに掛ける。スレッドセーフではない。</p>
 */
public final class RetainedLayers {
    /** 保つ層 1 つの描く先と、今と前のフレームの重ね方。 */
    static final class Surface {
        /** 中身を描く先（層の画素の大きさ。CPU の画素は描くフレームだけ借りる）。 */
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
        /** グループの効果の内側の層（段を区切らず、祖先のグループの層へ描く順の所で写す。{@link #paste}。BX-303）。 */
        boolean nested;
        /** このフレームに描き直す範囲（層の画素の鋏。null なら全部。{@link #redrawOf}）。{@link #tiles} なら汚れたタイルから引く。 */
        int[] redraw;
        /** 描き直す範囲を汚れたタイルの矩形で答える（CPU の置き場はタイルの全部を描く。{@link #use}）。 */
        boolean tiles;
        /** 汚れたタイルの矩形を書く配列（使い回す。{@link #redrawOf}）。 */
        int[] tileRects = new int[16];
    }

    private static final GpuClip[] NO_CLIPS = {};

    final SceneRasterizer r;
    final LayerStore store;
    final int w, h;
    /** 描画器の画面の範囲（保つ層の無いフレームの描き直す範囲。走査の後に戻す）。 */
    private final DamageRegion screenDamage;
    final DamageRegion rootDamage = new DamageRegion();
    private final ScissorSet scissors = new ScissorSet();
    private final ScissorSet region = new ScissorSet();
    final LayerScratch scratch = new LayerScratch();
    /** 置き場が層割りを拒んだ理由と再び試す入力（BX-313E。CPU と GPU で共有）。 */
    final RetainRefusal refusal = new RetainRefusal();
    Surface[] layers = new Surface[0];
    private Layerization.Shape shape;
    int[] order = new int[8];
    private int[] prevOrder = new int[8];
    /** 描く順の位置ごとの層の動く範囲（4 語ずつ）と前のフレームのもの。 */
    int[] envs = new int[32];
    private int[] prevEnvs = new int[32];
    int orderN, seg;
    private int prevOrderN;
    /**
     * このフレームは層を保つ・根の段を全部描き直す・層の画素も全部描き直す・画面に層を重ねた範囲の分からない絵がある（描き終えなかった・
     * 予算や拒否で画素を捨てた後。初めは層を重ねていないので偽: 画面の絵の有無は走査器の範囲〈初めと描き終えなかった後は全面〉と置き場が決める）。
     */
    boolean active, full;
    private boolean layersFull, fresh;
    /**
     * 走査の後に層の並びか動く範囲が前と違った。同じフレームの描き直しは前と今の動く範囲（{@link #extra}）の段だけを描き、層は 1 度目の走査の
     * 中身のまま使う（{@code rewalkAll} なら段の全面）。
     */
    private boolean reordered, keepLayers, rewalkAll;
    /** 次の走査の根の段へ足す範囲（層の出入り・並びの変化で、前と今の動く範囲。BX-313F）。 */
    private final StageRanges extra = new StageRanges();
    private LayerDamage damage;
    private final double[] scratch4 = new double[4];
    private final float[] repaint = new float[4];
    /** 層を保つか（既定は真。比較の基準を作る切り替え）。 */
    boolean enabled = true;

    public void enabled(boolean v) { enabled = v; }
    /** 保つ層を画面に見える窓だけ画素にするか（既定は真）。 */
    boolean windows = true;

    public void windows(boolean v) { windows = v; }
    /** 保つ値打ちのある層だけを保つか（既定は真）。 */
    boolean byCost = true;

    public void byCost(boolean v) { byCost = v; }
    /** 保つ値打ちを決める重み（null なら置き場の重み。別の描画器〈層を写す GPU〉と同じ層を保って画素を比べる基準。BX-313G）。 */
    LayerCost.Weights weights;

    public void weights(LayerCost.Weights v) { weights = v; }
    /** 重ねる範囲が動く範囲を越えた数（診断と試験。0 であるべき）。 */
    long escapes;

    public long escapes() { return escapes; }
    /** 窓が動いて置き場の画素をずらした数（BX-313F。診断と試験）。 */
    long shifts;
    /** 直前の {@link #shift} でずらした画素の数（層の画素）。 */
    private int shiftX, shiftY;
    /** 保つ層の全部を描き直した数（BX-313F。診断と試験）。 */
    long fullRedraws;

    public long fullRedraws() { return fullRedraws; }
    private final ScrollLayerization scrollLayers = new ScrollLayerization();
    /** 前のフレームの層の動く範囲（CSS px。{@link #movingBounds}）。 */
    private float[] moving = new float[0];

    /** 画面の描画器 {@code r} の簿記。置き場は {@code store}（null なら CPU の疎なタイル {@link CpuLayerStore}）。 */
    RetainedLayers(SceneRasterizer r, LayerStore store) {
        this.r = r;
        this.w = r.screen.width();
        this.h = r.screen.height();
        this.screenDamage = r.damage;
        this.store = store != null ? store : new CpuLayerStore(this);
    }

    /** 保ち方の設定を {@code from} と同じにする（大きさを変えた部品。保っていた画素は引き継がない）。 */
    void settings(RetainedLayers from) {
        enabled = from.enabled;
        windows = from.windows;
        byCost = from.byCost;
        weights = from.weights;
        if (store instanceof CpuLayerStore cpu && from.store instanceof CpuLayerStore was) cpu.squash(was.squash());
    }

    /** 今保っている層の鍵の列（試験。スクロールの中身の層の鍵は負。保っていなければ空）。 */
    public int[] heldKeys() { return shape == null ? new int[0] : shape.keys().clone(); }

    /** CPU の置き場（CPU の描画器の切り替えと試験）。 */
    public CpuLayerStore cpu() { return (CpuLayerStore) store; }

    /** シーン {@code scene} と動的な値 {@code p} の時刻 {@code now} の層割り（スクロールの中身の層を足したもの。BX-313F。{@link ScrollLayerization}）。 */
    Layerization wanted(DisplayScene scene, PropertyTrees p, double now) {
        return enabled ? scrollLayers.at(scene, p, now) : p.transform.layers().at(now);
    }

    /** 層割り {@code wanted} のうち、シーンが変わらなければ保つ層（試験の問い合わせ。拒否の記録を変えない）。 */
    public Layerization afford(Layerization wanted) {
        return afford(wanted, null, false);
    }

    /**
     * 層割り {@code wanted} のうち保つ層（走査の始め）: 保つ値打ちのある層を、採る順に、置き場のバイトの上限に収まる所まで（値で決まる）。前に
     * 置き場が拒んだ事情が同じなら保たない（{@link RetainRefusal}。{@code damage} はこのフレームのシーンの違い。null は同じフレームの描き直し）。
     */
    Layerization afford(Layerization wanted, SceneDamage.Rects damage) {
        return afford(wanted, damage, true);
    }

    private Layerization afford(Layerization wanted, SceneDamage.Rects damage, boolean evaluate) {
        if (wanted.isEmpty() || !enabled || !store.accepts(wanted)) return Layerization.NONE;
        if (refusal.holds(wanted, damage, store, r.dpr, evaluate)) return Layerization.NONE;
        if (store.pastes()) wanted = wanted.pasted(); // 段を持たない置き場: 全ての層を描く順の所で写す（BX-296）
        if (byCost && weights != null) wanted = wanted.keeping(wanted.pasted().promoted(weights)); // 比較の基準: 層を写す GPU と同じ層
        else if (byCost) wanted = wanted.promoted(store.costWeights()); // 保つ値打ちのある重い層だけ（BX-301 ④。重みは描画器ごと。BX-313G）
        if (wanted.isEmpty()) return Layerization.NONE;
        return wanted.first(store.affordable(wanted));
    }

    /** 保つ層の窓を決める合成の先（画面）の大きさ（{@code Painter#compositeSize}。窓を絞らない切り替えなら null）。 */
    int[] compositeSize() { return windows ? new int[]{w, h} : null; }

    /** このフレームが層を保っているか（{@link #begin} から {@link #end} まで）。 */
    boolean active() { return active; }

    /**
     * 走査器が範囲を決めた（{@code rects} は根の段の範囲。null なら全面）。層割りが空なら保たない（前に保っていたら画素を捨て、前の動く範囲と
     * 層の範囲を根の段の範囲へ足す）で偽を返す。そうでなければ根の段の範囲を置き場へ知らせ、描く先を最初の段にして真を返す。保つ層が 0 から
     * 入るフレームも、前の画面の絵がある限り全面にしない（層は全部を描き、根の段は走査の後に今の動く範囲を足して同じフレームで描き直す。BX-313K）。
     */
    boolean begin(SceneDamage.Rects rects, LayerDamage ld) {
        Layerization lz = ld.layers();
        if (lz.isEmpty()) {
            if (shape != null) leave(rects);
            return false;
        }
        boolean renewed = shape == null || !Arrays.equals(lz.shape().keys(), shape.keys());
        if (renewed) { // 層が出入りした: 同じ鍵の置き場は使い回し、層は全部を、根の段は前の動く範囲と層の範囲を描き直す（今の範囲は走査の後に足す）
            held(extra);
            remap(lz.shape());
        } // 倍率だけが違えば、その層だけが局所の姿勢の違いで作り直す（走査器の範囲も全面。LayerDamage）
        shape = lz.shape();
        if (layers.length != lz.size()) layers = Arrays.copyOf(layers, lz.size());
        active = true;
        full = fresh || (reordered && rewalkAll) || extra.overflowed() || rects == null || rects.full() || !store.keepsPixels();
        layersFull = fresh || renewed; // 根が全面でも、層の中身は走査器が振り分けた範囲で決める（層の全面は LayerDamage が持つ）
        keepLayers = reordered && !fresh;
        fresh = false;
        reordered = false;
        rewalkAll = false;
        damage = ld;
        rootDamage.reset(w, h);
        scissors.reset(w, h);
        if (!full) {
            float dpr = r.dpr;
            for (int k = 0, n = rects.size(); k < n; k++) {
                int x0 = (int) Math.floor(rects.x0(k) * dpr) - 1, y0 = (int) Math.floor(rects.y0(k) * dpr) - 1;
                int x1 = (int) Math.ceil(rects.x1(k) * dpr) + 1, y1 = (int) Math.ceil(rects.y1(k) * dpr) + 1;
                rootDamage.add(x0, y0, x1, y1);
                scissors.add(x0, y0, x1, y1);
            }
            extra.addTo(rootDamage, scissors);
            if (r.cpuOnly()) rootDamage.sealBlocks(); // 散った範囲は重ならない塊に分けて描く（BX-313K）
            else rootDamage.seal();
        }
        extra.clear();
        store.begin(full, full ? null : scissors.toScissor());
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

    /** 前のフレームに層を重ねた範囲（段を区切る層の動く範囲と、層の範囲。グループの内側の層は段を区切らない）を {@code into} へ足す。 */
    private void held(StageRanges into) {
        into.add(envs, orderN);
        for (Surface l : layers) if (l != null && l.prevPresent && l.prevBounds != null) into.add(l.prevBounds, 1);
    }

    /**
     * 保つ層が 0 へ抜けた（BX-313K。以前は根を全面にした）: 画面は段と層を重ねた絵で、層を重ねた範囲（前の動く範囲と層の範囲）の外は段に分けずに
     * 描いた絵と画素まで同じ（{@code RetainedSegments}）なので、その範囲だけを層を保たずに描く範囲 {@code rects} へ足し、画素を捨てる。
     */
    private void leave(SceneDamage.Rects rects) {
        boolean known = !fresh;
        if (rects != null && !rects.full()) {
            if (known) {
                held(extra);
                extra.addTo(rects, r.dpr);
                extra.clear();
            } else {
                rects.setFull("layers-left");
            }
        }
        drop();
        fresh = false; // 層を重ねた範囲はこのフレームで描き直す（描き終えなければ次は全面。SceneRasterizer）
    }

    /** 持っている画素のバイト（置き場と、持ち越す作業用の画素。計測と上限）。 */
    public long heldBytes() {
        return store.heldBytes() + scratch.bytes();
    }

    /** フレームをまたいで持ち越す作業用の画素のバイト（試験。毎フレーム描き直す層が無ければ 0）。 */
    long scratchBytes() { return scratch.bytes(); }

    /** 描く順の位置 {@code m} の保つ層の動く範囲（画面の画素 {@code {x0, y0, x1, y1}}。試験）。 */
    int[] envelopeAt(int m) { return m < orderN ? Arrays.copyOfRange(envs, 4 * m, 4 * m + 4) : null; }

    /** 走査がたどる範囲（{@code Painter#repaintBounds}）: 全面なら null、根の段の範囲が空ならどこでもない所（動く層の中身だけをたどる）。 */
    float[] repaintBounds() {
        if (full) return null;
        float dpr = r.dpr;
        if (store.pastes() && !scissors.isEmpty()) { // 主の描画先の鋏と同じ塊ごと（層を保たない GPU の描画と同じ。外接矩形の間の項目を走査しない）
            float[] out = new float[4 * scissors.size()];
            for (int k = 0, o = 0; k < scissors.size(); k++) {
                out[o++] = scissors.x0(k) / dpr;
                out[o++] = scissors.y0(k) / dpr;
                out[o++] = scissors.x1(k) / dpr;
                out[o++] = scissors.y1(k) / dpr;
            }
            return out;
        }
        if (rootDamage.blockCount() > 1) return SceneRasterizer.blockRects(rootDamage, dpr); // 塊に分けた根の段（BX-313K）
        boolean none = rootDamage.isEmpty();
        repaint[0] = none ? -1e9f : rootDamage.x0() / dpr;
        repaint[1] = none ? -1e9f : rootDamage.y0() / dpr;
        repaint[2] = none ? -1e9f : rootDamage.x1() / dpr;
        repaint[3] = none ? -1e9f : rootDamage.y1() / dpr;
        return repaint; // 走査器は写して使う（次の呼び出しまで有効）
    }

    /** 保つ層 {@code i} のこのフレームに描き直す範囲（層の画素の鋏 {@code {x, y, 幅, 高さ}} の列。全部なら null。{@link Painter#layerRedraw}）。 */
    int[] redrawOf(int i) {
        Surface l = active && i >= 0 && i < layers.length ? layers[i] : null;
        if (l == null || !l.partial) return null;
        if (!l.tiles) return l.redraw;
        int n = l.damage.dirtyTileRects(l.tileRects);
        if (n > l.tileRects.length) n = l.damage.dirtyTileRects(l.tileRects = new int[n]);
        java.util.Arrays.fill(l.tileRects, n, l.tileRects.length, 0); // 余りは大きさ 0 の矩形（Painter#layerRedraw）
        return l.tileRects;
    }

    /** 次に描く項目の属する保つ層（根の段は -1）。 */
    void target(int layer) {
        if (!active) return;
        r.queue.flush();
        if (layer < 0 || layer >= layers.length || layers[layer] == null) {
            useRoot();
            return;
        }
        Surface l = layers[layer];
        store.openLayer(layer);
        use(l.draw, l.damage, l.partial, true);
    }

    /**
     * 保つ層 {@code i} の錨（描く順）: 置き場を用意して振り分けた範囲を知らせ（大きさか局所の姿勢が変われば作り直して全面）、重ね方（根の座標への
     * 姿勢・不透明度・混合・祖先の切り抜き）と動く範囲 {@code envelope}（画面の画素。null なら画面の全部）を決め、根の段を次へ進める。答えは
     * 層の中身を描くか（描き直す範囲が空なら偽。走査器は層の項目を描かない）。
     */
    boolean layer(int i, PaintItem anchor, LayerContext.Item ctx, Matrix2D local, int lw, int lh, int[] envelope) {
        if (!active || i >= layers.length) return true;
        r.queue.flush();
        Surface l = layers[i];
        if (l == null) l = layers[i] = new Surface();
        boolean made = store.prepare(i, lw, lh);
        SceneDamage.Rects d = damage.of(i);
        // 層自身のフィルターは画素にかけてから持つ（かける前の画素を持たない）ので、中身が少しでも変われば全部を描き直す
        LayerSpec spec = anchor.layer();
        boolean filters = spec != null && !spec.filters().isEmpty(), draws = true;
        // 窓がずれたら画素をずらす（中身の違いがあっても。範囲は前のフレームの層の座標のものもあるので、ずらした先も描き直す。BX-313K）
        int[] exposed = made || layersFull || keepLayers || filters || d.full() ? null : shift(i, l, local, lw, lh);
        boolean rebuild = exposed == null && (made || l.draw == null || l.w != lw || l.h != lh || !local.equals(l.local));
        if (rebuild) {
            if (l.draw == null || l.w != lw || l.h != lh) l.draw = new CpuRaster(lw, lh, r.screen.filterScratch());
            l.w = lw;
            l.h = lh;
            l.local = local;
        }
        if (keepLayers && !rebuild) { // 並びが変わった描き直し: 層の中身は 1 度目の走査で描いた（何も描かない）
            l.damage.reset(lw, lh);
            l.damage.seal();
            l.partial = true;
            l.redraw = LayerStore.NOTHING;
            l.tiles = false;
            draws = false;
            store.redraw(i, LayerStore.NOTHING, spec, local);
        } else if (layersFull || rebuild || d.full() || (filters && d.size() > 0)) {
            l.partial = false;
            l.dirty = true;
            l.redraw = null;
            l.tiles = false;
            borrow(l);
            fullRedraws++;
            store.redraw(i, null, spec, local);
        } else {
            l.damage.reset(lw, lh);
            scissors.reset(lw, lh);
            for (int k = 0, n = d.size(); k < n; k++) {
                int x0 = (int) Math.floor(d.x0(k)) - 1, y0 = (int) Math.floor(d.y0(k)) - 1, x1 = (int) Math.ceil(d.x1(k)) + 1, y1 = (int) Math.ceil(d.y1(k)) + 1;
                l.damage.add(x0, y0, x1, y1);
                scissors.add(x0, y0, x1, y1);
                if (exposed != null) { // 前の走査の記録（前の窓の座標）が足した範囲は、画素と一緒にずれた所
                    l.damage.add(x0 + shiftX, y0 + shiftY, x1 + shiftX, y1 + shiftY);
                    scissors.add(x0 + shiftX, y0 + shiftY, x1 + shiftX, y1 + shiftY);
                }
            }
            for (int o = 0; exposed != null && o + 3 < exposed.length; o += 4) { // 窓が動いて外から入った範囲（BX-313F）
                l.damage.add(exposed[o], exposed[o + 1], exposed[o + 2], exposed[o + 3]);
                scissors.add(exposed[o], exposed[o + 1], exposed[o + 2], exposed[o + 3]);
            }
            l.damage.seal();
            l.partial = true;
            if (!l.damage.isEmpty()) {
                l.dirty = true;
                borrow(l);
                int[] sc = scissors.toScissor();
                l.redraw = sc;
                l.tiles = store.drawsCpuPixels(); // CPU は振り分けた範囲のタイルの全部を描く（{@link #use}）
                store.redraw(i, sc, spec, local);
            } else {
                l.redraw = LayerStore.NOTHING;
                l.tiles = false;
                draws = false;
                store.redraw(i, LayerStore.NOTHING, spec, local);
            }
        }
        Resolved dev = ctx.resolved();
        Matrix2D inv = local.invert();
        l.toScreen = inv != null ? dev.pose().multiply(inv) : null;
        l.nested = damage.layers().nested(i);
        // グループの内側の層は自分の不透明度だけを掛けて写す（祖先の不透明度はグループの層が掛ける）
        l.opacity = damage.layers().inGroup(i) ? (dev.anim() != null ? dev.anim().opacity() : 1f) : dev.opacity();
        l.spec = spec;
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
        // GPU の切り抜きの列は GPU の置き場にだけ作る（CPU の置き場は簿記の Surface#clip を読む）
        GpuClip[] gc = store.drawsCpuPixels() ? null : l.clip == null ? NO_CLIPS : l.clip.gpuClips();
        store.place(i, l.toScreen, l.opacity, spec, gc, l.bounds, l.nested);
        if (l.nested) return draws; // 段を区切らない（描く先は根の段のまま。祖先のグループの層は開いている）
        if (orderN == order.length) order = Arrays.copyOf(order, orderN * 2);
        if (4 * orderN + 4 > envs.length) envs = Arrays.copyOf(envs, envs.length * 2);
        if (l.present && envelope != null && !l.escaped && (l.bounds[0] < envelope[0] || l.bounds[1] < envelope[1]
                || l.bounds[2] > envelope[2] || l.bounds[3] > envelope[3])) {
            l.escaped = true; // 走査器の動く範囲の見積もりの外へ出た: 形が変わるまで画面の全部を動く範囲にする（並びの比べで全面になる）
            escapes++;
        }
        boolean all = envelope == null || l.escaped;
        int o = 4 * orderN; // タイルの格子へ外へ広げる（使う所はタイルの単位。比べる値も同じ単位にする）
        envs[o] = all ? 0 : Math.max(0, envelope[0]) >> TileSurface.SHIFT << TileSurface.SHIFT;
        envs[o + 1] = all ? 0 : Math.max(0, envelope[1]) >> TileSurface.SHIFT << TileSurface.SHIFT;
        envs[o + 2] = all ? w : Math.min(w, (Math.max(0, envelope[2]) + TileSurface.SIZE - 1) >> TileSurface.SHIFT << TileSurface.SHIFT);
        envs[o + 3] = all ? h : Math.min(h, (Math.max(0, envelope[3]) + TileSurface.SIZE - 1) >> TileSurface.SHIFT << TileSurface.SHIFT);
        store.envelope(orderN, Arrays.copyOfRange(envs, o, o + 4));
        order[orderN++] = i;
        seg++;
        useRoot();
        return draws;
    }

    /**
     * 層の窓が整数の画素だけ動いた（倍率・回転・大きさは同じ。BX-313F）なら置き場の画素をずらし、窓の外から入った範囲（層の画素の矩形
     * {@code {x0, y0, x1, y1}} を 4 語ずつ）を返す。動いていない・ずらせない（置き場が受け取れないずれ・重ならない）なら null（層の全部を描き直す
     * かは呼び手が決める）。範囲の外の画素は前の窓の同じ中身の画素で、局所の姿勢の小数の部分も同じなので、一から描いた画素と同じ。
     */
    private int[] shift(int i, Surface l, Matrix2D local, int lw, int lh) {
        Matrix2D was = l.local;
        if (l.draw == null || was == null || l.w != lw || l.h != lh || local.equals(was)) return null;
        if (was.a() != local.a() || was.b() != local.b() || was.c() != local.c() || was.d() != local.d()) return null;
        double ex = local.e() - was.e(), ey = local.f() - was.f();
        int dx = (int) Math.rint(ex), dy = (int) Math.rint(ey);
        if (dx != ex || dy != ey || Math.abs(dx) >= lw || Math.abs(dy) >= lh || !store.shift(i, dx, dy)) return null;
        l.local = local;
        shifts++;
        shiftX = dx;
        shiftY = dy;
        int[] out = new int[8];
        int n = 0;
        if (dx != 0) {
            out[n++] = dx > 0 ? 0 : lw + dx;
            out[n++] = 0;
            out[n++] = dx > 0 ? dx : lw;
            out[n++] = lh;
        }
        if (dy != 0) {
            out[n++] = 0;
            out[n++] = dy > 0 ? 0 : lh + dy;
            out[n++] = lw;
            out[n++] = dy > 0 ? dy : lh;
        }
        return Arrays.copyOf(out, n);
    }

    /**
     * グループの効果の内側の層 {@code i} の中身を描き終えた（BX-296。Chrome の render surface）: 今の描く先（根の段の一番内側のグループの層）へ層の
     * 画素を写させる。写すのは根の段の描き直す範囲（フィルターのグループの中はフィルターの届く幅だけ広げた範囲）の中だけ（範囲の外の画面は前の
     * フレームの絵のまま。全面のフレームは層の範囲の全部）。祖先の効果は、グループを閉じるときに写した画素の束にかかる。
     */
    void paste(int i) {
        if (!active || i < 0 || i >= layers.length || layers[i] == null || !layers[i].nested) return;
        Surface l = layers[i];
        r.queue.flush();
        if (!l.present) return;
        int[] b = l.bounds;
        int x0 = b[0], y0 = b[1], x1 = b[2], y1 = b[3];
        if (r.partialActive) {
            DamageRegion d = r.damage;
            if (d.isEmpty()) return;
            int e = r.filterReach();
            if (e == 0 && d.blockCount() > 1) { // 範囲を塊に分けた: 塊ごとに写す（塊の間の画面は前のフレームの絵。BX-313K）
                for (int k = 0; k < d.blockCount(); k++) {
                    int bx0 = Math.max(x0, d.blockX0(k)), by0 = Math.max(y0, d.blockY0(k)), bx1 = Math.min(x1, d.blockX1(k)), by1 = Math.min(y1, d.blockY1(k));
                    if (bx1 > bx0 && by1 > by0) store.paste(i, bx0, by0, bx1, by1);
                }
                return;
            }
            x0 = Math.max(x0, d.x0() - e);
            y0 = Math.max(y0, d.y0() - e);
            x1 = Math.min(x1, d.x1() + e);
            y1 = Math.min(y1, d.y1() + e);
        }
        if (x1 <= x0 || y1 <= y0) return;
        store.paste(i, x0, y0, x1, y1);
    }

    /** 層 {@code l} の中身を描く作業用の画素を借りる（置き場が初めから描くなら、このフレームでまだ借りていなければ）。 */
    private void borrow(Surface l) {
        if (store.drawsCpuPixels() && !l.draw.isRootAllocated()) l.draw.adopt(scratch.take(l.w, l.h));
    }

    /**
     * 走査の後: 描いた層を置き場に仕上げさせ、層の並びか動く範囲が前のフレームと違えば（段の区切りかタイルの併合が変わった）偽を返す（描画器は
     * 全面で描き直す。層は描き直さない）。そうでなければ重ねる範囲を段と層の描く順に重ねさせる。
     */
    boolean finish() {
        if (!active) return true;
        r.queue.flush();
        int packed = store.pack();
        if (packed == LayerStore.GIVE_UP) { // 層を保たずに描き直す（理由と入力を覚え、変わるまで同じ層割りを保たない。BX-313E）
            refusal.record(store);
            end(false);
            drop();
            return false;
        }
        if (packed == LayerStore.REDRAW) {
            reordered = rewalkAll = true;
            return false;
        }
        if (!full) {
            // 段の区切りかタイルの併合が変わった（前と今の動く範囲）・グループの内側に層が現れた（根の段へ貼る範囲）: 根の段で描き直して
            // いなければ、同じフレームでその範囲だけ描き直す
            if (orderN != prevOrderN || !Arrays.equals(order, 0, orderN, prevOrder, 0, prevOrderN) || !Arrays.equals(envs, 0, 4 * orderN, prevEnvs, 0, 4 * orderN)) {
                extra.add(prevEnvs, prevOrderN);
                extra.add(envs, orderN);
            }
            for (Surface l : layers) if (l != null && l.nested && l.present && !l.prevPresent) extra.add(l.bounds, 1);
            if (!extra.coveredBy(rootDamage)) {
                reordered = true;
                return false;
            }
            extra.clear();
        }
        int[] scissor = null;
        if (!full) {
            region.reset(w, h);
            for (int k = 0, n = rootDamage.blockCount(); k < n && !rootDamage.isEmpty(); k++) {
                if (n == 1) region.add(rootDamage.x0(), rootDamage.y0(), rootDamage.x1(), rootDamage.y1());
                else region.add(rootDamage.blockX0(k), rootDamage.blockY0(k), rootDamage.blockX1(k), rootDamage.blockY1(k));
            }
            for (Surface l : layers) {
                if (l == null || l.nested) continue; // グループの内側の層の範囲は、走査器が根の段の範囲に入れた
                boolean moved = l.present != l.prevPresent || l.dirty || (l.present && (!Objects.equals(l.toScreen, l.prevToScreen)
                        || l.opacity != l.prevOpacity || !Objects.equals(l.clip, l.prevClip)));
                if (!moved) continue;
                if (l.prevPresent) region.add(l.prevBounds[0], l.prevBounds[1], l.prevBounds[2], l.prevBounds[3]);
                if (l.present) region.add(l.bounds[0], l.bounds[1], l.bounds[2], l.bounds[3]);
            }
            scissor = region.toScissor();
        }
        long composed = store.composite(scissor, order, orderN);
        if (full) r.fullFrames++; // 診断の数え（重ねた範囲の外の画素は前のフレームのまま）
        else {
            r.partialFrames++;
            r.untouchedPixels += Math.max(0L, (long) w * h - composed);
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
        return true;
    }

    /** 層 {@code l} の作業用の画素を透明へ戻して返す（{@code drawn} は描いた範囲。null なら全部を消す）。 */
    void giveBack(Surface l, int[] drawn) {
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
        store.end(done);
        for (Surface l : layers) {
            if (l == null || l.draw == null) continue;
            l.draw.endFrame();
            if (!l.draw.isRootAllocated()) continue;
            if (store.drawsCpuPixels()) giveBack(l, null); // 描き終えなかった層の作業用の画素
            else l.draw.release(); // GPU の描画器が CPU で塗った項目の画素（重ねて消した。持ち越さない）
        }
        scratch.endFrame();
        use(r.screen, screenDamage, false, false);
        active = false;
        damage = null;
        if (!done) fresh = true;
        reordered = false;
        keepLayers = false;
        rewalkAll = false;
        extra.clear(); // 足す範囲は同じフレームの描き直しだけが使う
    }

    /**
     * 前のフレームの、段を区切る保つ層の動く範囲（CSS px の矩形を 4 語ずつ。無ければ null。BX-305）: 走査器は、背景のフィルターの読む範囲が
     * これに掛かれば、その要素を描き直す範囲に入れる（下の層が動けば背景が変わる）。
     */
    float[] movingBounds() {
        if (!enabled || shape == null || orderN == 0) return null;
        if (moving.length != 4 * orderN) moving = new float[4 * orderN];
        float dpr = r.dpr;
        for (int k = 0; k < 4 * orderN; k++) moving[k] = envs[k] / dpr;
        return moving;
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
        store.openSegment(seg);
        use(r.screen, rootDamage, !full, false);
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
        int[] from = new int[next.keys().length];
        Surface[] out = new Surface[from.length];
        Arrays.fill(from, -1);
        if (shape != null) {
            for (int i = 0; i < layers.length; i++) {
                int j = Arrays.binarySearch(next.keys(), shape.keys()[i]);
                if (j < 0) continue;
                out[j] = layers[i];
                from[j] = i;
            }
        }
        store.remap(from);
        for (Surface l : out) if (l != null) l.escaped = false;
        layers = out;
        orderN = 0;
        prevOrderN = 0;
    }

    /** 走査をやり直すときに渡す範囲（並びの変化は {@code rects} のまま描き直す範囲を足す。置き場が描き直させた・保てなかったなら全面の null）。 */
    SceneDamage.Rects rewalk(SceneDamage.Rects rects) {
        return reordered && !rewalkAll && !fresh ? rects : null;
    }

    /**
     * 画素を全て捨てる（層を保たなくなった・描き終えなかった・予算が返すよう求めた〈BX-313J〉）。層を重ねた範囲を忘れるので、次に保つフレームは
     * 全面（層が 0 へ抜けたフレームは範囲を描き直してから印を下ろす。{@link #leave}）。
     */
    void drop() {
        store.drop();
        layers = new Surface[0];
        scratch.drop();
        shape = null;
        orderN = 0;
        prevOrderN = 0;
        fresh = true;
    }
}
