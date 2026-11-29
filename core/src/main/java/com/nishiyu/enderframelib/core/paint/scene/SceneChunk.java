package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.layout.fragment.FlowChunk;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@link SceneChildren} の 32 子単位の不変チャンク（計画書 §3.4）。
 *
 * <p>{@link #source} はこのチャンクを作った {@link FlowChunk}（均質なチャンクでない場合や OOF を差し込んだ場合は null）。
 * 同じ {@code FlowChunk} かつ配下の {@code BoxNode} が最新の木で分岐していなければ、チャンク全体をそのまま（{@code ==}）使い回す。</p>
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
    public final int anonChain;
    /**
     * 自身または子孫の包含矩形が描く位置を表さないか（sticky・アンカー追従・Top Layer・{@code content-visibility: auto}・縦書きの包み箱。
     * カリング除外判定）。静的な変形は包含矩形に入り、補間は動いている間だけ外す（M3b-4.26。{@link MovingLayers}）。
     */
    public final boolean hasDynamicBounds;
    /** 自身または子孫が補間（アニメーション・遷移）を宣言しているか（{@link SceneLayer#declaresMotion}）。 */
    public final boolean declaresMotion;
    /** 層か子孫が {@code backdrop-filter} を持つか（M3b-4c-2b-3a。シーンを全部たどらずに答える）。 */
    public final boolean backdropBelow;
    /**
     * 親の流れのこのチャンクの子の到達範囲（{@code ScrollableOverflow#chunk}。チャンクの原点から。{@link #source} があり使い回せる値のときだけ。
     * 無ければ null）。同じ {@link #source} でチャンクを使い回す親は、8,000 子の流れでも中を下りずに自分の到達範囲を求める（M3b-4c-2b-3a）。
     */
    public final float[] overflow;
    /**
     * 中の層の部分木が持つ節の番号の範囲（{@link SceneLayer#nodeLo}・{@link SceneLayer#nodeHi}。M3b-4.27b。無ければ {@code nodeLo > nodeHi}）。
     * 節から層を引く問い（{@link SceneNodeSearch}）が、番号を含まないチャンクへ下りない。
     */
    public final int nodeLo, nodeHi;
    /** 中の層の部分木が宣言した補間の長さの最大（{@link SceneLayer#motionMs}。M3b-4.27b）。 */
    public final int motionMs;

    private SceneChunk(FlowChunk source, SceneLayer[] layers, float minX, float minY, float maxX, float maxY,
                       int propagatedLayers, boolean anchoredBelow, boolean propagatesBlend,
                       SceneLayer[] stickyDescendants, int anonChain, boolean hasDynamicBounds, boolean declaresMotion, boolean backdropBelow,
                       float[] overflow, int nodeLo, int nodeHi, int motionMs) {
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
        this.anonChain = anonChain;
        this.hasDynamicBounds = hasDynamicBounds;
        this.declaresMotion = declaresMotion;
        this.backdropBelow = backdropBelow;
        this.overflow = overflow;
        this.nodeLo = nodeLo;
        this.nodeHi = nodeHi;
        this.motionMs = motionMs;
    }

    public static SceneChunk of(FlowChunk source, SceneLayer[] layers) {
        return of(source, layers, null);
    }

    /** {@code overflow} は親の流れのこのチャンクの子の到達範囲（{@link #overflow}。{@code source} が null なら持たない）。 */
    public static SceneChunk of(FlowChunk source, SceneLayer[] layers, float[] overflow) {
        float[] ov = source != null ? overflow : null;
        if (layers == null || layers.length == 0) {
            return new SceneChunk(source, SceneLayer.NO_LAYERS, 0f, 0f, 0f, 0f, 0, false, false, SceneLayer.NO_LAYERS, 0, false, false, false, ov,
                    Integer.MAX_VALUE, 0, 0);
        }
        float minX = Float.POSITIVE_INFINITY, minY = Float.POSITIVE_INFINITY;
        float maxX = Float.NEGATIVE_INFINITY, maxY = Float.NEGATIVE_INFINITY;
        int prop = 0, anon = 0, lo = Integer.MAX_VALUE, hi = 0, motionMs = 0;
        boolean anch = false, blend = false, dyn = false, motion = false, backdrop = false;
        SceneLayer[] singleStickies = null;
        List<SceneLayer> multiStickies = null;
        for (SceneLayer l : layers) {
            minX = Math.min(minX, l.x + l.boundsMinX);
            minY = Math.min(minY, l.y + l.boundsMinY);
            maxX = Math.max(maxX, l.x + l.boundsMaxX);
            maxY = Math.max(maxY, l.y + l.boundsMaxY);
            prop |= l.propagatedLayers;
            anch |= l.anchoredBelow();
            blend |= l.propagatesBlend();
            dyn |= l.hasDynamicBounds();
            motion |= l.declaresMotion();
            backdrop |= l.backdropBelow();
            anon += l.anonChain;
            if (l.nodeLo() < lo) lo = l.nodeLo();
            if (l.nodeHi() > hi) hi = l.nodeHi();
            if (l.declaresMotion() && l.motionMs > motionMs) motionMs = l.motionMs;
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
        return new SceneChunk(source, layers, minX, minY, maxX, maxY, prop, anch, blend, stickies, anon, dyn, motion, backdrop, ov,
                lo, hi, motionMs);
    }

    public int size() {
        return layers.length;
    }
}
