package io.github.bulixengine.core.paint.gpu;
import io.github.bulixengine.platform.OwnedResources;
import io.github.bulixengine.platform.gpu.BlendOp;
import io.github.bulixengine.platform.gpu.GpuSurface;
import io.github.bulixengine.core.paint.model.*;
import io.github.bulixengine.core.paint.port.*;
import io.github.bulixengine.platform.gpu.LoadOp;
import io.github.bulixengine.platform.gpu.PipelineDesc;
import io.github.bulixengine.platform.gpu.TextureDesc;
import io.github.bulixengine.platform.gpu.GpuBindings;
import io.github.bulixengine.platform.gpu.GpuDevice;
import io.github.bulixengine.platform.gpu.GpuFrame;
import io.github.bulixengine.platform.gpu.GpuPass;
import io.github.bulixengine.platform.gpu.GpuPipeline;
import io.github.bulixengine.platform.gpu.GpuTexture;
import io.github.bulixengine.core.kernel.gpu.shader.ShaderPrograms;
import io.github.bulixengine.platform.gpu.ShaderProgram;
import io.github.bulixengine.core.paint.RenderBackend;
import io.github.bulixengine.core.paint.PreparedFrame;
import io.github.bulixengine.core.paint.RenderFrame;
import io.github.bulixengine.core.paint.resource.PaintResources;
import io.github.bulixengine.core.paint.software.SceneRasterizer;
import io.github.bulixengine.core.raster.Matrix2D;
import io.github.bulixengine.core.raster.Pixmap;
import io.github.bulixengine.core.scene3d.ViewportSnapshot;
import io.github.bulixengine.core.text.font.GlyphBitmap;
import io.github.bulixengine.core.text.model.FontResolver;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RHI ({@link GpuDevice}) 上だけで動く API 非依存の GPU 描画バックエンド。
 * GL・GLFW・OS ウィンドウの型を一切持たず、コンテキスト制御と表示は {@link GpuSurface} を通じて行う。
 *
 * <p>フレームは自分で回す（M3b-4.28）: 自分の {@link SceneRasterizer} が走査器を回して項目を図形にし、図形・層をまず自分の画布
 * （{@link GpuCanvas}）へ渡す。画布が受け取らなかった図形だけを {@link SceneRasterizer} が CPU の画素へ描き、ここがその範囲を
 * 読んで重ねる（{@link #flushOverlay}）。向きは一方向で、CPU の描画器（{@code SoftwareRenderBackend}）を経ない。
 * このクラスは描画先・層のスタック（グループ・マスク・スクロールの保持層）・CPU の画素の重ね・読み戻しを持つ。
 */
public final class GpuRenderBackend implements RenderBackend {
    static final io.github.bulixengine.platform.gpu.GpuBuffer[] NO_BUFFERS = new io.github.bulixengine.platform.gpu.GpuBuffer[0];

    public static final int DEFAULT_MAX_LAYER_DEPTH = 32; // 層の深さの上限の既定（{@link #maxLayerDepth(int)}）

    /** fx のシェーダーの {@code uClipD} の vec4 の数（多角形の辺 1 本が 1 つ）。{@link ClipShape#MAX_EDGES} と同じ境で CPU もラスタへ切り替える。 */
    static final int MAX_CLIP_VEC = ClipShape.MAX_EDGES;

    /** 閉じる物（逆順に閉じる）: 面・資源の勘定・装置の物（{@link #drawn}。面の文脈の中で閉じる）。 */
    private final OwnedResources mine = new OwnedResources();
    /** 装置で作った物と、それを持つ部品。 */
    private final OwnedResources drawn = new OwnedResources();
    final GpuSurface host;
    final GpuDevice device;
    /** フィルタの効果の段（{@link GpuEffects}）。 */
    final GpuEffects fx = new GpuEffects(this);
    /** 重ならない兄弟の不透明度の層を 1 枚にまとめる（M9-1 ⑦）。 */
    final GpuLayerBatch batch = new GpuLayerBatch(this);
    /** 図形・字形・画像を GPU の命令にする画布（{@link SceneRasterizer} が図形を渡す先）。 */
    private final GpuCanvas canvas;
    /** 描き直す範囲の鋏（M3e-7。走査が範囲を決めた時点で主の描画先を開く）。 */
    final GpuDamagePass damage = new GpuDamagePass(this);
    /** スクロールの保持層（M3b-4b）と、層割りの保つ層のテクスチャ（M3g-10。走査と範囲の簿記は {@link SceneRasterizer} が持つ）。 */
    final GpuRetainedLayers retained;
    /** 作業用の層と保つ層を面の予算へつなぐ勘定（M9-2J）。 */
    final GpuResources res = new GpuResources(this);

    /** 主の描画先（画面）の大きさ。 */
    int width;
    int height;
    /** 今の描く先の大きさ（主の描画先・グループの層は画面、保つ層の中身を描く間は層の画素の大きさ。M3g-10）。 */
    int viewW, viewH;
    private float dpr;
    private final PaintResources resources = new PaintResources();
    /** 層の深さの上限と、矩形の木（{@link RectStream}）に載せる図形の種類（ビット 0〜11）。描画器ごとの設定（M4-2。以前はプロセス共有の {@code static volatile}）。 */
    private int maxLayerDepth = DEFAULT_MAX_LAYER_DEPTH;
    int rectOps = RectStream.ALL_OPS;
    /** 走査と図形への分解・画布が受け取らなかった図形の CPU の画素（M3b-4.28。CPU の描画器ではなく、この描画器が回す部品）。 */
    SceneRasterizer cpu;
    RectStream rects;

    private GpuPipeline texBlendPipeline;
    private GpuPipeline texCopyPipeline;
    GpuPipeline fxBlendPipeline;
    GpuPipeline fxCopyPipeline;

    private GpuTexture mainTarget;
    /** CPU が描いた画素を重ねるテクスチャ（描く先の大きさごとに 1 枚。保つ層の中身は層の大きさ）。 */
    final HashMap<Long, GpuTexture> overlayTex = new HashMap<>();
    private final OwnedTextures overlays;
    /** 大きさごとの CPU の画素のテクスチャの数の上限（越えたら全て捨てて作り直す）。 */
    private static final int MAX_OVERLAYS = 4;
    GpuTexture dummyTex;

    private final GpuTexture[] texSampler = new GpuTexture[1];
    private final ByteBuffer texUniforms = ByteBuffer.allocateDirect(ShaderPrograms.TEX.uniformBytes())
            .order(ByteOrder.nativeOrder());
    private ByteBuffer scratchRgbaBuf;

    private Pixmap readback;
    private Pixmap snapshotPm;
    int clearPremul = 0; // 塗りの色（根が閉じた群のフレームは主の描画先を透明で消し、後から下へ敷く。GpuEffects#underlay。M9-1 ②）
    private boolean readbackValid;
    private PreparedFrame lastPrepared; // 最後に準備したフレーム（render がこれでなければ CPU の準備をやり直す）
    private boolean closed;
    /** 描き終えた前のフレームの塗りの色（符号なし）。描き終えていなければ -1（{@link #needsRepaint}。M3b-4b-4b）。 */
    private long paintedClear = -1L;

    GpuFrame activeFrame;
    private GpuPass activePass;
    boolean activeMainCleared; // 主の描画先をこのフレームで開いた（消した）か

    private long overlayFlushes, readbacks;
    boolean boundedLayers = true, downsampledBlur = true; // 層の効果を描いた範囲に限る・大きなぼかしを縮小する（比較の基準用。描画器ごと。M3b-4.31）

    // 層の管理（作業用の層の作成・再利用・予算・回収は置き場だけが決める。M9-2H）
    final ArrayList<Entry> layerStack = new ArrayList<>();
    final GpuWorkLayers work;

    private static final double[] IDENTITY_MAP = {1, 0, 0, 1};

    static final class Entry {
        GpuTexture layer;
        float opacity;
        List<FilterOp> filters = List.of();
        /** 読むだけ（書き換えない）。既定は共有の単位行列。 */
        double[] map = IDENTITY_MAP;
        boolean masked, luminance, isMask;
        GpuTexture mask;
        BlendMode blend = BlendMode.NORMAL;
        GpuLayerSink.GroupExtras extras;
        final float[] bounds = {Float.MAX_VALUE, Float.MAX_VALUE, -Float.MAX_VALUE, -Float.MAX_VALUE};
        boolean unbounded;
        /** {@code batched}: まとめた層のテクスチャへ描く層（{@link GpuLayerBatch#join}。M9-1 ⑦）。 */
        boolean cleared, batched;
        /** 描画器が開いた描く先（スクロールの保持層・保つ層）の印。グループの層は null。 */
        Object surface;
        int[] scissor; // 層へのパスの鋏（GpuDamagePass#layer。null = 全面）
        int vw, vh; // 層の大きさ（描く先の大きさ。viewW・viewH）

        void reset() {
            layer = null;
            opacity = 0f;
            filters = List.of();
            map = IDENTITY_MAP;
            masked = luminance = isMask = false;
            mask = null;
            blend = BlendMode.NORMAL;
            extras = null;
            bounds[0] = bounds[1] = Float.MAX_VALUE;
            bounds[2] = bounds[3] = -Float.MAX_VALUE;
            unbounded = cleared = batched = false;
            surface = null;
            scissor = null;
            vw = vh = 0;
        }
    }

    /**
     * 層の記録（{@link Entry}）の使い回し（B12）。不透明度が動くアニメーションは毎フレーム層を開くので、層ごとの記録と既定の配列を
     * 作らない。開くと {@link #obtainEntry}、閉じて使い終えたら {@link #releaseEntry}。
     */
    private final java.util.ArrayDeque<Entry> entryPool = new java.util.ArrayDeque<>();

    Entry obtainEntry() {
        Entry e = entryPool.pollFirst();
        return e != null ? e : new Entry();
    }

    void releaseEntry(Entry e) {
        e.reset();
        if (entryPool.size() < 64) entryPool.addFirst(e);
    }


    /** 面 {@code host} の持ち主になる: {@link #close} も、組み立ての途中の失敗も、作った物と面を閉じる。 */
    public GpuRenderBackend(GpuSurface host, int cssW, int cssH, float devicePixelRatio) {
        this.host = mine.own(host);
        mine.own(res::close);
        mine.own(this::closeDrawn);
        try {
            if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
            this.device = host.device();
            this.work = new GpuWorkLayers(device, this::clearLayer);
            this.overlays = new OwnedTextures(device);
            this.canvas = new GpuCanvas(this);
            this.retained = new GpuRetainedLayers(this);
            this.dpr = devicePixelRatio;
            this.width = this.viewW = Math.max(1, Math.round(cssW * devicePixelRatio));
            this.height = this.viewH = Math.max(1, Math.round(cssH * devicePixelRatio));
            this.cpu = newRasterizer(cssW, cssH);
            this.readback = new Pixmap(width, height);
            inside(this::initResources);
        } catch (RuntimeException | Error e) {
            closed = true;
            mine.closeAfter(e);
            throw e;
        }
    }

    /** 面の文脈の中で行う。 */
    void inside(Runnable work) {
        host.enter();
        try {
            work.run();
        } finally {
            host.exit();
        }
    }

    /** 走査と図形への分解の部品（補間の状態はフレームのシーンが持つビューの表。文字・画像の供給元は自分のものを共有する）。 */
    private SceneRasterizer newRasterizer(int cssW, int cssH) {
        return new SceneRasterizer(cssW, cssH, dpr, resources, SceneRasterizer.Switches.DEFAULT, retained, cpu); // 字形の記憶は引き継ぐ
    }

    private void initResources() {
        this.mainTarget = drawn.own(device.createTexture(TextureDesc.rgba8(width, height, true)));
        this.dummyTex = drawn.own(device.createTexture(TextureDesc.rgba8(1, 1, false)));
        GpuOwnership.once(device, f -> f.upload(dummyTex, 0, 0, 1, 1, ByteBuffer.allocateDirect(4)));
        this.texBlendPipeline = pipeline(ShaderPrograms.TEX, BlendOp.PREMULTIPLIED);
        this.texCopyPipeline = pipeline(ShaderPrograms.TEX, BlendOp.NONE);
        this.fxBlendPipeline = pipeline(ShaderPrograms.FX, BlendOp.PREMULTIPLIED);
        this.fxCopyPipeline = pipeline(ShaderPrograms.FX, BlendOp.NONE);
        drawn.own(work::close);
        drawn.own(this::releaseOverlays);
        drawn.own(canvas::abandon);
        canvas.init();
        this.rects = openRects();
        drawn.own(retained::close);
    }

    private GpuPipeline pipeline(ShaderProgram shader, BlendOp blend) {
        return drawn.own(device.createPipeline(new PipelineDesc(shader, blend)));
    }

    /** 矩形の木（作れない環境なら null。{@link RectStream#open}）。 */
    private RectStream openRects() {
        RectStream opened = RectStream.open(device);
        return opened == null ? null : drawn.own(opened);
    }

    /** 図形を GPU の矩形の木で描くか（既定は描く。切ると図形は全て CPU の画素へ描き GPU は重ねるだけ＝矩形の木を作れない環境と同じ経路）。比較の基準用。 */
    public GpuRenderBackend rectTrees(boolean on) {
        if (closed || on == (rects != null)) return this;
        paintedClear = -1L;
        inside(() -> {
            if (on) {
                rects = openRects();
                return;
            }
            RectStream off = rects;
            rects = null;
            retained.abandon();
            drawn.release(off);
        });
        return this;
    }
    public GpuRenderBackend boundedLayers(boolean on) { boundedLayers = on; return this; } // 切ると層の効果を画面全体に掛ける（絵は同じ）
    public GpuRenderBackend downsampledBlur(boolean on) { downsampledBlur = on; return this; } // 切ると等倍でぼかす（絵は小さな差の内で同じ）

    // ------------------------------------------------------------------ 公開・構成メソッド

    public GpuTexture colorTarget() { return mainTarget; }
    public long colorTexture() { return device.nativeHandle(mainTarget); }
    public int textureWidth() { return width; }
    public int textureHeight() { return height; }

    public GpuRenderBackend fonts(FontResolver resolver) {
        if (retained.heldBytes() > 0) inside(retained::abandon);
        resources.fonts(resolver);
        return this;
    }

    /** 画像・3D の場面・ホストの中身の供給元（差し替えは持ち主に書けば、CPU の保険の描画器にも見える）。書体は {@link #fonts}。 */
    public PaintResources resources() { return resources; }

    public GpuRenderBackend clearColor(int argb) {
        cpu.clearColor(this.clearPremul = Pixmap.premultiply(argb)); // CPU の層の背景のフィルターも塗りの色の上で読む
        return this;
    }

    public Scene3DRenderer scene3dRenderer() { return canvas.scene3dRenderer(); }
    /** 層の深さの上限・矩形の木に載せる図形の種類を変える（比較の基準・切り分け用。最初のフレームの前に呼ぶ。絵は既定と同じでなければならない）。 */
    public GpuRenderBackend maxLayerDepth(int depth) { this.maxLayerDepth = Math.max(2, depth); return this; }
    public GpuRenderBackend rectOps(int mask) { this.rectOps = mask & RectStream.ALL_OPS; return this; }
    /** 3D の場面を GPU で描き、事前乗算 ARGB の画素へ読み戻す（照合・書き出し用）。 */
    public Pixmap renderScene3DPixmap(ViewportSnapshot view, int fboW, int fboH) { return canvas.renderScene3DPixmap(view, fboW, fboH); }
    @Override public float devicePixelRatio() { return dpr; }
    /** 描く前の準備（前に描き終えた画素を今の入力でも使えるなら描き直し不要。範囲は CPU の部品が求め、描くときは範囲だけ。M3e-7）。 */
    @Override public PreparedFrame prepare(RenderFrame f) {
        if (lastPrepared != null && lastPrepared.needsRepaint()) paintedClear = -1L; // 描き直しの要る準備を描かなかった: 範囲が抜けるので次は全面
        PreparedFrame c = cpu.prepare(f);
        return lastPrepared = new PreparedFrame(f, null, closed || c.needsRepaint() || paintedClear != Integer.toUnsignedLong(clearPremul), c);
    }
    /** 画像のテクスチャを {@code all} で分け合う（エンジンのビューの描画器。M9-7）。既定は自分だけで持つ。 */
    public GpuRenderBackend shareImages(GpuImages all) { inside(() -> canvas.images.share(all)); return this; }
    /** 次の準備で描き直しを要るにする（書体の登録など、描画器の外の事情で絵が変わるとホストが知ったとき）。 */
    @Override public void invalidate() { paintedClear = -1L; }
    public long gpuShapeCount() { return rects != null ? rects.accepted() - canvas.gpuGlyphs - canvas.gpuImages : 0; }
    public long rectTreeDrawCalls() { return rects != null ? rects.drawCalls() : 0; }
    public long rectTreeChangedWrites() { return rects != null ? rects.changedWrites() : 0; }
    public long rectTreeShapes() { return rects != null ? rects.accepted() : 0; }
    public long[] rectTreeRejects() {
        long[] r = new long[5];
        if (rects != null) { System.arraycopy(rects.rejects, 0, r, 0, 4); r[4] = rects.clipRejects; }
        return r;
    }
    public long gpuGlyphCount() { return canvas.gpuGlyphs; }
    public long gpuImageCount() { return canvas.gpuImages; }
    public long drawCallCount() { return rects != null ? rects.drawCalls() : 0; }
    public long cpuOverlayFlushCount() { return overlayFlushes; }
    public long readbackCount() { return readbacks; }
    /** 層割りの保つ層をテクスチャで保つか（M3g-10。既定は保つ。切ると毎フレーム描き直す範囲を描く。比較の基準）。 */
    public GpuRenderBackend retainLayers(boolean on) { retained.enabled = on; return this; }
    /** 保つ層のテクスチャのバイト（M3g-10。計測と試験）。 */
    public long retainedLayerBytes() { return retained.heldBytes(); }
    /** 保つ層を描く先へ写したフレームの数（M3g-10。試験）。 */
    public long retainedComposites() { return retained.composites(); }
    /** 保つ層の全部を描き直した回数と、層の画素をずらして使った回数（M9-2F。試験と計測）。 */
    public long retainedLayerRedraws() { return retained.fullRedraws; }
    public long retainedLayerShifts() { return retained.shifts; }
    /** 根の段を全面で描き直したフレームの数（M9-2K。保つ層の出入りのフレームも範囲で描くかの試験）。 */
    public long fullFrames() { return cpu.fullFrames(); }
    /** 作業用の層の数と、物理寸法の RGBA8 換算のバイト（使用中と空き。M6g-0 の監査・M9-2H）。 */
    public long[] workLayers() { long[] st = work.stats(); return new long[]{st[0], st[1]}; }
    /** 作業用の層の会計と数（{@link GpuWorkLayers#stats} の並び。M9-2H の試験）。 */
    public long[] workLayerStats() { return work.stats(); }
    /** 作業用の層の予算のバイトの上限（既定 {@link GpuWorkLayers#DEFAULT_BUDGET}。面の予算が狭ければ毎フレームその空きまで。M9-2J）。 */
    public GpuRenderBackend workLayerBudget(long bytes) { res.workCeiling(bytes); return this; }
    /** 作業用の層の物理寸法の刻み（既定 {@link GpuWorkLayers#DEFAULT_GRAIN}。1 は使う範囲どおりに確保する。比較の基準・刻みの実測用）。 */
    public GpuRenderBackend workLayerGrain(int px) { work.grain(px); return this; }
    public int atlasSize() { return canvas.atlasSize(); }
    public boolean cpuPixelsAllocated() { return cpu.isRootAllocated(); }
    public boolean overlayTextureAllocated() { return !overlayTex.isEmpty(); }

    /**
     * 描画先を {@code cssW × cssH} CSS px・倍率 {@code devicePixelRatio} にする（倍率は窓が別の DPI の画面へ移ったときに変わる。計画書 §3.8
     * M6c ①）。正でない大きさ・倍率は無視する。
     */
    public void resize(int cssW, int cssH, float devicePixelRatio) {
        if (closed || cssW <= 0 || cssH <= 0 || !(devicePixelRatio > 0f)) return;
        int nextW = Math.max(1, Math.round(cssW * devicePixelRatio)), nextH = Math.max(1, Math.round(cssH * devicePixelRatio));
        if (nextW == width && nextH == height && devicePixelRatio == dpr) return;
        inside(() -> {
            retained.abandon();
            work.releaseAll();
            releaseOverlays();
            GpuTexture old = mainTarget;
            mainTarget = drawn.own(device.createTexture(TextureDesc.rgba8(nextW, nextH, true))); // 作れなければ、今の大きさのまま
            this.dpr = devicePixelRatio;
            this.width = this.viewW = nextW;
            this.height = this.viewH = nextH;
            this.cpu = newRasterizer(cssW, cssH);
            this.paintedClear = -1L;
            this.readback = new Pixmap(width, height);
            this.snapshotPm = null;
            drawn.release(old);
            res.report();
        });
    }

    private void releaseOverlays() {
        overlayTex.clear();
        overlays.releaseAll();
    }

    @Override public io.github.bulixengine.core.paint.budget.ResourceAccount account() { return res.account; }
    @Override public void account(io.github.bulixengine.core.paint.budget.ResourceAccount a) { res.account(a); }
    /** 予算の求めがあれば描かずに返す（M9-2J。描くスレッドで、フレームの外）。 */
    @Override public void reclaim() { if (!closed && res.account.pending()) inside(res::reclaim); }
    void dropRetained() { cpu.dropRetained(); }
    long retainedScratchBytes() { return cpu.retainedScratchBytes(); }

    // ------------------------------------------------------------------ フレーム実行

    /** 準備したフレームを描く（前の画素が残り最後に準備した値なら範囲だけ。M3e-7。でなければ準備をやり直して全面。シーンは保持層にも使う）。 */
    @Override
    public void render(PreparedFrame p) {
        if (closed) throw new IllegalStateException("closed");
        boolean mine = p == lastPrepared && p.inner() != null;
        PreparedFrame c = mine ? p.inner() : cpu.prepare(p.frame());
        damage.beginFrame(mine && paintedClear == Integer.toUnsignedLong(clearPremul));
        lastPrepared = null;
        host.enter();
        try {
            host.beginTiming();
            try {
                readbackValid = false;
                paintedClear = -1L; // 描き終えるまでは前の画素を信じない
                try {
                    drawFrame(c);
                } catch (RuntimeException | Error e) {
                    abandonFrame(e);
                    throw e;
                }
                paintedClear = Integer.toUnsignedLong(clearPremul);
                res.report();
            } finally {
                host.endTiming();
            }
        } finally {
            host.exit();
        }
    }

    private void drawFrame(PreparedFrame c) {
        cpu.clearDirty();
        res.reclaim();
        syncView();
        res.beginFrame();
        work.beginFrame();
        canvas.beginFrame(c.frame().scene3d()); fx.beginFrame(c.frame().isolatesRoot()); batch.reset(); // 根が閉じた群のフレームか（M9-1 ②）
        if (rects != null) rects.begin();

        activeMainCleared = false;
        activeFrame = device.beginFrame();
        // 走査と図形への分解は自分の部品が回し、図形は画布へ、画布が断った図形だけを CPU の画素へ（一方向）。主の描画先は範囲が決まったら開く
        cpu.paintOver(c, canvas, damage);
        while (!layerStack.isEmpty()) endGroup();
        flushAll(); batch.settle(); fx.underlay(clearPremul);
        endPass();
        endFrame();
    }

    private void endFrame() {
        GpuFrame f = activeFrame;
        activeFrame = null;
        if (f != null) f.end();
    }

    /**
     * フレームを描き終えられなかった: 開いたままのパスとフレームを閉じ、このフレームで書いたかもしれない物（作業用の層・保つ層・字形と画像の
     * テクスチャ・3D の描画器）を捨てる。次のフレームは、作ったばかりの描画器と同じ所から描く。
     */
    private void abandonFrame(Throwable cause) {
        for (Entry left : layerStack) releaseEntry(left);
        layerStack.clear();
        batch.reset();
        OwnedResources undo = new OwnedResources();
        undo.own(canvas::abandon);
        undo.own(work::releaseAll);
        undo.own(retained::abandon);
        undo.own(this::endFrame);
        undo.own(this::endPass);
        undo.closeAfter(cause);
    }

    GpuTexture currentTarget() {
        return layerStack.isEmpty() ? mainTarget : layerStack.get(layerStack.size() - 1).layer;
    }

    /**
     * 主の描画先を、鋏（{@link GpuDamagePass#main}）の中だけ塗りの色で消して開く（{@link GpuDamagePass#open}。走査の頭）。保つ層が層割りを諦めて
     * 走査をやり直すときは、捨てた走査が溜めたまま吐いていない図形と CPU の画素へ描いた分も捨てる（残すと消した描画先へ 2 度重ねる。M9-2H）。
     */
    void openMain() { canvas.skipPending(); cpu.clearDirty(); endPass(); activeMainCleared = false; ensurePass(); }

    void endPass() {
        GpuPass p = activePass;
        activePass = null;
        if (p != null) p.end();
    }

    /** 現在の描画ターゲット（main または最上層）に対する通常パスを開く（必要なら初回クリア）。 */
    GpuPass ensurePass() {
        batch.settleIdle(); // 親へ描く前に、閉じた兄弟の層を重ねる（M9-1 ⑦）
        if (activePass != null) return activePass;
        GpuTexture target = currentTarget();
        if (layerStack.isEmpty()) {
            LoadOp op = activeMainCleared ? LoadOp.LOAD : LoadOp.CLEAR;
            activeMainCleared = true;
            activePass = activeFrame.beginPass(target, op, fx.mainClear(clearPremul), damage.main());
        } else {
            Entry top = layerStack.get(layerStack.size() - 1);
            LoadOp op = top.cleared ? LoadOp.LOAD : LoadOp.CLEAR;
            top.cleared = true;
            activePass = activeFrame.beginPass(target, op, 0, top.scissor);
        }
        return activePass;
    }

    /** 溜めた図形を吐き、CPU が描いた画素があれば重ねる。 */
    void flushAll() {
        canvas.drain();
        flushOverlay();
    }

    /** CPU が描いた画素があるか（溜めた CPU の命令を書き切ってから見る）。 */
    boolean cpuHasPixels() {
        return cpu.dirtyBounds() != null;
    }

    /** CPU が描いた範囲の画素を、溜めた図形の後に重ねる（描く順を保つ。保つ層の中身は層の大きさの画素から）。 */
    void flushOverlay() {
        int[] b = cpu.dirtyBounds();
        if (b == null) return;
        overlayFlushes++;
        canvas.drain();
        drawPixels(cpu.overlayPixmap(), b, false);
        cpu.clearDirty();
    }

    /** 今の描画先の範囲 {@code region} を読み戻す（GPU の層が足りず CPU の層に落ちた混合・背景のフィルターが使う。{@code GpuLayerSink#snapshotTarget}）。 */
    Pixmap snapshotTarget(int[] region) {
        readbacks++;
        int x0 = Math.max(0, region[0]), y0 = Math.max(0, region[1]);
        int x1 = Math.min(viewW, region[2]), y1 = Math.min(viewH, region[3]);
        if (snapshotPm == null || snapshotPm.width() != viewW || snapshotPm.height() != viewH) snapshotPm = new Pixmap(viewW, viewH);
        Pixmap pm = snapshotPm;
        int rw = x1 - x0, rh = y1 - y0;
        if (rw <= 0 || rh <= 0) return pm;
        ByteBuffer buf = ensureScratchRgba(rw * rh * 4);
        if (activeFrame != null) {
            flushAll();
            batch.yieldTo();
            if (!layerStack.isEmpty()) ensureCleared(layerStack.get(layerStack.size() - 1));
            endPass();
            activeFrame.readback(currentTarget(), new int[]{x0, y0, rw, rh}, buf);
        } else {
            inside(() -> GpuOwnership.once(device, f -> f.readback(currentTarget(), new int[]{x0, y0, rw, rh}, buf)));
        }
        buf.flip();
        IntBuffer ib = buf.asIntBuffer();
        int[] dst = pm.pixels();
        for (int y = 0; y < rh; y++) {
            int rowOff = (y0 + y) * viewW + x0;
            for (int x = 0; x < rw; x++) {
                dst[rowOff + x] = Integer.rotateRight(ib.get(), 8);
            }
        }
        return pm;
    }

    void overwriteTarget(Pixmap pixmap, int[] region) {
        flushAll();
        drawPixels(pixmap, region, true);
    }

    /** 画素 {@code src}（今の描く先と同じ大きさ）の範囲 {@code b} を今の描く先へ重ねる（{@code overwrite} なら置き換える）。 */
    private void drawPixels(Pixmap src, int[] b, boolean overwrite) {
        touchBounds(b[0], b[1], b[2], b[3]);
        int bw = b[2] - b[0], bh = b[3] - b[1], sw = src.width(), sh = src.height();
        endPass();
        long key = ((long) sw << 32) | sh;
        if (!overlayTex.containsKey(key) && overlayTex.size() >= MAX_OVERLAYS) releaseOverlays(); // 保つ層の大きさが変わり続けても溜めない
        GpuTexture tex = overlayTex.computeIfAbsent(key, k -> overlays.create(TextureDesc.rgba8(sw, sh, false)));
        ByteBuffer buf = uploadRgba(bw * bh * 4);
        IntBuffer ib = buf.asIntBuffer();
        int[] px = src.pixels();
        for (int y = 0; y < bh; y++) {
            int rowOff = (b[1] + y) * sw + b[0];
            for (int x = 0; x < bw; x++) {
                ib.put(Integer.rotateLeft(px[rowOff + x], 8));
            }
        }
        buf.limit(bw * bh * 4).position(0);
        activeFrame.upload(tex, b[0], b[1], bw, bh, buf);
        GpuPass pass = ensurePass();
        texUniforms.clear();
        texUniforms.putFloat(b[0]).putFloat(b[1]).putFloat(b[2]).putFloat(b[3]);
        texUniforms.putFloat(viewW).putFloat(viewH);
        texUniforms.putFloat(1f);
        texUniforms.flip();
        texSampler[0] = tex;
        pass.bind(overwrite ? texCopyPipeline : texBlendPipeline,
                new GpuBindings(NO_BUFFERS, texSampler, texUniforms));
        pass.drawInstanced(4, 1, 0);
    }

    // ------------------------------------------------------------------ グループの層

    void ensureCleared(Entry e) {
        if (e.cleared) return;
        e.cleared = true;
        endPass();
        GpuPass p = activeFrame.beginPass(e.layer, LoadOp.CLEAR, 0, e.scissor);
        p.end();
    }

    private void touchBounds(float x0, float y0, float x1, float y1) {
        if (layerStack.isEmpty()) return;
        Entry top = layerStack.get(layerStack.size() - 1);
        if (top.batched) batch.reserve(top, x0, y0, x1, y1); // 前の兄弟と交われば層を移す（M9-1 ⑦）
        float[] b = top.bounds;
        if (x0 < b[0]) b[0] = x0;
        if (y0 < b[1]) b[1] = y0;
        if (x1 > b[2]) b[2] = x1;
        if (y1 > b[3]) b[3] = y1;
    }

    void touchAndEnsureCleared(float x0, float y0, float x1, float y1) {
        if (layerStack.isEmpty()) return;
        ensureCleared(layerStack.get(layerStack.size() - 1));
        touchBounds(x0, y0, x1, y1);
    }

    /**
     * 今の描く先と同じ大きさ（使う範囲）の作業用の層（グループ・マスク・フィルターの途中・背景の写し・まとめた兄弟）を借りる（置き場
     * {@link GpuWorkLayers}。物理寸法は刻みで切り上げる）。デバイスが作れなければ null。使い終えたら {@link #releaseLayer}。
     */
    GpuTexture acquireLayer() {
        return work.acquire(viewW, viewH, width, height);
    }

    /** 借りた作業用の層を返す（このフレームの後の命令がすぐ使い回せる）。 */
    void releaseLayer(GpuTexture t) {
        work.release(t);
    }

    /** 透明な {@code w × h} の層を {@code owner} の物として作る（双一次で読める。作業用の層の置き場の外）。 */
    GpuTexture createLayer(OwnedTextures owner, int w, int h) {
        return owner.create(TextureDesc.rgba8Linear(w, h, true), this::clearLayer);
    }

    /** 層 {@code l} の使う範囲を透明に消す（作ったばかりの層は中身が決まらない）。 */
    private void clearLayer(GpuTexture l) {
        endPass();
        if (activeFrame != null) activeFrame.beginPass(l, LoadOp.CLEAR, 0, null).end();
        else GpuOwnership.once(device, f -> f.beginPass(l, LoadOp.CLEAR, 0, null).end());
    }

    /** グループの層を開く（{@code GpuLayerSink#beginGroup}。画布から呼ばれる）。開けなければ false（CPU が層を持つ）。 */
    boolean beginGroup(float opacity, List<FilterOp> filters, double[] map, boolean masked, boolean maskLuminance,
                       BlendMode blend, GpuLayerSink.GroupExtras extras) {
        if (extras != null && (extras.pose() == null || extras.pose().invert() == null
                || (extras.clip() != null && extras.clip().rasterized()) || !fx.acceptsAncestors(extras))) {
            return false;
        }
        if (layerStack.size() >= maxLayerDepth - 1) return false;
        if (GpuLayerBatch.simple(filters, masked, blend, extras) && batch.join(opacity, map)) return true;
        batch.yieldTo();
        // 閉じるときに効果が借りる層まで含めて予算に収まるか（足りなければ CPU の層で描く。途中で足りなくなって効果を落とさない。M9-2H）
        if (!work.affords(viewW, viewH, width, height, GpuEffects.layersFor(filters, masked, blend, extras))) return false;
        flushAll();
        endPass();
        GpuTexture l = acquireLayer();
        if (l == null) return false;
        Entry e = obtainEntry();
        e.scissor = damage.layer(filters, extras);
        e.vw = viewW;
        e.vh = viewH;
        e.layer = l;
        e.opacity = opacity;
        e.filters = filters == null ? List.of() : filters;
        e.map = map;
        e.masked = masked;
        e.luminance = maskLuminance;
        e.blend = blend == null ? BlendMode.NORMAL : blend;
        e.extras = extras;
        layerStack.add(e);
        return true;
    }

    boolean beginMask() {
        if (layerStack.isEmpty() || layerStack.get(layerStack.size() - 1).isMask || !layerStack.get(layerStack.size() - 1).masked) return false;
        flushAll();
        batch.yieldTo();
        endPass();
        GpuTexture l = acquireLayer();
        if (l == null) return false;
        Entry e = obtainEntry();
        e.scissor = damage.current(); // マスクは中身の層と同じ画素を読む
        e.vw = viewW;
        e.vh = viewH;
        e.layer = l;
        e.opacity = 1f;
        e.isMask = true;
        layerStack.add(e);
        return true;
    }

    void endMask() {
        if (layerStack.isEmpty() || !layerStack.get(layerStack.size() - 1).isMask) return;
        flushAll();
        endPass();
        Entry m = layerStack.remove(layerStack.size() - 1);
        ensureCleared(m);
        layerStack.get(layerStack.size() - 1).mask = m.layer;
        releaseEntry(m);
    }

    void endGroup() {
        if (layerStack.isEmpty()) return;
        if (layerStack.get(layerStack.size() - 1).isMask) endMask();
        if (!layerStack.get(layerStack.size() - 1).batched || cpuHasPixels()) flushAll(); // まとめた兄弟の図形は流れに残す（M9-1 ⑦）
        if (batch.close()) return; // まとめに残す（親へは後でまとめて重ねる。M9-1 ⑦）
        endPass();
        Entry e = layerStack.remove(layerStack.size() - 1);
        try {
            fx.endGroup(e);
        } finally {
            releaseEntry(e);
        }
    }

    /** 送る画素 {@code bytes} バイトを書く場所。ホストの場所を借りる装置なら、命令を流すまで残る置き場を直に借りる（M9-8。写さない）。 */
    ByteBuffer uploadRgba(int bytes) {
        ByteBuffer staged = device instanceof LentDevice lent ? lent.staging(bytes) : null;
        return staged != null ? staged : ensureScratchRgba(bytes);
    }

    private ByteBuffer ensureScratchRgba(int bytes) {
        if (scratchRgbaBuf == null || scratchRgbaBuf.capacity() < bytes) {
            scratchRgbaBuf = ByteBuffer.allocateDirect(Math.max(bytes, 4096)).order(ByteOrder.BIG_ENDIAN);
        }
        scratchRgbaBuf.clear();
        return scratchRgbaBuf;
    }

    // ------------------------------------------------------------------ 描画器が開く描く先（保つ層の段と層）

    GpuCanvas canvas() { return canvas; }

    /**
     * 描画器が持つテクスチャ {@code tex}（{@code w × h}）を描く先にする（印 {@code key}。鋏 {@code scissor}。null は全面、長さ 0 は描かない。
     * {@code clear} なら初めに描くとき鋏の中を消す）。溜めた図形と CPU の画素は今の描く先へ先に吐く。
     */
    void pushSurface(GpuTexture tex, int w, int h, int[] scissor, Object key, boolean clear) {
        flushAll();
        batch.yieldTo();
        endPass();
        Entry e = obtainEntry();
        e.cleared = !clear; // 2 度目に開く描く先は前に描いた画素を残す
        e.layer = tex;
        e.opacity = 1f;
        e.surface = key;
        boolean none = scissor != null && scissor.length == 0;
        e.scissor = none ? new int[4] : scissor; // 描かない: 大きさ 0 の矩形（装置は空の鋏を受け取らない）
        if (none) e.cleared = true; // 消す範囲も無い
        e.vw = w;
        e.vh = h;
        layerStack.add(e);
        syncView();
    }

    /** 一番上が印 {@code key} の描く先か。 */
    boolean topSurfaceIs(Object key) {
        return !layerStack.isEmpty() && key.equals(layerStack.get(layerStack.size() - 1).surface);
    }

    /** 一番上の描く先を閉じる（溜めた分を吐いてから。{@code clear} なら何も描いていなくても鋏の中を消す）。 */
    void popSurface(boolean clear) {
        flushAll();
        batch.yieldTo();
        endPass();
        Entry e = layerStack.remove(layerStack.size() - 1);
        if (clear) ensureCleared(e);
        releaseEntry(e);
        syncView();
    }

    /** 今の描く先の大きさを、一番上の層（無ければ主の描画先）に合わせる。 */
    void syncView() {
        Entry top = layerStack.isEmpty() ? null : layerStack.get(layerStack.size() - 1);
        viewW = top != null && top.vw > 0 ? top.vw : width;
        viewH = top != null && top.vh > 0 ? top.vh : height;
    }

    // ------------------------------------------------------------------ 結果・表示・終了

    @Override
    public Pixmap pixmap() {
        if (closed) throw new IllegalStateException("closed");
        if (readbackValid) return readback;
        ByteBuffer buf = ensureScratchRgba(width * height * 4);
        inside(() -> GpuOwnership.once(device, f -> f.readback(mainTarget, new int[]{0, 0, width, height}, buf)));
        buf.flip();
        IntBuffer ib = buf.asIntBuffer();
        int[] dst = readback.pixels();
        for (int i = 0; i < dst.length; i++) dst[i] = Integer.rotateRight(ib.get(), 8);
        readbackValid = true;
        return readback;
    }

    public void finish() { host.finish(); }
    public void present() { host.present(mainTarget, width, height); }
    /** 描いている面（GPU の時間の問い合わせ・ホストのフェンスの待ち・窓の手番は面へ直に。M6f-7A）。 */
    public GpuSurface surface() { return host; }
    /** GPU の時間はビューの計測器へ（M6f-7A: 面はエンジンの計測器を知らず、{@link GpuSurface#onGpuTime} で渡す）。 */
    @Override public void profiler(io.github.bulixengine.core.diag.StageProfiler p) { host.onGpuTime(ns -> p.record(io.github.bulixengine.core.diag.PipelineStage.GPU, ns)); }

    @Override
    public void close() {
        closed = true;
        mine.close();
    }

    private void closeDrawn() {
        rects = null;
        mainTarget = null;
        if (drawn.size() > 0) inside(drawn::close);
    }
}
