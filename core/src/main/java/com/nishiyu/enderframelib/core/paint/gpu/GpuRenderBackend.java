package com.nishiyu.enderframelib.core.paint.gpu;
import com.nishiyu.enderframelib.core.paint.model.*;
import com.nishiyu.enderframelib.core.paint.port.*;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.LoadOp;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.PipelineDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.TextureDesc;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuBindings;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuDevice;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuFrame;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuPass;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuPipeline;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuTexture;
import com.nishiyu.enderframelib.core.kernel.gpu.shader.ShaderPrograms;
import com.nishiyu.enderframelib.core.paint.RenderBackend;
import com.nishiyu.enderframelib.core.paint.RetainPlan;
import com.nishiyu.enderframelib.core.paint.PreparedFrame;
import com.nishiyu.enderframelib.core.paint.RenderFrame;
import com.nishiyu.enderframelib.core.paint.resource.PaintResources;
import com.nishiyu.enderframelib.core.paint.software.SceneRasterizer;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.scene3d.Scene3DSnapshot;
import com.nishiyu.enderframelib.core.text.font.GlyphBitmap;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * RHI ({@link GpuDevice}) 上だけで動く API 非依存の GPU 描画バックエンド。
 * GL・GLFW・OS ウィンドウの型を一切持たず、コンテキスト制御と表示は {@link GpuSurfaceHost} を通じて行う。
 *
 * <p>フレームは自分で回す（M3b-4.28）: 自分の {@link SceneRasterizer} が走査器を回して項目を図形にし、図形・層をまず自分の画布
 * （{@link GpuCanvas}）へ渡す。画布が受け取らなかった図形だけを {@link SceneRasterizer} が CPU の画素へ描き、ここがその範囲を
 * 読んで重ねる（{@link #flushOverlay}）。向きは一方向で、CPU の描画器（{@code SoftwareRenderBackend}）を経ない。
 * このクラスは描画先・層のスタック（グループ・マスク・スクロールの保持層）・CPU の画素の重ね・読み戻しを持つ。
 */
public final class GpuRenderBackend implements RenderBackend {
    static final com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuBuffer[] NO_BUFFERS = new com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuBuffer[0];

    public static final int DEFAULT_MAX_LAYER_DEPTH = 32; // 層の深さの上限の既定（{@link #maxLayerDepth(int)}）

    private static final long LAYER_VRAM_BUDGET = 512L * 1024 * 1024;
    static final int MAX_CLIP_VEC = 96;
    private static final int MAX_RETAINED = 3;

    final GpuSurfaceHost host;
    final GpuDevice device;
    /** フィルタの効果の段（{@link GpuEffects}）。 */
    private final GpuEffects fx = new GpuEffects(this);
    /** 図形・字形・画像を GPU の命令にする画布（{@link SceneRasterizer} が図形を渡す先）。 */
    private final GpuCanvas canvas = new GpuCanvas(this);
    /** 描き直す範囲の鋏（M3e-7。走査が範囲を決めた時点で主の描画先を開く）。 */
    final GpuDamagePass damage = new GpuDamagePass(this);

    int width;
    int height;
    private float dpr;
    private final PaintResources resources = new PaintResources();
    /** 層の深さの上限と、矩形の木（{@link RectStream}）に載せる図形の種類（ビット 0〜11）。描画器ごとの設定（M4-2。以前はプロセス共有の {@code static volatile}）。 */
    private int maxLayerDepth = DEFAULT_MAX_LAYER_DEPTH;
    int rectOps = RectStream.ALL_OPS;
    /** 走査と図形への分解・画布が受け取らなかった図形の CPU の画素（M3b-4.28。CPU の描画器ではなく、この描画器が回す部品）。 */
    private SceneRasterizer cpu;
    RectStream rects;

    private GpuPipeline texBlendPipeline;
    private GpuPipeline texCopyPipeline;
    GpuPipeline fxBlendPipeline;
    GpuPipeline fxCopyPipeline;

    private GpuTexture mainTarget;
    private GpuTexture overlayTex;
    GpuTexture dummyTex;

    private final GpuTexture[] texSampler = new GpuTexture[1];
    private final ByteBuffer texUniforms = ByteBuffer.allocateDirect(ShaderPrograms.TEX.uniformBytes())
            .order(ByteOrder.nativeOrder());
    private ByteBuffer scratchRgbaBuf;

    private Pixmap readback;
    private Pixmap snapshotPm;
    private int clearPremul = 0;
    private boolean readbackValid;
    private PreparedFrame lastPrepared; // 最後に準備したフレーム（render がこれでなければ CPU の準備をやり直す）
    private boolean closed;
    /** 描き終えた前のフレームの塗りの色（符号なし）。描き終えていなければ -1（{@link #needsRepaint}。M3b-4b-4b）。 */
    private long paintedClear = -1L;

    GpuFrame activeFrame;
    private GpuPass activePass;
    private boolean activeMainCleared;

    private long overlayFlushes, readbacks;
    private long scrollLayersSkipped, scrollLayersRecorded;
    private long seenOverflows;
    private boolean retainOverflow;
    private boolean retainScrollLayers = true; // スクロール層を保持するか（描画器ごと。切ると毎フレーム全部を描く。絵は同じでなければならない）
    boolean boundedLayers = true, downsampledBlur = true; // 層の効果を描いた範囲に限る・大きなぼかしを縮小する（比較の基準用。描画器ごと。M3b-4.31）

    // 層の管理
    final ArrayDeque<GpuTexture> layerPool = new ArrayDeque<>();
    final ArrayList<Entry> layerStack = new ArrayList<>();
    private final ArrayList<GpuTexture> allLayers = new ArrayList<>();
    private final LinkedHashMap<String, Retained> retained = new LinkedHashMap<>(8, 0.75f, true);
    private final HashMap<String, Matrix2D> seenScrollPose = new HashMap<>();
    private final HashMap<String, Object> seenScrollToken = new HashMap<>();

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
        boolean cleared;
        String retainKey;
        int[] scissor; // 層へのパスの鋏（GpuDamagePass#layer。null = 全面）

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
            unbounded = cleared = false;
            retainKey = null;
            scissor = null;
        }
    }

    /**
     * 層の記録（{@link Entry}）の使い回し（B12）。不透明度が動くアニメーションは毎フレーム層を開くので、層ごとの記録と既定の配列を
     * 作らない。開くと {@link #obtainEntry}、閉じて使い終えたら {@link #releaseEntry}。
     */
    private final java.util.ArrayDeque<Entry> entryPool = new java.util.ArrayDeque<>();

    private Entry obtainEntry() {
        Entry e = entryPool.pollFirst();
        return e != null ? e : new Entry();
    }

    private void releaseEntry(Entry e) {
        e.reset();
        if (entryPool.size() < 64) entryPool.addFirst(e);
    }

    private static final class Retained {
        GpuTexture layer;
        Object token;
        Matrix2D pose;
    }

    enum StageKind { COLOR, BLUR, DROP }

    static final class Stage {
        StageKind kind;
        float[] matrix;
        float opacity = 1f;
        float sigma, dx, dy;
        int color;
    }

    public GpuRenderBackend(GpuSurfaceHost host, int cssW, int cssH, float devicePixelRatio) {
        if (!(devicePixelRatio > 0f)) throw new IllegalArgumentException("devicePixelRatio must be > 0");
        this.host = host;
        this.device = host.device();
        this.dpr = devicePixelRatio;
        this.width = Math.max(1, Math.round(cssW * devicePixelRatio));
        this.height = Math.max(1, Math.round(cssH * devicePixelRatio));
        this.cpu = newRasterizer(cssW, cssH);
        this.readback = new Pixmap(width, height);
        host.enter();
        try {
            initResources();
        } finally {
            host.exit();
        }
    }

    /** 走査と図形への分解の部品（補間の状態はフレームのシーンが持つビューの表。文字・画像の供給元は自分のものを共有する）。 */
    private SceneRasterizer newRasterizer(int cssW, int cssH) {
        return new SceneRasterizer(cssW, cssH, dpr, resources, SceneRasterizer.Switches.DEFAULT);
    }

    private void initResources() {
        this.mainTarget = device.createTexture(TextureDesc.rgba8(width, height, true));
        canvas.init();
        this.dummyTex = device.createTexture(TextureDesc.rgba8(1, 1, false));
        GpuFrame initFrame = device.beginFrame();
        ByteBuffer zero = ByteBuffer.allocateDirect(4);
        initFrame.upload(dummyTex, 0, 0, 1, 1, zero);
        initFrame.end();

        this.texBlendPipeline = device.createPipeline(new PipelineDesc("tex", true, false));
        this.texCopyPipeline = device.createPipeline(new PipelineDesc("tex", false, false));
        this.fxBlendPipeline = device.createPipeline(new PipelineDesc("fx", true, false));
        this.fxCopyPipeline = device.createPipeline(new PipelineDesc("fx", false, false));

        this.rects = RectStream.open(device);
    }

    /** 図形を GPU の矩形の木で描くか（既定は描く。切ると図形は全て CPU の画素へ描き GPU は重ねるだけ＝矩形の木を作れない環境と同じ経路）。比較の基準用。 */
    public GpuRenderBackend rectTrees(boolean on) {
        if (closed || on == (rects != null)) return this;
        host.enter();
        try { if (on) rects = RectStream.open(device); else { releaseRetained(); rects.close(); rects = null; } } finally { host.exit(); }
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
        if (!retained.isEmpty()) {
            host.enter();
            try {
                releaseRetained();
            } finally {
                host.exit();
            }
        }
        resources.fonts(resolver);
        return this;
    }

    /** 画像・3D の場面・ホストの中身の供給元（差し替えは持ち主に書けば、CPU の保険の描画器にも見える）。書体は {@link #fonts}。 */
    public PaintResources resources() { return resources; }

    public GpuRenderBackend clearColor(int argb) {
        this.clearPremul = Pixmap.premultiply(argb);
        return this;
    }

    public Scene3DRenderer scene3dRenderer() { return canvas.scene3dRenderer(); }
    /** 層の深さの上限・矩形の木に載せる図形の種類を変える（比較の基準・切り分け用。最初のフレームの前に呼ぶ。絵は既定と同じでなければならない）。 */
    public GpuRenderBackend maxLayerDepth(int depth) { this.maxLayerDepth = Math.max(2, depth); return this; }
    public GpuRenderBackend rectOps(int mask) { this.rectOps = mask & RectStream.ALL_OPS; return this; }
    /** 3D の場面を GPU で描き、事前乗算 ARGB の画素へ読み戻す（照合・書き出し用）。 */
    public Pixmap renderScene3DPixmap(Scene3DSnapshot world, int fboW, int fboH) { return canvas.renderScene3DPixmap(world, fboW, fboH); }
    @Override public float devicePixelRatio() { return dpr; }
    /** 描く前の準備（前に描き終えた画素を今の入力でも使えるなら描き直し不要。範囲は CPU の部品が求め、描くときは範囲だけ。M3e-7）。 */
    @Override public PreparedFrame prepare(RenderFrame f) {
        if (lastPrepared != null && lastPrepared.needsRepaint()) paintedClear = -1L; // 描き直しの要る準備を描かなかった: 範囲が抜けるので次は全面
        PreparedFrame c = cpu.prepare(f);
        return lastPrepared = new PreparedFrame(f, null, null, closed || c.needsRepaint() || paintedClear != Integer.toUnsignedLong(clearPremul), c);
    }
    /** 次の準備で描き直しを要るにする（書体の登録など、描画器の外の事情で絵が変わるとホストが知ったとき）。 */
    public void invalidate() { paintedClear = -1L; }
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
    public void retainScrollLayers(boolean on) { retainScrollLayers = on; } // 切り分け・比較の基準用（既定は保持する）
    public long scrollLayersSkipped() { return scrollLayersSkipped; }
    public long scrollLayersRecorded() { return scrollLayersRecorded; }
    public int atlasSize() { return canvas.atlasSize(); }
    public boolean cpuPixelsAllocated() { return cpu.isRootAllocated(); }
    public boolean overlayTextureAllocated() { return overlayTex != null; }

    /**
     * 描画先を {@code cssW × cssH} CSS px・倍率 {@code devicePixelRatio} にする（倍率は窓が別の DPI の画面へ移ったときに変わる。計画書 §3.8
     * M6c ①）。正でない大きさ・倍率は無視する。
     */
    public void resize(int cssW, int cssH, float devicePixelRatio) {
        if (closed || cssW <= 0 || cssH <= 0 || !(devicePixelRatio > 0f)) return;
        int nextW = Math.max(1, Math.round(cssW * devicePixelRatio)), nextH = Math.max(1, Math.round(cssH * devicePixelRatio));
        if (nextW == width && nextH == height && devicePixelRatio == dpr) return;
        host.enter();
        try {
            this.dpr = devicePixelRatio;
            this.width = nextW;
            this.height = nextH;
            this.cpu = newRasterizer(cssW, cssH);
            this.paintedClear = -1L;
            this.readback = new Pixmap(width, height);
            this.snapshotPm = null;
            releaseRetained();
            retainOverflow = false;
            for (GpuTexture l : allLayers) l.close();
            allLayers.clear();
            layerPool.clear();
            if (mainTarget != null) mainTarget.close();
            mainTarget = device.createTexture(TextureDesc.rgba8(width, height, true));
            if (overlayTex != null) {
                overlayTex.close();
                overlayTex = device.createTexture(TextureDesc.rgba8(width, height, false));
            }
        } finally {
            host.exit();
        }
    }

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
                cpu.clearDirty();
                for (Entry left : layerStack) releaseEntry(left);
                layerStack.clear();
                layerPool.clear();
                layerPool.addAll(allLayers);
                canvas.beginFrame();
                if (rects != null) rects.begin();

                activeMainCleared = false;
                activeFrame = device.beginFrame();
                boolean ended = false;
                try {
                    // 走査と図形への分解は自分の部品が回し、図形は画布へ、画布が断った図形だけを CPU の画素へ（一方向）。主の描画先は範囲が決まったら開く
                    cpu.paintOver(c, canvas, true, damage); // スクロール量は整数画素へ丸める（保持層の有無で絵を変えない）
                    while (!layerStack.isEmpty()) endGroup();
                    flushAll();
                    endPass();
                    activeFrame.end();
                    ended = true;
                } finally {
                    if (activePass != null) { activePass.end(); activePass = null; }
                    if (!ended && activeFrame != null) activeFrame.end();
                    activeFrame = null;
                }

                if (rects != null && rects.overflows != seenOverflows) {
                    seenOverflows = rects.overflows;
                    if (!retainOverflow) { retainOverflow = true; releaseRetained(); }
                }
                host.publishFrame();
                paintedClear = Integer.toUnsignedLong(clearPremul);
            } finally {
                host.endTiming();
            }
        } finally {
            host.exit();
        }
    }

    GpuTexture currentTarget() {
        return layerStack.isEmpty() ? mainTarget : layerStack.get(layerStack.size() - 1).layer;
    }

    /** 主の描画先を、鋏（{@link GpuDamagePass#main}）の中だけ塗りの色で消して開く（{@link GpuDamagePass#open}）。 */
    void openMain() { endPass(); activeMainCleared = false; ensurePass(); }

    void endPass() {
        if (activePass != null) {
            activePass.end();
            activePass = null;
        }
    }

    /** 現在の描画ターゲット（main または最上層）に対する通常パスを開く（必要なら初回クリア）。 */
    GpuPass ensurePass() {
        if (activePass != null) return activePass;
        GpuTexture target = currentTarget();
        if (layerStack.isEmpty()) {
            LoadOp op = activeMainCleared ? LoadOp.LOAD : LoadOp.CLEAR;
            activeMainCleared = true;
            activePass = activeFrame.beginPass(target, op, clearPremul, damage.main());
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

    /** CPU が描いた範囲の画素を、溜めた図形の後に重ねる（描く順を保つ）。 */
    void flushOverlay() {
        int[] b = cpu.dirtyBounds();
        if (b == null) return;
        overlayFlushes++;
        canvas.drain();
        drawPixels(cpu.pixmap().pixels(), b, false);
        cpu.clearDirty();
    }

    /** 今の描画先を読み戻す（GPU の層が足りず CPU の層に落ちた混合・背景のフィルターが使う。{@code GpuLayerSink#snapshotTarget}）。 */
    Pixmap snapshotTarget() {
        return snapshotTarget(new int[]{0, 0, width, height});
    }

    Pixmap snapshotTarget(int[] region) {
        readbacks++;
        int x0 = Math.max(0, region[0]), y0 = Math.max(0, region[1]);
        int x1 = Math.min(width, region[2]), y1 = Math.min(height, region[3]);
        if (snapshotPm == null) snapshotPm = new Pixmap(width, height);
        Pixmap pm = snapshotPm;
        int rw = x1 - x0, rh = y1 - y0;
        if (rw <= 0 || rh <= 0) return pm;
        ByteBuffer buf = ensureScratchRgba(rw * rh * 4);
        if (activeFrame != null) {
            flushAll();
            if (!layerStack.isEmpty()) ensureCleared(layerStack.get(layerStack.size() - 1));
            endPass();
            activeFrame.readback(currentTarget(), new int[]{x0, y0, rw, rh}, buf);
        } else {
            host.enter();
            try {
                GpuFrame f = device.beginFrame();
                try {
                    f.readback(currentTarget(), new int[]{x0, y0, rw, rh}, buf);
                } finally {
                    f.end();
                }
            } finally {
                host.exit();
            }
        }
        buf.flip();
        IntBuffer ib = buf.asIntBuffer();
        int[] dst = pm.pixels();
        for (int y = 0; y < rh; y++) {
            int rowOff = (y0 + y) * width + x0;
            for (int x = 0; x < rw; x++) {
                dst[rowOff + x] = Integer.rotateRight(ib.get(), 8);
            }
        }
        return pm;
    }

    void overwriteTarget(Pixmap pixmap, int[] region) {
        flushAll();
        drawPixels(pixmap.pixels(), region, true);
    }

    private void drawPixels(int[] src, int[] b, boolean overwrite) {
        touchBounds(b[0], b[1], b[2], b[3]);
        int bw = b[2] - b[0], bh = b[3] - b[1];
        endPass();
        if (overlayTex == null) {
            overlayTex = device.createTexture(TextureDesc.rgba8(width, height, false));
        }
        ByteBuffer buf = ensureScratchRgba(bw * bh * 4);
        IntBuffer ib = buf.asIntBuffer();
        for (int y = 0; y < bh; y++) {
            int rowOff = (b[1] + y) * width + b[0];
            for (int x = 0; x < bw; x++) {
                ib.put(Integer.rotateLeft(src[rowOff + x], 8));
            }
        }
        buf.limit(bw * bh * 4).position(0);
        activeFrame.upload(overlayTex, b[0], b[1], bw, bh, buf);

        GpuPass pass = ensurePass();
        texUniforms.clear();
        texUniforms.putFloat(b[0]).putFloat(b[1]).putFloat(b[2]).putFloat(b[3]);
        texUniforms.putFloat(width).putFloat(height);
        texUniforms.putFloat(1f);
        texUniforms.putInt(0); // RHI upload 済みテクスチャは描画先と同じ向き
        texUniforms.flip();
        texSampler[0] = overlayTex;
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

    GpuTexture acquireLayer() {
        GpuTexture l = layerPool.pollFirst();
        if (l != null) return l;
        return createLayer(true);
    }

    private GpuTexture createLayer(boolean pooled) {
        GpuTexture l = device.createTexture(TextureDesc.rgba8Linear(width, height, true));
        if (pooled) allLayers.add(l);
        if (activeFrame != null) {
            endPass();
            GpuPass p = activeFrame.beginPass(l, LoadOp.CLEAR, 0, null);
            p.end();
        } else {
            GpuFrame f = device.beginFrame();
            GpuPass p = f.beginPass(l, LoadOp.CLEAR, 0, null);
            p.end();
            f.end();
        }
        return l;
    }

    /** グループの層を開く（{@code GpuLayerSink#beginGroup}。画布から呼ばれる）。開けなければ false（CPU が層を持つ）。 */
    boolean beginGroup(float opacity, List<FilterOp> filters, double[] map, boolean masked, boolean maskLuminance,
                       BlendMode blend, GpuLayerSink.GroupExtras extras) {
        if (extras != null && (extras.pose() == null || extras.pose().invert() == null
                || (extras.clip() != null && (extras.clip().data().length + 3) / 4 > MAX_CLIP_VEC))) {
            return false;
        }
        if (layerStack.size() >= maxLayerDepth - 1) return false;
        if (layerPool.isEmpty() && (allLayers.size() + 1L) * width * height * 4L > LAYER_VRAM_BUDGET) return false;
        flushAll();
        endPass();
        GpuTexture l = acquireLayer();
        if (l == null) return false;
        Entry e = obtainEntry();
        e.scissor = damage.layer(filters, extras);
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
        endPass();
        GpuTexture l = acquireLayer();
        if (l == null) return false;
        Entry e = obtainEntry();
        e.scissor = damage.current(); // マスクは中身の層と同じ画素を読む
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
        flushAll();
        endPass();
        Entry e = layerStack.remove(layerStack.size() - 1);
        try {
            fx.endGroup(e);
        } finally {
            releaseEntry(e);
        }
    }

    ByteBuffer ensureScratchRgba(int bytes) {
        if (scratchRgbaBuf == null || scratchRgbaBuf.capacity() < bytes) {
            scratchRgbaBuf = ByteBuffer.allocateDirect(Math.max(bytes, 4096)).order(ByteOrder.BIG_ENDIAN);
        }
        scratchRgbaBuf.clear();
        return scratchRgbaBuf;
    }

    // ------------------------------------------------------------------ 保持するスクロール層

    private void releaseRetained() {
        for (Retained r : retained.values()) {
            if (r.layer != null) r.layer.close();
        }
        retained.clear();
        seenScrollPose.clear();
        seenScrollToken.clear();
    }

    /** スクロールの中身を保持層にするか（{@code GpuLayerSink#planScrollLayerBounds}。画布から呼ばれる）。 */
    RetainPlan planScrollLayerBounds(String key, Object token, Matrix2D pose, int x0, int y0, int x1, int y1) {
        RetainPlan NONE = RetainPlan.NONE;
        if (!retainScrollLayers || retainOverflow || rects == null || closed || !layerStack.isEmpty()) return NONE;
        if ((long) (x1 - x0) * (y1 - y0) * 8L < (long) width * height) return NONE;
        Retained r = retained.get(key);
        if (r == null) {
            Matrix2D was = seenScrollPose.get(key);
            Object wasToken = seenScrollToken.get(key);
            seenScrollPose.put(key, pose);
            seenScrollToken.put(key, token);
            boolean moved = was != null && wasToken == token && (was.e() != pose.e() || was.f() != pose.f());
            if (!moved) return NONE;
        }
        if (r != null && r.token == token && samePose(r.pose, pose)) {
            int dx = (int) Math.round(pose.e() - r.pose.e()), dy = (int) Math.round(pose.f() - r.pose.f());
            if (x0 - dx >= 0 && y0 - dy >= 0 && x1 - dx <= width && y1 - dy <= height) return RetainPlan.SKIP;
        }
        if (r == null) {
            while (retained.size() >= MAX_RETAINED) {
                String oldest = retained.keySet().iterator().next();
                Retained rem = retained.remove(oldest);
                if (rem.layer != null) rem.layer.close();
            }
            GpuTexture layer = createLayer(false);
            if (layer == null) return NONE;
            r = new Retained();
            r.layer = layer;
            retained.put(key, r);
        }
        r.token = null;
        return RetainPlan.RECORD;
    }

    private static boolean samePose(Matrix2D a, Matrix2D b) {
        return a != null && a.a() == b.a() && a.b() == b.b() && a.c() == b.c() && a.d() == b.d();
    }

    void beginScrollLayer(GpuScrollLayer l) {
        Retained r = retained.get(l.key());
        if (r == null) return;
        flushAll();
        endPass();
        Entry e = obtainEntry();
        e.layer = r.layer;
        e.opacity = 1f;
        e.retainKey = l.key();
        layerStack.add(e);
    }

    boolean endScrollLayer(GpuScrollLayer l) {
        if (layerStack.isEmpty() || !l.key().equals(layerStack.get(layerStack.size() - 1).retainKey)) return false;
        flushAll();
        endPass();
        Entry e = layerStack.remove(layerStack.size() - 1);
        ensureCleared(e);
        releaseEntry(e);
        Retained r = retained.get(l.key());
        if (r == null) return false;
        r.token = l.token();
        r.pose = l.pose();
        scrollLayersRecorded++;
        compositeRetained(r, 0, 0, l);
        return true;
    }

    void drawScrollLayer(GpuScrollLayer l) {
        Retained r = retained.get(l.key());
        if (r == null || r.token == null) return;
        scrollLayersSkipped++;
        compositeRetained(r, (int) Math.round(l.pose().e() - r.pose.e()), (int) Math.round(l.pose().f() - r.pose.f()), l);
    }

    private void compositeRetained(Retained r, int dx, int dy, GpuScrollLayer l) {
        int[] b = l.bounds();
        float x0 = Math.max(0, b[0]), y0 = Math.max(0, b[1]), x1 = Math.min(width, b[2]), y1 = Math.min(height, b[3]);
        if (x1 <= x0 || y1 <= y0) return;
        float[] zero = new float[4];
        if (!canvas.acceptsRectImage(Matrix2D.IDENTITY, x0, y0, x1, y1, zero, zero, l.clip(), 1f, 2048)) return;
        boolean flip = device.caps().bottomUpFramebuffer(); // 層の行の向きは API に依る（GL は下から上・Vulkan は上から下。以前は GL 決め打ちで Vulkan だけ上下反転。T2b）
        flushOverlay();
        canvas.pushRectImage(Matrix2D.IDENTITY, r.layer, width, height, x0, y0, x1, y1, dx, flip ? dy + height : dy, 1f, flip ? -1f : 1f, x0, y0, x1, y1, zero, zero, 1, 0f, 0f, l.clip(), 1f);
    }

    // ------------------------------------------------------------------ 結果・表示・終了

    @Override
    public Pixmap pixmap() {
        if (closed) throw new IllegalStateException("closed");
        if (readbackValid) return readback;
        host.enter();
        try {
            GpuFrame f = device.beginFrame();
            ByteBuffer buf = ensureScratchRgba(width * height * 4);
            f.readback(mainTarget, new int[]{0, 0, width, height}, buf);
            f.end();
            buf.flip();
            IntBuffer ib = buf.asIntBuffer();
            int[] dst = readback.pixels();
            for (int i = 0; i < dst.length; i++) {
                dst[i] = Integer.rotateRight(ib.get(), 8);
            }
        } finally {
            host.exit();
        }
        readbackValid = true;
        return readback;
    }

    public boolean enableGpuTiming() { return host.enableGpuTiming(); }
    public double lastGpuMillis() { return host.lastGpuMillis(); }
    public void finish() { host.finish(); }
    public void waitForRender() { host.waitForRender(); }
    public void present() { host.present(mainTarget, width, height); }
    public boolean shouldClose() { return host.shouldClose(); }
    public void pollEvents() { host.pollEvents(); }
    public long windowHandle() { return host.windowHandle(); }

    @Override
    public void close() {
        if (closed) return;
        closed = true;
        host.enter();
        try {
            releaseRetained();
            if (rects != null) { rects.close(); rects = null; }
            canvas.close();
            if (texBlendPipeline != null) { texBlendPipeline.close(); texBlendPipeline = null; }
            if (texCopyPipeline != null) { texCopyPipeline.close(); texCopyPipeline = null; }
            if (fxBlendPipeline != null) { fxBlendPipeline.close(); fxBlendPipeline = null; }
            if (fxCopyPipeline != null) { fxCopyPipeline.close(); fxCopyPipeline = null; }
            for (GpuTexture l : allLayers) l.close();
            allLayers.clear();
            layerPool.clear();
            if (mainTarget != null) { mainTarget.close(); mainTarget = null; }
            if (overlayTex != null) { overlayTex.close(); overlayTex = null; }
            if (dummyTex != null) { dummyTex.close(); dummyTex = null; }
        } finally {
            host.exit();
            host.close();
        }
    }
}
