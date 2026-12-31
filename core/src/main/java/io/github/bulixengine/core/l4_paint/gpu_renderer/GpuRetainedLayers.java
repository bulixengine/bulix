package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuOwnership;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.OwnedTextures;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.LayerSpec;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuClip;
import io.github.bulixengine.core.l4_paint.renderer_ports.LayerStore;
import io.github.bulixengine.core.l4_paint.scene_building.display_scene.LayerCost;
import io.github.bulixengine.core.l4_paint.resource_budget.ResourceAccount;
import io.github.bulixengine.core.l4_paint.scene_building.scroll_and_motion.Layerization;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * GPU の描画器の保つ層の置き場（BX-296。計画書 §1.20 決定 CI〜CP・§3.5d）: 層割りの層ごとの画素を層の画素の大きさのテクスチャに持ち、描く順の
 * 所で描く先（主の描画先か、祖先のグループの層）へ写す（{@link #pastes}。CPU の描画器の BX-296 のグループの効果の内側の層と同じ形を全ての層に
 * 使う）。段のテクスチャは持たない: 主の描画先が前のフレームの絵を持ち、根の段の描き直す範囲（層自身の変形・不透明度の前と今の範囲を含む）を
 * 描く順に描き直す。そこで層は中身を描かずテクスチャを写すだけなので、保つ層だけが動くフレームは層の中身を記録も描きもしない。どの層をどの範囲で
 * 描き直すかは CPU の描画器と同じ簿記（{@code SceneRasterizer} の中の {@code RetainedLayers}）が決める。
 *
 * <p>層の中身は層の画素の大きさの描く先（{@link GpuRenderBackend#pushSurface}）へ振り分けた範囲の鋏で描く。層自身のフィルターは中身を作業用の層へ
 * 描いてから層の局所の倍率でかけて持つ（{@link GpuEffects}）。混合（{@code mix-blend-mode}）は写すときにグループの層で掛ける。写す形を矩形の木が
 * 受け取れない層（斜めの変形・切り抜きが多すぎる）か、描く順が割れた層割りか、作業用の層の予算が足りないフレームは、層を保たずに描き直し、
 * 理由と範囲と入力を答える（簿記の {@code RetainRefusal} が覚え、入力が変わるまで同じ層割りを保たない。BX-313E）。不透明度 0 の層は写さないだけで
 * 拒まない。
 * スレッドセーフではない。</p>
 */
final class GpuRetainedLayers implements LayerStore {
    /** 層のテクスチャのバイトの上限（値の見積もり。窓で切った層の画素）。面の予算が狭ければその空きまで（{@code GpuResources}。BX-313J）。 */
    static final long MAX_BYTES = 256L << 20;

    private final GpuRenderBackend gpu;
    /** 角の丸めと影の無い印（写す矩形の角と縁）。 */
    private final float[] zero = new float[4];
    /** 層を保つか（既定は真。比較の基準）。 */
    boolean enabled = true;
    private final OwnedTextures textures;
    private GpuTexture[] layers = new GpuTexture[0];
    /**
     * 前にずらした層の元のテクスチャ（次にずらすときの写し先。1 つだけ。BX-313K）: テクスチャを作って消すのは装置の資源の確保を伴い、窓がタイルを
     * 越えるフレームだけ 1.5 ms ほど重かった。同じ大きさの層をずらすときに使い、捨てるとき・大きさが違うときは閉じる。
     */
    private GpuTexture spare;
    private Placed[] placed = new Placed[0];
    private boolean broken;
    /** このフレームの拒否の理由（{@link LayerStore#PLACEMENT} など。初めの 1 件）と、掛かる層の画面の範囲（BX-313E）。 */
    private int brokenWhy;
    private final int[] brokenArea = new int[4];
    /** 今開いている層（-1 は無い）と、それを開いた所の描画器の層の深さ（その上に開いたグループは閉じ忘れ）。 */
    private int openLayer = -1, layerDepth;
    private long frame, composites, giveUps;
    private boolean pasted;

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
        /** 画面の範囲（デバイス画素 {@code {x0, y0, x1, y1}}。無ければ null）。 */
        int[] bounds;
        /** このフレームで描く先として開いた（フレームの番号）。 */
        long opened = -1;
    }

    GpuRetainedLayers(GpuRenderBackend gpu) {
        this.gpu = gpu;
        this.textures = new OwnedTextures(gpu.device);
    }

    /** 矩形の木のある描画器なら保てる（前のフレームの拒否は覚えない。BX-313E）。 */
    @Override
    public boolean accepts(Layerization wanted) {
        return enabled && gpu.rects != null;
    }

    /**
     * 採る順に、層の画素（窓で切った包含矩形 × 倍率 × 画素の比）のバイトを足して {@link #MAX_BYTES} と面の予算の空きに収まる所まで（値と予算で
     * 決まる。予算にだけ削られたら勘定へ知らせる。BX-313J）。
     */
    @Override
    public int affordable(Layerization wanted) {
        long used = 0, cap = Math.min(MAX_BYTES, gpu.res.account.headroom(ResourceAccount.GPU_RETAINED));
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
            if (used + cost > cap) {
                if (used + cost <= MAX_BYTES) gpu.res.account.starve(ResourceAccount.GPU_RETAINED);
                break;
            }
            used += cost;
        }
        return n;
    }

    /**
     * 主の描画先が前に描き終えたフレームの絵を持つか（{@link GpuDamagePass}。描き終えなかったフレーム・大きさや塗りの色の変化の後は偽）。層の
     * テクスチャを捨てた後も主の描画先の絵は正しいので、保つ層が 0 から入るフレームも根の段を全部は描かない（BX-313K。層を重ねた範囲の分からない
     * 絵は簿記が全面にする）。
     */
    @Override public boolean keepsPixels() { return gpu.damage.keepsPixels(); }

    @Override public boolean drawsCpuPixels() { return false; }

    @Override public boolean pastes() { return true; }

    @Override public LayerCost.Weights costWeights() { return LayerCost.Weights.GPU; }

    @Override
    public void remap(int[] from) {
        GpuTexture[] out = new GpuTexture[from.length];
        List<GpuTexture> left = new ArrayList<>(Arrays.asList(layers));
        for (int j = 0; j < from.length; j++) {
            if (from[j] < 0 || from[j] >= layers.length) continue;
            out[j] = layers[from[j]];
            left.set(from[j], null);
        }
        layers = out;
        placed = new Placed[from.length];
        GpuOwnership.releaseIf(left, t -> t != null, t -> t, textures::release);
    }

    /** 主の描画先を根の段の描き直す範囲で開く（範囲の中は塗りの色で消す。範囲が空なら開かない: 根へは何も描かない）。 */
    @Override
    public void begin(boolean full, int[] rootScissor) {
        broken = false;
        brokenWhy = 0;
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
        layers[i] = null;
        textures.release(t);
        layers[i] = gpu.createLayer(textures, Math.max(1, w), Math.max(1, h));
        created++;
        return true;
    }

    /**
     * 層のテクスチャを {@code (dx, dy)} だけずらす（BX-313F）: 同じ大きさの新しいテクスチャへ前の画素を整数のずれで写して入れ替える（同じ
     * テクスチャの中で重なる範囲は写せない）。新しいテクスチャを作れなければ偽。
     */
    @Override
    public boolean shift(int i, int dx, int dy) {
        GpuTexture old = i < layers.length ? layers[i] : null;
        if (old == null) return false;
        if (dx == 0 && dy == 0) return true;
        closeOpenLayer();
        int w = old.width(), h = old.height();
        if (Math.abs(dx) >= w || Math.abs(dy) >= h) return false;
        GpuTexture moved = spare;
        spare = null;
        if (moved == null || moved.width() != w || moved.height() != h) {
            textures.release(moved);
            moved = gpu.createLayer(textures, w, h);
            created++;
        }
        Object key = layerKey(i);
        gpu.pushSurface(moved, w, h, null, key, true); // 全面を消してから写す（前に使ったテクスチャの画素を残さない）
        gpu.canvas().pushRectImage(Matrix2D.translate(dx, dy), old, false, w, h, 0, 0, w, h, 0, 0, 1f, 1f,
                0, 0, w, h, zero, zero, 1, 0f, 0f, Tiling.NONE, NO_CLIPS, 1f);
        if (gpu.topSurfaceIs(key)) gpu.popSurface(true);
        spare = old; // 次にずらすときの写し先（テクスチャを毎回作らない。BX-313K）
        layers[i] = moved;
        shifts++;
        return true;
    }

    private static final GpuClip[] NO_CLIPS = {};
    /** ずらした回数と、層の全部を描き直した回数（BX-313F。試験と計測）と、テクスチャを作った回数（資源の勘定。BX-313J）。 */
    long shifts, fullRedraws, created;

    @Override
    public void redraw(int i, int[] scissor, LayerSpec spec, Matrix2D local) {
        Placed p = placed[i];
        p.w = layers[i].width();
        p.h = layers[i].height();
        p.scissor = scissor;
        if (scissor == null) fullRedraws++;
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
        p.bounds = bounds;
        if (toScreen == null || bounds == null || !(opacity > 0f)) return true; // 見えない層は写さない（拒まない）
        if (clips == null || !gpu.canvas().acceptsRectImage(toScreen, 0, 0, p.w, p.h, zero, zero, clips, opacity, 2048)) {
            refuse(PLACEMENT, bounds); // 写す形を受け取れない
            return false;
        }
        return true;
    }

    /** このフレームの層割りを保てない（初めの理由と、掛かる層の画面の範囲 {@code area}〈null は範囲に依らない〉を答える）。 */
    private void refuse(int why, int[] area) {
        if (!broken) {
            brokenWhy = why;
            if (area != null) System.arraycopy(area, 0, brokenArea, 0, 4);
            else Arrays.fill(brokenArea, 0);
        }
        broken = true;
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
        if (!first && p.filtered) refuse(ORDER, p.bounds); // フィルターを 1 度だけかける層の中身が描く順で割れた
        p.opened = frame;
        gpu.pushSurface(layers[i], p.w, p.h, p.scissor, layerKey(i), first);
        openLayer = i;
        if (first && p.filtered && !broken) {
            p.groupOpen = gpu.beginGroup(1f, p.spec.filters(), p.map, false, false, BlendMode.NORMAL, null);
            if (!p.groupOpen) refuse(RESOURCE, null); // 作業用の層の予算が足りない（空けば試し直す）
        }
        layerDepth = gpu.layerStack.size();
    }

    /** 層 {@code i} を今の描く先へ写す（混合はグループの層で。描く先の鋏が範囲を切る）。 */
    @Override
    public void paste(int i, int x0, int y0, int x1, int y1) {
        closeOpenLayer();
        Placed p = placed[i];
        if (p == null || layers[i] == null || p.toScreen == null || p.clips == null || broken || !(p.opacity > 0f)) return;
        BlendMode blend = p.spec != null ? p.spec.blend() : BlendMode.NORMAL;
        boolean group = blend != BlendMode.NORMAL && gpu.beginGroup(1f, null, null, false, false, blend, null);
        gpu.flushOverlay();
        gpu.canvas().pushRectImage(p.toScreen, layers[i], false, p.w, p.h, 0, 0, p.w, p.h, 0, 0, 1f, 1f,
                0, 0, p.w, p.h, zero, zero, 1, 0f, 0f, Tiling.NONE, p.clips, p.opacity);
        if (group) gpu.endGroup();
        pasted = true;
    }

    @Override
    public int pack() {
        closeOpenLayer();
        if (broken) giveUps++;
        return broken ? GIVE_UP : PACKED;
    }

    @Override
    public int refusal(int[] area) {
        System.arraycopy(brokenArea, 0, area, 0, 4);
        return broken ? brokenWhy : 0;
    }

    /** 資源の理由は作業用の層の予算の空き（増えれば試し直す）。 */
    @Override
    public long inputs(int reason) {
        return reason == RESOURCE ? gpu.work.headroom() : 0L;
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
    }

    @Override
    public void drop() {
        closeOpenLayer();
        abandon();
    }

    /** テクスチャを全て捨てる（大きさ・書体・矩形の木が変わった・フレームを描き終えられなかった）。何も描かない。次に保つフレームは全面。 */
    void abandon() {
        forget();
        textures.releaseAll();
    }

    /** 描画器を閉じた。 */
    void close() {
        forget();
        textures.close();
    }

    private void forget() {
        openLayer = -1;
        spare = null;
        layers = new GpuTexture[0];
        placed = new Placed[0];
    }

    @Override
    public long heldBytes() {
        long n = 0;
        for (GpuTexture t : layers) if (t != null) n += 4L * t.width() * t.height();
        if (spare != null) n += 4L * spare.width() * spare.height();
        return n;
    }

    /** 層を写したフレームの数（試験）。 */
    long composites() { return composites; }

    /** 層割りを保てずに層を保たず描き直したフレームの数（BX-313E。試験）。 */
    long giveUps() { return giveUps; }

    /** 開いている層を閉じる: 層の中で開いたままのグループを閉じ（描く順が割れた）、フィルターをかけて、描く先を下へ戻す。 */
    private void closeOpenLayer() {
        if (openLayer < 0) return;
        int i = openLayer;
        openLayer = -1;
        Placed p = placed[i];
        while (gpu.layerStack.size() > layerDepth && gpu.layerStack.get(gpu.layerStack.size() - 1).surface == null) {
            refuse(ORDER, p.bounds); // 層の中で開いたグループが描く順で割れた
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
