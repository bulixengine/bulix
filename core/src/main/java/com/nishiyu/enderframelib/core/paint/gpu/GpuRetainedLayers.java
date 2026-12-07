package com.nishiyu.enderframelib.core.paint.gpu;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuTexture;
import com.nishiyu.enderframelib.core.paint.model.BlendMode;
import com.nishiyu.enderframelib.core.paint.model.LayerSpec;
import com.nishiyu.enderframelib.core.paint.port.GpuClip;
import com.nishiyu.enderframelib.core.paint.port.LayerStore;
import com.nishiyu.enderframelib.core.paint.scene.Layerization;
import com.nishiyu.enderframelib.core.raster.Matrix2D;

import java.util.Arrays;

/**
 * GPU の描画器の保つ層の置き場（M3g-10。計画書 §1.20 決定 CI〜CP・§3.5d）: 層割りの層ごとの画素を層の画素の大きさのテクスチャに持ち、描く順の
 * 所で描く先（主の描画先か、祖先のグループの層）へ写す（{@link #pastes}。CPU の描画器の M3g-8 のグループの効果の内側の層と同じ形を全ての層に
 * 使う）。段のテクスチャは持たない: 主の描画先が前のフレームの絵を持ち、根の段の描き直す範囲（層自身の変形・不透明度の前と今の範囲を含む）を
 * 描く順に描き直す。そこで層は中身を描かずテクスチャを写すだけなので、保つ層だけが動くフレームは層の中身を記録も描きもしない。どの層をどの範囲で
 * 描き直すかは CPU の描画器と同じ簿記（{@code SceneRasterizer} の中の {@code RetainedLayers}）が決める。
 *
 * <p>層の中身は層の画素の大きさの描く先（{@link GpuRenderBackend#pushSurface}）へ振り分けた範囲の鋏で描く。層自身のフィルターは中身を作業用の層へ
 * 描いてから層の局所の倍率でかけて持つ（{@link GpuEffects}）。混合（{@code mix-blend-mode}）は写すときにグループの層で掛ける。写す形を矩形の木が
 * 受け取れない層（斜めの変形・切り抜きが多すぎる）か、描く順が割れた層割りは、そのフレームを層を保たずに描き直し、以後その形では保たない。
 * スレッドセーフではない。</p>
 */
final class GpuRetainedLayers implements LayerStore {
    /** 層のテクスチャのバイトの上限（値の見積もり。窓で切った層の画素）。 */
    static final long MAX_BYTES = 256L << 20;

    private final GpuRenderBackend gpu;
    /** 角の丸めと影の無い印（写す矩形の角と縁）。 */
    private final float[] zero = new float[4];
    /** 層を保つか（既定は真。比較の基準）。 */
    boolean enabled = true;
    private GpuTexture[] layers = new GpuTexture[0];
    private Placed[] placed = new Placed[0];
    private boolean lost = true, broken;
    /** 今開いている層（-1 は無い）と、それを開いた所の描画器の層の深さ（その上に開いたグループは閉じ忘れ）。 */
    private int openLayer = -1, layerDepth;
    private long frame, composites;
    private boolean pasted;
    private int[] lastKeys, refusedKeys;

    /** 層 1 つの今のフレームの描き直す範囲と写し方。 */
    private static final class Placed {
        int w, h;
        int[] scissor;
        boolean filtered, groupOpen;
        double[] map;
        LayerSpec spec;
        Matrix2D toScreen;
        float opacity;
        GpuClip[] clips;
        /** このフレームで描く先として開いた（フレームの番号）。 */
        long opened = -1;
    }

    GpuRetainedLayers(GpuRenderBackend gpu) {
        this.gpu = gpu;
    }

    @Override
    public boolean accepts(Layerization wanted) {
        lastKeys = wanted.shape().keys();
        return enabled && gpu.rects != null && !Arrays.equals(lastKeys, refusedKeys);
    }

