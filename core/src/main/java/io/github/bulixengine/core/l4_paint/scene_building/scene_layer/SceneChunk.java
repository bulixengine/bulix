package io.github.bulixengine.core.l4_paint.scene_building.scene_layer;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@link SceneChildren} の 32 子単位の不変チャンク（計画書 §3.4）。
 *
 * <p>{@link #source} はこのチャンクを作った {@link FlowChunk}（均質なチャンクでない場合や OOF を差し込んだ場合は null）。
 * 同じ {@code FlowChunk} かつ配下の {@code BoxNode} が最新の木で分岐していなければ、チャンク全体をそのまま（{@code ==}）使い回す。</p>
 *
 * <p><b>組んでいないチャンク</b>（BX-271。計画書 §1.12 決定 BI）: スクロールの窓と先読みの帯の外のチャンクは層を組まず、入力
 * （{@link #input} の断片の並びと、子ごとの最新の箱）・包含矩形（断片の縦の範囲）・到達範囲だけを持つ（{@link #layers} は空、
 * {@link #isUnbuilt}）。描く・当たり判定・描き直す範囲は組んだ層だけを読む。窓の外を読む問い（要素の位置・フォーカスの巡回・
 * メディア）は {@link #readLayers} でその場で層に組み、組んだ層は記憶しない（§2.3 の鍵の外の記憶を作らない）。</p>
 */
public final class SceneChunk {
    public static final SceneChunk[] NO_CHUNKS = new SceneChunk[0];

    public final FlowChunk source;
    public final float minX, minY, maxX, maxY;
    public final SceneLayer[] layers;
    public final int propagatedLayers;
    public final boolean anchoredBelow;
    public final boolean propagatesBlend;
    public final SceneLayer[] stickyDescendants;
    /**
     * 自身または子孫の包含矩形が描く位置を表さないか（sticky・アンカー追従・Top Layer・{@code content-visibility: auto}・縦書きの包み箱。
     * カリング除外判定）。静的な変形は包含矩形に入り、補間は動いている間だけ外す（BX-236。{@code MovingLayers}）。
     */
    public final boolean hasDynamicBounds;
    /** 自身または子孫が補間（アニメーション・遷移）を宣言しているか（{@link SceneLayer#declaresMotion}）。 */
    public final boolean declaresMotion;
    /** 自身または子孫が {@code will-change} で層にする印を持つか（{@link SceneLayer#hintsLayer}。BX-297）。 */
    public final boolean hintsLayer;
    /** 層か子孫が {@code backdrop-filter} を持つか（BX-228。シーンを全部たどらずに答える）。 */
    public final boolean backdropBelow;
    /**
     * 親の流れのこのチャンクの子の到達範囲（{@code ScrollableOverflow#chunk}。チャンクの原点から。{@link #source} があり使い回せる値のときだけ。
     * 無ければ null）。同じ {@link #source} でチャンクを使い回す親は、8,000 子の流れでも中を下りずに自分の到達範囲を求める（BX-228）。
     */
    public final float[] overflow;
    /**
     * 中の層の部分木が持つ節の番号の範囲（{@link SceneLayer#nodeLo}・{@link SceneLayer#nodeHi}。BX-237B。無ければ {@code nodeLo > nodeHi}）。
     * 節から層を引く問い（{@code SceneNodeSearch}）が、番号を含まないチャンクへ下りない。
     */
    public final int nodeLo, nodeHi;
    /** 中の層の部分木が宣言した補間の長さの最大（{@link SceneLayer#motionMs}。BX-237B）。 */
    public final int motionMs;
    /** 中の層の部分木が描く項目の数の上限（{@link SceneLayer#items}。0・1・2 は 2 つ以上。組んでいないチャンクは 2）。 */
    public final byte items;
    /** 自分が組んでいないチャンクか、中の層の部分木に組んでいないチャンクがあるか（BX-271。窓を持つ層をたどる問いの足切り）。 */
    public final boolean unbuiltBelow;
    /** 中の層が通す列を受けたか（{@link LayerSource#routes}。BX-313 ①）。親はこのチャンクを使い回さず組み直す（項が替われば層が持つ列も替わる）。 */
    public final boolean routed;
    /** 組んでいないチャンクの入力の断片の並び（組んだチャンクは null。鍵 {@link #source} は箱が分岐していれば null だが、こちらは常に持つ）。 */
    public final FlowChunk input;
    /** 組んでいないチャンクの子ごとの最新の箱（{@code input.frags[i].box} の最新の木の箱）。 */
    public final BoxNode[] latest;
    /** 組んでいないチャンクを層に組む文脈（組んだチャンクは null）。 */
    final UnbuiltSource from;
    /** 組んでいないチャンクの子の文脈（親が flex・grid か・浮動を止める親か。親の {@code display} で決まる）。 */
    public final boolean flexGrid, blocksFloat;

    private SceneChunk(FlowChunk source, SceneLayer[] layers, float minX, float minY, float maxX, float maxY,
                       int propagatedLayers, boolean anchoredBelow, boolean propagatesBlend,
                       SceneLayer[] stickyDescendants, boolean hasDynamicBounds, boolean declaresMotion, boolean hintsLayer, boolean backdropBelow,
                       float[] overflow, int nodeLo, int nodeHi, int motionMs, int items, boolean unbuiltBelow, boolean routed,
                       FlowChunk input, BoxNode[] latest, UnbuiltSource from, boolean flexGrid, boolean blocksFloat) {
        this.source = source;
        this.layers = layers;
        this.minX = minX;
        this.minY = minY;
        this.maxX = maxX;
        this.maxY = maxY;
        this.propagatedLayers = propagatedLayers;
        this.anchoredBelow = anchoredBelow;
        this.propagatesBlend = propagatesBlend;
        this.stickyDescendants = stickyDescendants;
        this.hasDynamicBounds = hasDynamicBounds;
        this.declaresMotion = declaresMotion;
        this.hintsLayer = hintsLayer;
        this.backdropBelow = backdropBelow;
        this.overflow = overflow;
        this.nodeLo = nodeLo;
        this.nodeHi = nodeHi;
        this.motionMs = motionMs;
        this.items = (byte) Math.min(2, items);
        this.unbuiltBelow = unbuiltBelow;
        this.routed = routed;
        this.input = input;
        this.latest = latest;
        this.from = from;
        this.flexGrid = flexGrid;
        this.blocksFloat = blocksFloat;
    }

    /**
     * 組んでいないチャンク（BX-271）。{@code source} は使い回しの鍵（箱が分岐していれば null）、{@code input} は断片の並び、{@code latest} は子ごとの
     * 最新の箱、{@code overflow} は親の流れのこのチャンクの到達範囲（{@link #overflow}）。包含矩形は断片の位置と大きさ（塗る範囲は含まない）で、
     * 節の番号の範囲は持たない（節から層を引く問いは組んだ層だけを答える）。
     */
    public static SceneChunk unbuilt(FlowChunk source, FlowChunk input, BoxNode[] latest, float[] overflow, UnbuiltSource from,
                              boolean flexGrid, boolean blocksFloat) {
        float minX = Float.POSITIVE_INFINITY, maxX = Float.NEGATIVE_INFINITY;
        for (int i = 0; i < input.frags.length; i++) {
            minX = Math.min(minX, input.x[i]);
            maxX = Math.max(maxX, input.x[i] + input.frags[i].width);
        }
        float minY = input.top, maxY = input.bottom;
        if (minX > maxX || minY > maxY) { minX = minY = maxX = maxY = 0f; }
        return new SceneChunk(source, SceneLayer.NO_LAYERS, minX, minY, maxX, maxY, 0, false, false, SceneLayer.NO_LAYERS,
                false, false, false, false, source != null ? overflow : null, Integer.MAX_VALUE, 0, 0, 2, true, false,
                input, latest, from, flexGrid, blocksFloat);
    }

    /** 層を組んでいないチャンクか（BX-271。{@link #layers} は空）。 */
    public boolean isUnbuilt() {
        return from != null;
    }

    /**
     * 読み手が読む層（BX-271）: 組んだチャンクは {@link #layers}、組んでいないチャンクはその場で入力から組んだ層（窓は掛けず、中は全部組む。
     * 記憶しない）。{@code withOps} が偽なら描画命令を作らない（位置・寸法・スタイルを読む問い）。シーンを組む論理の側だけが呼ぶ。
     */
    public SceneLayer[] readLayers(boolean withOps) {
        return from == null ? layers : from.build(this, withOps);
    }

    public static SceneChunk of(FlowChunk source, SceneLayer[] layers) {
        return of(source, layers, null);
    }

    /** {@code overflow} は親の流れのこのチャンクの子の到達範囲（{@link #overflow}。{@code source} が null なら持たない）。 */
    public static SceneChunk of(FlowChunk source, SceneLayer[] layers, float[] overflow) {
        float[] ov = source != null ? overflow : null;
        if (layers == null || layers.length == 0) {
            return new SceneChunk(source, SceneLayer.NO_LAYERS, 0f, 0f, 0f, 0f, 0, false, false, SceneLayer.NO_LAYERS, false, false, false, false, ov,
                    Integer.MAX_VALUE, 0, 0, 0, false, false, null, null, null, false, false);
        }
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        int prop = 0, lo = Integer.MAX_VALUE, hi = 0, motionMs = 0, items = 0;
        boolean anch = false, blend = false, dyn = false, motion = false, hints = false, backdrop = false, unbuilt = false, routed = false;
        SceneLayer[] singleStickies = null;
        List<SceneLayer> multiStickies = null;
        for (SceneLayer l : layers) {
            minX = Math.min(minX, l.x + l.boundsMinX);
            minY = Math.min(minY, l.y + l.boundsMinY);
            maxX = Math.max(maxX, l.x + l.boundsMaxX);
            maxY = Math.max(maxY, l.y + l.boundsMaxY);
            prop |= l.propagatedLayers();
            anch |= l.anchoredBelow();
            blend |= l.propagatesBlend();
            dyn |= l.hasDynamicBounds();
            motion |= l.declaresMotion();
            hints |= l.hintsLayer();
            backdrop |= l.backdropBelow();
            unbuilt |= l.children.unbuiltBelow;
            routed |= l.source().routes != null;
            if (l.nodeLo() < lo) lo = l.nodeLo();
            if (l.nodeHi() > hi) hi = l.nodeHi();
            if (l.declaresMotion() && l.motionMs() > motionMs) motionMs = l.motionMs();
            if (items < 2) items += l.items;
            SceneLayer[] st = l.bubbledStickies();
            if (st.length > 0) {
                if (singleStickies == null && multiStickies == null) {
                    singleStickies = st;
                } else {
                    if (multiStickies == null) {
                        multiStickies = new ArrayList<>(Arrays.asList(singleStickies));
                        singleStickies = null;
                    }
                    for (SceneLayer s : st) multiStickies.add(s);
                }
            }
        }
        if (minX > maxX) { minX = minY = maxX = maxY = 0f; }
        SceneLayer[] stickies = multiStickies != null ? multiStickies.toArray(SceneLayer.NO_LAYERS)
                : singleStickies != null ? singleStickies : SceneLayer.NO_LAYERS;
        return new SceneChunk(source, layers, minX, minY, maxX, maxY, prop, anch, blend, stickies, dyn, motion, hints, backdrop, ov,
                lo, hi, motionMs, items, unbuilt, routed, null, null, null, false, false);
    }

    public int size() {
        return layers.length;
    }
}
