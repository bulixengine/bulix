package com.nishiyu.enderframelib.core.paint.scene;

import com.nishiyu.enderframelib.core.box.BoxNode;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * {@link SceneLayer} の子のチャンク列（32 子単位の {@link SceneChunk} と各チャンクの親基準の位置、Y 単調性、可視範囲カリング）。
 */
public final class SceneChildren {
    private static final float[] NO_POS = new float[0];
    private static final int[] NO_INTS = new int[0];
    public static final SceneChildren EMPTY = new SceneChildren(SceneChunk.NO_CHUNKS, NO_POS, NO_POS, true, 0, 0, false, false, false, false, NO_INTS,
            null, false, false, null);

    public final SceneChunk[] chunks;
    /** 各チャンクの原点（親の border-box 左上基準）。 */
    public final float[] chunkX, chunkY;
    /** 各チャンクの包含矩形の minY と maxY がともに非減少で並んでいるか（二分探索カリングが可能）。 */
    public final boolean monotonicY;
    /** 組んだ層の数（組んでいないチャンクの子は数えない。M3d-1）。 */
    public final int size;
    public final int propagatedLayers;
    public final boolean anchoredBelow;
    public final boolean propagatesBlend;
    public final boolean hasDynamicBounds;
    /** 子孫が補間（アニメーション・遷移）を宣言しているか（{@link SceneChunk#declaresMotion}）。 */
    public final boolean declaresMotion;
    /** 動的境界を持つ（範囲カリングをバイパスすべき）チャンク添字の昇順配列。 */
    public final int[] unculledChunks;
    /**
     * fieldset の描画される {@code <legend>} の子の箱（無ければ null。M3b-4c-1c）。どの子が描画される legend かは親が子を並べるときに決まる
     * 親の値で、子の層の値に持たない（同じ legend の層が、前に別の legend が入って流れの中の legend に替わっても使い回せる）。
     */
    public final BoxNode legend;
    /** 子孫が {@code backdrop-filter} を持つか（{@link SceneChunk#backdropBelow}）。 */
    public final boolean backdropBelow;
    /** 子の並びか子孫に組んでいないチャンクがあるか（{@link SceneChunk#unbuiltBelow}。M3d-1）。 */
    public final boolean unbuiltBelow;
    /**
     * 子を組んだときのスクロールの窓（{@link SceneWindow}。M3d-1）。{@link #unbuiltBelow} が真の並びだけが持つ（無ければ null）。層の使い回しは、
     * 窓を親から受けた層なら受けた窓が同じときだけ（{@link SceneWindows#reusable}）。
     */
    public final SceneWindow window;

    private SceneChildren(SceneChunk[] chunks, float[] chunkX, float[] chunkY, boolean monotonicY, int size,
                          int propagatedLayers, boolean anchoredBelow, boolean propagatesBlend,
                          boolean hasDynamicBounds, boolean declaresMotion, int[] unculledChunks, BoxNode legend, boolean backdropBelow,
                          boolean unbuiltBelow, SceneWindow window) {
        this.chunks = chunks;
        this.chunkX = chunkX;
        this.chunkY = chunkY;
        this.monotonicY = monotonicY;
        this.size = size;
        this.propagatedLayers = propagatedLayers;
        this.anchoredBelow = anchoredBelow;
        this.propagatesBlend = propagatesBlend;
        this.hasDynamicBounds = hasDynamicBounds;
        this.declaresMotion = declaresMotion;
        this.unculledChunks = unculledChunks;
        this.legend = legend;
        this.backdropBelow = backdropBelow;
        this.unbuiltBelow = unbuiltBelow;
        this.window = unbuiltBelow ? window : null;
    }

    /** 描画される {@code <legend>} の子の箱を {@code box} にしたもの（null なら自分）。 */
    SceneChildren withLegend(BoxNode box) {
        if (box == legend) return this;
        return new SceneChildren(chunks, chunkX, chunkY, monotonicY, size, propagatedLayers, anchoredBelow, propagatesBlend,
                hasDynamicBounds, declaresMotion, unculledChunks, box, backdropBelow, unbuiltBelow, window);
    }

    /** 子を組んだ窓を {@code w} にしたもの（組んでいないチャンクが下に無ければ自分）。 */
    SceneChildren withWindow(SceneWindow w) {
        if (!unbuiltBelow || w == window) return this;
        return new SceneChildren(chunks, chunkX, chunkY, monotonicY, size, propagatedLayers, anchoredBelow, propagatesBlend,
                hasDynamicBounds, declaresMotion, unculledChunks, legend, backdropBelow, true, w);
    }

    /** 子の層 {@code c} が描画される {@code <legend>} か。 */
    public boolean isRenderedLegend(SceneLayer c) {
        return legend != null && c.box == legend;
    }