    /** 採る順に、層の画素（窓で切った包含矩形 × 倍率 × 画素の比）のバイトを足して {@link #MAX_BYTES} に収まる所まで（値で決まる）。 */
    @Override
    public int affordable(Layerization wanted) {
        long used = 0;
        float dpr = gpu.devicePixelRatio();
        double diag = Math.hypot(gpu.width, gpu.height);
        int n = 0;
        for (; n < wanted.size(); n++) {
            int i = wanted.byPriority(n);
            var l = wanted.layer(i);
            double k = wanted.scale(i) * dpr;
            k /= Layerization.blurDivisor(l, k);
            long side = (long) Math.ceil(diag * k / dpr) + 2L * (256 + 64); // 窓（走査器の WalkPoses.WINDOW_GRID・WINDOW_MARGIN）
            float[] bb = wanted.bounds(i);
            long lw = Math.min(Math.min(8192, (long) Math.ceil((bb[2] - bb[0]) * k) + 4), side);
            long lh = Math.min(Math.min(8192, (long) Math.ceil((bb[3] - bb[1]) * k) + 4), side);
            long cost = 4L * lw * lh;
            if (used + cost > MAX_BYTES) break;
            used += cost;
        }
        return n;
    }

    @Override public boolean keepsPixels() { return !lost && gpu.damage.keepsPixels(); }

    @Override public boolean drawsCpuPixels() { return false; }

    @Override public boolean pastes() { return true; }

    @Override
    public void remap(int[] from) {
        GpuTexture[] out = new GpuTexture[from.length];
        boolean[] kept = new boolean[layers.length];
        for (int j = 0; j < from.length; j++) {
            if (from[j] < 0 || from[j] >= layers.length) continue;
            out[j] = layers[from[j]];
            kept[from[j]] = true;
        }
        for (int i = 0; i < layers.length; i++) if (!kept[i] && layers[i] != null) layers[i].close();
        layers = out;
        placed = new Placed[from.length];
    }

    /** 主の描画先を根の段の描き直す範囲で開く（範囲の中は塗りの色で消す。範囲が空なら開かない: 根へは何も描かない）。 */
    @Override
    public void begin(boolean full, int[] rootScissor) {
        lost = false;
        broken = false;
        pasted = false;
        frame++;
        openLayer = -1;
        if (full || rootScissor.length > 0) gpu.damage.open(full ? null : rootScissor);
    }

    @Override
    public boolean prepare(int i, int w, int h) {
        if (layers.length <= i) layers = Arrays.copyOf(layers, i + 1);
        if (placed.length <= i) placed = Arrays.copyOf(placed, i + 1);
        if (placed[i] == null) placed[i] = new Placed();
        GpuTexture t = layers[i];
        if (t != null && t.width() == w && t.height() == h) return false;
        closeOpenLayer();
        if (t != null) t.close();
        layers[i] = gpu.createLayer(Math.max(1, w), Math.max(1, h), false);
        return true;
    }

    @Override
    public void redraw(int i, int[] scissor, LayerSpec spec, Matrix2D local) {
        Placed p = placed[i];
        p.w = layers[i].width();
        p.h = layers[i].height();
        p.scissor = scissor;
        p.filtered = scissor == null && spec != null && !spec.filters().isEmpty();
        p.map = p.filtered ? new double[]{local.a(), local.b(), local.c(), local.d()} : null;
    }

    @Override
    public boolean place(int i, Matrix2D toScreen, float opacity, LayerSpec spec, GpuClip[] clips, int[] bounds, boolean nested) {
        Placed p = placed[i];
        p.toScreen = toScreen;
        p.opacity = opacity;
        p.spec = spec;
        p.clips = clips;
        if (toScreen == null || bounds == null) return true;
        if (clips == null || !gpu.canvas().acceptsRectImage(toScreen, 0, 0, p.w, p.h, zero, zero, clips, opacity, 2048)) {
            broken = true; // 写す形を受け取れない: この形の層割りは以後保たない
            return false;
        }
        return true;
    }

    @Override public void envelope(int m, int[] env) { }

    @Override public void openSegment(int seg) { closeOpenLayer(); }