    public static SceneChildren of(SceneChunk[] chunks, float[] chunkX, float[] chunkY) {
        if (chunks == null || chunks.length == 0) return EMPTY;
        int total = 0, prop = 0, dynCount = 0;
        boolean anch = false, blend = false, mono = true, backdrop = false, motion = false, unbuilt = false;
        float prevMinY = Float.NEGATIVE_INFINITY, prevMaxY = Float.NEGATIVE_INFINITY;
        for (int k = 0; k < chunks.length; k++) {
            SceneChunk c = chunks[k];
            total += c.layers.length;
            prop |= c.propagatedLayers;
            anch |= c.anchoredBelow;
            blend |= c.propagatesBlend;
            backdrop |= c.backdropBelow;
            motion |= c.declaresMotion;
            unbuilt |= c.unbuiltBelow;
            if (c.hasDynamicBounds) dynCount++;
            // 組んでいないチャンクも断片の範囲を包含矩形に持つので、二分探索の並びに入れる（描く側は層が無いので飛ばす）
            if (mono && (c.layers.length > 0 || c.isUnbuilt())) {
                float cMinY = chunkY[k] + c.minY;
                float cMaxY = chunkY[k] + c.maxY;
                if (cMinY < prevMinY || cMaxY < prevMaxY) mono = false;
                prevMinY = cMinY;
                prevMaxY = cMaxY;
            }
        }
        if (total == 0 && !unbuilt) return EMPTY;
        int[] unculled = NO_INTS;
        if (dynCount > 0) {
            unculled = new int[dynCount];
            int idx = 0;
            for (int k = 0; k < chunks.length; k++) {
                if (chunks[k].hasDynamicBounds) unculled[idx++] = k;
            }
        }
        return new SceneChildren(chunks, chunkX, chunkY, mono, total, prop, anch, blend, dynCount > 0, motion, unculled, null, backdrop,
                unbuilt, null);
    }

    /**
     * 子の部分木が持つ節の番号の範囲の下端（{@link SceneChunk#nodeLo} の最小。M3b-4.27b。無ければ {@code nodeLo() > nodeHi()}）。チャンクの値から
     * 求め、子の並びごとの欄は持たない（層 1 つの子の並びが多いので保持ヒープを増やさない）。
     */
    public int nodeLo() {
        int lo = Integer.MAX_VALUE;
        for (SceneChunk c : chunks) if (c.nodeLo < lo) lo = c.nodeLo;
        return lo;
    }

    /** {@link #nodeLo} の上端。 */
    public int nodeHi() {
        int hi = 0;
        for (SceneChunk c : chunks) if (c.nodeHi > hi) hi = c.nodeHi;
        return hi;
    }

    /** 子の部分木が宣言した補間の長さの最大（{@link SceneChunk#motionMs} の最大。M3b-4.27b）。 */
    public int motionMs() {
        int ms = 0;
        for (SceneChunk c : chunks) if (c.motionMs > ms) ms = c.motionMs;
        return ms;
    }

    /** 親へ汲み上げる子孫の sticky 要素を集める（通常は 0 確保）。 */
    SceneLayer[] collectStickies() {
        SceneLayer[] single = null;
        List<SceneLayer> multi = null;
        for (SceneChunk c : chunks) {
            SceneLayer[] st = c.stickyDescendants;
            if (st.length == 0) continue;
            if (single == null && multi == null) {
                single = st;
            } else {
                if (multi == null) {
                    multi = new ArrayList<>(Arrays.asList(single));
                    single = null;
                }
                for (SceneLayer s : st) multi.add(s);
            }
        }
        return multi != null ? multi.toArray(SceneLayer.NO_LAYERS) : single != null ? single : SceneLayer.NO_LAYERS;
    }

    /**
     * {@link #monotonicY} が真のとき、下端が {@code viewMinY} 以上の最初のチャンク番号を二分探索（{@code O(log N)}）で返す。
     * 単調でなければ 0。
     */
    public int firstVisibleChunk(float viewMinY) {
        if (!monotonicY || chunks.length == 0) return 0;
        int lo = 0, hi = chunks.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            float maxY = chunkY[mid] + chunks[mid].maxY;
            if (maxY < viewMinY) lo = mid + 1;
            else hi = mid;
        }
        return lo;
    }

    /**
     * {@link #monotonicY} が真のとき、上端が {@code viewMaxY} 以下の最後のチャンク番号を二分探索（{@code O(log N)}）で返す。
     * 単調でなければ末尾の添字。
     */
    public int lastVisibleChunk(float viewMaxY) {
        if (!monotonicY || chunks.length == 0) return chunks.length - 1;
        int lo = 0, hi = chunks.length;
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            float minY = chunkY[mid] + chunks[mid].minY;
            if (minY <= viewMaxY) lo = mid + 1;
            else hi = mid;
        }
        return lo - 1;
    }

    @FunctionalInterface
    public interface ChunkVisitor {
        void visit(int chunkIndex, SceneChunk chunk, float offsetX, float offsetY);
    }

    /** 可視範囲 {@code [viewMinX..viewMaxX, viewMinY..viewMaxY]}（親座標）と交わるチャンクだけを順に訪ねる。 */
    public void forEachVisible(float viewMinX, float viewMinY, float viewMaxX, float viewMaxY, ChunkVisitor visitor) {
        int start = firstVisibleChunk(viewMinY);
        for (int k = start; k < chunks.length; k++) {
            SceneChunk c = chunks[k];
            if (c.layers.length == 0) continue;
            float cx = chunkX[k], cy = chunkY[k];
            float cMinY = cy + c.minY;
            if (monotonicY && cMinY > viewMaxY) break;
            float cMaxY = cy + c.maxY;
            if (cMaxY < viewMinY || cMinY > viewMaxY) continue;
            if (cx + c.maxX < viewMinX || cx + c.minX > viewMaxX) continue;
            visitor.visit(k, c, cx, cy);
        }
    }
}