    /** 層 {@code i} の中身を描く先にする（主の描画先・祖先のグループの層の上に積む）。フィルターのある層は作業用の層を開いて描く。 */
    @Override
    public void openLayer(int i) {
        closeOpenLayer();
        Placed p = placed[i];
        if (p == null || layers[i] == null) return;
        boolean first = p.opened != frame;
        if (!first && p.filtered) broken = true; // フィルターを 1 度だけかける層の中身が描く順で割れた
        p.opened = frame;
        gpu.pushSurface(layers[i], p.w, p.h, p.scissor, layerKey(i), first);
        openLayer = i;
        if (first && p.filtered && !broken) {
            p.groupOpen = gpu.beginGroup(1f, p.spec.filters(), p.map, false, false, BlendMode.NORMAL, null);
            if (!p.groupOpen) broken = true;
        }
        layerDepth = gpu.layerStack.size();
    }

    /** 層 {@code i} を今の描く先へ写す（混合はグループの層で。描く先の鋏が範囲を切る）。 */
    @Override
    public void paste(int i, int x0, int y0, int x1, int y1) {
        closeOpenLayer();
        Placed p = placed[i];
        if (p == null || layers[i] == null || p.toScreen == null || p.clips == null || broken) return;
        BlendMode blend = p.spec != null ? p.spec.blend() : BlendMode.NORMAL;
        boolean group = blend != BlendMode.NORMAL && gpu.beginGroup(1f, null, null, false, false, blend, null);
        boolean flip = gpu.device.caps().bottomUpFramebuffer(); // 層の行の向きは API に依る（GL は下から上）
        gpu.flushOverlay();
        gpu.canvas().pushRectImage(p.toScreen, layers[i], p.w, p.h, 0, 0, p.w, p.h, 0, flip ? p.h : 0, 1f, flip ? -1f : 1f,
                0, 0, p.w, p.h, zero, zero, 1, 0f, 0f, p.clips, p.opacity);
        if (group) gpu.endGroup();
        pasted = true;
    }

    @Override
    public int pack() {
        closeOpenLayer();
        if (broken) refusedKeys = lastKeys; // この形の層割りは以後保たない（毎フレーム 2 度走査しない）
        return broken ? GIVE_UP : PACKED;
    }

    /** 層は描く順の所で写した（{@link #paste}）。重ねる段は無い。 */
    @Override
    public long composite(int[] region, int[] order, int orderN) {
        if (pasted) composites++;
        return 0;
    }

    @Override
    public void end(boolean done) {
        closeOpenLayer();
        if (!done) lost = true;
    }

    @Override
    public void drop() {
        closeOpenLayer();
        for (GpuTexture t : layers) if (t != null) t.close();
        layers = new GpuTexture[0];
        placed = new Placed[0];
        lost = true;
    }

    /** テクスチャを全て捨てる（大きさ・書体・矩形の木が変わった・閉じる）。次に保つフレームは全面。 */
    void release() {
        drop();
        refusedKeys = null;
    }

    @Override
    public long heldBytes() {
        long n = 0;
        for (GpuTexture t : layers) if (t != null) n += 4L * t.width() * t.height();
        return n;
    }

    /** 層を写したフレームの数（試験）。 */
    long composites() { return composites; }

    /** 開いている層を閉じる: 層の中で開いたままのグループを閉じ（描く順が割れた）、フィルターをかけて、描く先を下へ戻す。 */
    private void closeOpenLayer() {
        if (openLayer < 0) return;
        int i = openLayer;
        openLayer = -1;
        Placed p = placed[i];
        while (gpu.layerStack.size() > layerDepth && gpu.layerStack.get(gpu.layerStack.size() - 1).surface == null) {
            broken = true;
            gpu.endGroup();
        }
        if (p.groupOpen) {
            p.groupOpen = false;
            gpu.endGroup(); // 層自身のフィルターをかけて層のテクスチャへ
        }
        if (gpu.topSurfaceIs(layerKey(i))) gpu.popSurface(true);
    }

    private static Object layerKey(int i) { return Long.valueOf(((long) 2 << 32) | i); }
}
