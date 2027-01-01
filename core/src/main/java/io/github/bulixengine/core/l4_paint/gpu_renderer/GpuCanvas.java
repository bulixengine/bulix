package io.github.bulixengine.core.l4_paint.gpu_renderer;

import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.AtlasPacker;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.GpuOwnership;
import io.github.bulixengine.core.l4_paint.gpu_renderer.gpu_resources.OwnedTextures;
import io.github.bulixengine.core.l4_paint.gpu_renderer.scene3d_on_gpu.Scene3DRenderer;
import io.github.bulixengine.spi.lifetime.OwnedResources;
import io.github.bulixengine.spi.gpu.GpuTexture;
import io.github.bulixengine.spi.gpu.description.TextureDesc;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.BlendMode;
import io.github.bulixengine.core.l4_paint.paint_item.layer_effect.FilterOp;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuClip;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuSink;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l4_paint.renderer_ports.PanelPixels;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l1_base.scene3d.Scene3DSnapshots;
import io.github.bulixengine.core.l1_base.text.font.GlyphBitmap;
import java.nio.ByteBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * GPU の描画器（{@link GpuRenderBackend}）の画布: 図形・字形・画像を GPU の命令（{@link RectStream}）にする受け口
 * （BX-207 で描画器から切り出した。描画器は自分を受け口として渡さない）。描画器が回す {@code SceneRasterizer} が図形ごとに
 * ここへ渡し、受け取れなかった図形（{@code false}）だけを CPU の画素へ描く。層の口（グループ・マスク・スクロールの保持層・読み戻し）は
 * 描画先と層のスタックを持つ描画器が受け持つ。
 *
 * <p>字形のアトラス・画像のテクスチャ・外部テクスチャ・3D の場面の描画器はここが持つ。CPU が先に描いた画素があれば、
 * GPU の図形を積む前に描画器に重ねさせて描く順を保つ（{@link GpuRenderBackend#flushOverlay}）。
 */
final class GpuCanvas implements GpuSink {
    private static final int ATLAS_SIZE = 1024;
    private static final int ATLAS_MAX_SIZE = 4096;

    private final GpuRenderBackend gpu;
    /** 字形のアトラス・画像・ホストのテクスチャを包む実体。 */
    private final OwnedTextures textures;
    private AtlasPacker atlas;
    /** 画像のテクスチャ（エンジンで分け合う分と、この描画器だけの分）。 */
    final GpuCanvasImages images;
    /** このフレームで貼ったホストのテクスチャの包み（次のフレームへは持ち越さない: ホストが壊した持ち手の番号は、別の物に使い回される）。 */
    private final Map<Long, GpuTexture> externals = new HashMap<>();
    private GpuTexture atlasTex;
    private Scene3DRenderer scene3dRenderer;
    private ByteBuffer scratchGlyphBuf;
    long gpuGlyphs, gpuImages;

    GpuCanvas(GpuRenderBackend gpu) {
        this.gpu = gpu;
        this.textures = new OwnedTextures(gpu.device);
        this.images = new GpuCanvasImages(gpu);
    }

    /** 空のアトラスを作る（描画器の資源の初期化と、{@link #abandon} の次のフレームの頭。ホストの文脈の中で呼ぶ）。 */
    void init() {
        atlas = new AtlasPacker(ATLAS_SIZE, Math.min(ATLAS_MAX_SIZE, gpu.device.caps().maxTextureSize()));
        atlasTex = textures.create(TextureDesc.r8(ATLAS_SIZE, ATLAS_SIZE));
    }

    /** フレームの頭（{@code shown} はこのフレームの 3D の写し）。 */
    void beginFrame(Scene3DSnapshots shown) {
        if (atlasTex == null) init();
        images.beginFrame();
        if (!externals.isEmpty()) GpuOwnership.releaseIf(externals.values(), t -> true, t -> t, textures::release);
        if (scene3dRenderer == null) return;
        scene3dRenderer.beginFrame();
        scene3dRenderer.keepOnly(shown);
    }

    int atlasSize() { return atlas.size(); }

    /** 字形のアトラス（R8）と画像のテクスチャのバイト（資源の勘定。BX-313J）。 */
    long atlasBytes() { return atlasTex == null ? 0L : (long) atlasTex.width() * atlasTex.height(); }

    Scene3DRenderer scene3dRenderer() { return scene3dRenderer; }

    /** 溜めてまだ吐いていない図形を捨てる（走査をやり直す: 捨てた走査の図形を、消し直した主の描画先へ描かない。BX-313H）。 */
    void skipPending() {
        if (gpu.rects != null) gpu.rects.skipPending();
    }

    /** 溜めた図形を今の描画先へ吐く。 */
    void drain() {
        RectStream rects = gpu.rects;
        if (rects == null || rects.pending() == 0) return;
        rects.drain(gpu.ensurePass(), atlasTex, gpu.dummyTex, gpu.viewW, gpu.viewH);
    }

    /**
     * フレームを描き終えられなかった・閉じる: 字形のアトラス・画像・ホストのテクスチャの包みと 3D の描画器を全て捨てる（途中で終わったフレームで
     * 送ったはずの画素は、届いたか分からない）。次のフレームの頭で作り直す。
     */
    void abandon() {
        OwnedResources gone = new OwnedResources();
        gone.own(textures::releaseAll);
        gone.own(images::releaseAll);
        if (scene3dRenderer != null) gone.own(scene3dRenderer);
        scene3dRenderer = null;
        atlasTex = null;
        externals.clear();
        gone.close();
    }

    private Scene3DRenderer scenes() {
        if (scene3dRenderer == null) scene3dRenderer = new Scene3DRenderer(gpu.pipelines);
        return scene3dRenderer;
    }

    // ------------------------------------------------------------------ 層の口（描画器が受け持つ）

    @Override public boolean beginGroup(float opacity, List<FilterOp> filters, double[] map, boolean masked, boolean maskLuminance) {
        return gpu.beginGroup(opacity, filters, map, masked, maskLuminance, BlendMode.NORMAL, null);
    }
    @Override public boolean beginGroup(float opacity, List<FilterOp> filters, double[] map, boolean masked, boolean maskLuminance,
                                        BlendMode blend) {
        return gpu.beginGroup(opacity, filters, map, masked, maskLuminance, blend, null);
    }
    @Override public boolean beginGroup(float opacity, List<FilterOp> filters, double[] map, boolean masked, boolean maskLuminance,
                                        BlendMode blend, GroupExtras extras) {
        return gpu.beginGroup(opacity, filters, map, masked, maskLuminance, blend, extras);
    }
    @Override public boolean beginMask() { return gpu.beginMask(); }
    @Override public void endMask() { gpu.endMask(); }
    @Override public void endGroup() { gpu.endGroup(); }
    @Override public Pixmap snapshotTarget() { return gpu.snapshotTarget(new int[]{0, 0, gpu.viewW, gpu.viewH}); }
    @Override public Pixmap snapshotTarget(int[] region) { return gpu.snapshotTarget(region); }
    @Override public void overwriteTarget(Pixmap pixmap, int[] region) { gpu.overwriteTarget(pixmap, region); }

    // ------------------------------------------------------------------ 図形

    private void beforeShape(Matrix2D pose, float x0, float y0, float x1, float y1) {
        gpu.batch.settleIdle(); // 親へ図形を足す前に、閉じた兄弟の層を重ねる（BX-322 ⑦）
        if (gpu.rects.pending() == 0 || gpu.cpuHasPixels()) gpu.flushOverlay();
        if (!gpu.layerStack.isEmpty()) {
            double ax = pose.applyX(x0, y0), ay = pose.applyY(x0, y0), bx = pose.applyX(x1, y0), by = pose.applyY(x1, y0);
            double cx = pose.applyX(x0, y1), cy = pose.applyY(x0, y1), dx = pose.applyX(x1, y1), dy = pose.applyY(x1, y1);
            gpu.touchAndEnsureCleared(
                    (float) Math.min(Math.min(ax, bx), Math.min(cx, dx)),
                    (float) Math.min(Math.min(ay, by), Math.min(cy, dy)),
                    (float) Math.max(Math.max(ax, bx), Math.max(cx, dx)),
                    (float) Math.max(Math.max(ay, by), Math.max(cy, dy)));
        }
    }

    private static float shapeMargin(Matrix2D pose) {
        return 1f / Math.max((float) pose.meanScale(), 0.01f);
    }

    /**
     * 今の描く先の全面 {@code w × h}（デバイス画素）を、切り抜き {@code clips} の中だけ不透明な白で塗る（祖先の切り抜きの覆い率の層。BX-322 ①）。
     * 中身の図形ではないので、図形の種類の絞り（{@link GpuRenderBackend#rectOps}）の外で描く。受け取れるかは呼び手が先に確かめる。
     */
    void fillCoverage(GpuClip[] clips, int w, int h, float[] zero) {
        beforeShape(Matrix2D.IDENTITY, -1, -1, w + 1, h + 1);
        gpu.rects.push(Matrix2D.IDENTITY, 0, 0, w, h, zero, zero, 0xFFFFFFFF, clips, 1f);
    }

    @Override
    public boolean fillRoundRect(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                 int argb, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects != null && (gpu.rectOps & 1) != 0 && rects.accepts(pose, x0, y0, x1, y1, rx, ry, clips, opacity)) {
            float mg = shapeMargin(pose);
            beforeShape(pose, x0 - mg, y0 - mg, x1 + mg, y1 + mg);
            rects.push(pose, x0, y0, x1, y1, rx, ry, argb, clips, opacity);
            return true;
        }
        return false;
    }

    @Override
    public boolean strokeRoundBorder(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                     float ix0, float iy0, float ix1, float iy1, float[] irx, float[] iry, boolean innerEmpty,
                                     int[] colors, float[] widths, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects != null && (gpu.rectOps & 2) != 0 && rects.accepts(pose, x0, y0, x1, y1, rx, ry, clips, opacity)) {
            float mg = shapeMargin(pose);
            beforeShape(pose, x0 - mg, y0 - mg, x1 + mg, y1 + mg);
            rects.pushStroke(pose, x0, y0, x1, y1, rx, ry, ix0, iy0, ix1, iy1, irx, iry, innerEmpty, colors, widths, clips, opacity);
            return true;
        }
        return false;
    }

    @Override
    public boolean strokeDashedBorder(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                      float ix0, float iy0, float ix1, float iy1, float[] irx, float[] iry, boolean innerEmpty,
                                      int[] colors, float[] widths, float bx, float by, float cxm, float cym, float[] pcx, float[] pcy,
                                      float period, float dash, boolean round, float thickness, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects != null && (gpu.rectOps & 1024) != 0 && period > 0f && rects.acceptsWithExt(pose, x0, y0, x1, y1, rx, ry, clips, opacity)) {
            float mg = shapeMargin(pose);
            beforeShape(pose, x0 - mg, y0 - mg, x1 + mg, y1 + mg);
            rects.pushStrokeDashed(pose, x0, y0, x1, y1, rx, ry, ix0, iy0, ix1, iy1, irx, iry, innerEmpty, colors, widths,
                    bx, by, cxm, cym, pcx, pcy, period, dash, round, thickness, clips, opacity);
            return true;
        }
        return false;
    }

    @Override
    public boolean strokeCircleBorder(Matrix2D pose, float cx, float cy, float outerR, float innerR,
                                      float bx0, float by0, float bx1, float by1, int[] colors, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects != null && (gpu.rectOps & 128) != 0 && rects.acceptsPosed(pose, bx0, by0, bx1, by1, clips, opacity)) {
            beforeShape(pose, bx0, by0, bx1, by1);
            rects.pushCircleBorder(pose, cx, cy, outerR, innerR, bx0, by0, bx1, by1, colors, clips, opacity);
            return true;
        }
        return false;
    }

    @Override
    public boolean fillGradient(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                ShaderGradient g, float dx, float dy, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects != null && (gpu.rectOps & 16) != 0 && rects.acceptsGradient(pose, x0, y0, x1, y1, rx, ry, g, clips, opacity)) {
            float mg = shapeMargin(pose);
            beforeShape(pose, x0 - mg, y0 - mg, x1 + mg, y1 + mg);
            rects.pushGradient(pose, x0, y0, x1, y1, rx, ry, g, dx, dy, clips, opacity);
            return true;
        }
        return false;
    }

    @Override
    public boolean outerShadow(Matrix2D pose, float qx0, float qy0, float qx1, float qy1,
                               float sx0, float sy0, float sx1, float sy1, float[] srx, float[] sry, float sigma,
                               float[] hole, float[] hrx, float[] hry, int argb, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects != null && (gpu.rectOps & 4) != 0 && rects.acceptsOuterShadow(pose, qx0, qy0, qx1, qy1, clips, opacity)) {
            beforeShape(pose, qx0, qy0, qx1, qy1);
            rects.pushOuterShadow(pose, qx0, qy0, qx1, qy1, sx0, sy0, sx1, sy1, srx, sry, sigma, hole, hrx, hry, argb, clips, opacity);
            return true;
        }
        return false;
    }

    @Override
    public boolean insetShadow(Matrix2D pose, float qx0, float qy0, float qx1, float qy1, float[] rx, float[] ry,
                               float sigma, float[] hole, float[] hrx, float[] hry, int argb, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects != null && (gpu.rectOps & 8) != 0 && rects.acceptsWithExt(pose, qx0, qy0, qx1, qy1, rx, ry, clips, opacity)) {
            beforeShape(pose, qx0 - 1, qy0 - 1, qx1 + 1, qy1 + 1);
            rects.pushInsetShadow(pose, qx0, qy0, qx1, qy1, rx, ry, sigma, hole, hrx, hry, argb, clips, opacity);
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ 字形

    @Override
    public boolean drawGlyph(GlyphBitmap g, int bx, int by, int argb, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects == null || (gpu.rectOps & 32) == 0 || !atlas.fits(g)
                || !rects.acceptsGlyph(bx, by, g.width(), g.height(), clips, opacity)) return false;
        int[] slot = atlasSlot(g);
        beforeShape(Matrix2D.IDENTITY, bx, by, bx + g.width(), by + g.height());
        rects.pushGlyph(bx, by, g.width(), g.height(), slot[0], slot[1], argb, clips, opacity);
        gpuGlyphs++;
        return true;
    }

    @Override
    public boolean drawGlyphStroke(GlyphBitmap sdf, int bx, int by, float half, int argb, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects == null || (gpu.rectOps & 512) == 0 || !atlas.fits(sdf)
                || !rects.acceptsPosed(Matrix2D.IDENTITY, bx, by, bx + sdf.width(), by + sdf.height(), clips, opacity)) return false;
        int[] slot = atlasSlot(sdf);
        beforeShape(Matrix2D.IDENTITY, bx, by, bx + sdf.width(), by + sdf.height());
        rects.pushGlyphStroke(bx, by, sdf.width(), sdf.height(), slot[0], slot[1], half, argb, clips, opacity);
        gpuGlyphs++;
        return true;
    }

    @Override
    public boolean drawGlyphTransformed(Matrix2D pose, GlyphBitmap g, float ox, float oy, float s,
                                        float bx0, float by0, float bx1, float by1, int argb, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        if (rects == null || (gpu.rectOps & 256) == 0 || !atlas.fits(g)
                || !rects.acceptsPosed(pose, bx0, by0, bx1, by1, clips, opacity)) return false;
        int[] slot = atlasSlot(g);
        beforeShape(pose, bx0, by0, bx1, by1);
        rects.pushGlyphTransformed(pose, bx0, by0, bx1, by1, slot[0], slot[1], g.width(), g.height(), ox, oy, s, g.left(), g.top(),
                argb, clips, opacity);
        gpuGlyphs++;
        return true;
    }

    private int[] atlasSlot(GlyphBitmap g) {
        int[] slot = atlas.slot(g, gpu::flushAll);
        if (!atlas.lastPlacementWasNew()) return slot;
        if (atlas.lastPlacementGrew()) {
            growAtlasTexture();
            return slot;
        }
        uploadGlyph(g, slot);
        return slot;
    }

    private void growAtlasTexture() {
        gpu.endPass();
        GpuTexture old = atlasTex;
        atlasTex = textures.create(TextureDesc.r8(atlas.size(), atlas.size()));
        textures.release(old);
        atlas.forEach(this::uploadGlyph);
    }

    private void uploadGlyph(GlyphBitmap g, int[] slot) {
        gpu.endPass();
        int len = g.width() * g.height();
        if (scratchGlyphBuf == null || scratchGlyphBuf.capacity() < len) {
            scratchGlyphBuf = ByteBuffer.allocateDirect(Math.max(len, 4096));
        }
        scratchGlyphBuf.clear();
        scratchGlyphBuf.put(g.coverage(), 0, len).flip();
        gpu.activeFrame.upload(atlasTex, slot[0], slot[1], g.width(), g.height(), scratchGlyphBuf);
    }

    // ------------------------------------------------------------------ 画像・テクスチャ・3D

    @Override
    public boolean drawImage(Matrix2D pose, Pixmap image, float bx0, float by0, float bx1, float by1,
                             float px0, float py0, float sx, float sy,
                             float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                             int taps, float stepX, float stepY, Tiling tiling, GpuClip[] clips, float opacity) {
        if (image.width() > 8192 || image.height() > 8192) return false;
        if (!acceptsRectImage(pose, bx0, by0, bx1, by1, rx, ry, clips, opacity, 64)) return false;
        gpu.flushOverlay();
        GpuCanvasImages.Entry e = images.of(image);
        pushRectImage(pose, e.texture, e.opaque, image.width(), image.height(), bx0, by0, bx1, by1, px0, py0, sx, sy,
                x0, y0, x1, y1, rx, ry, taps, stepX, stepY, tiling, clips, opacity);
        return true;
    }

    @Override
    public boolean drawTexture(Matrix2D pose, long handle, int imgW, int imgH, float bx0, float by0, float bx1, float by1,
                               float px0, float py0, float sx, float sy,
                               float x0, float y0, float x1, float y1, float[] rx, float[] ry, GpuClip[] clips, float opacity) {
        if (handle == 0L || imgW <= 0 || imgH <= 0 || imgW > 16384 || imgH > 16384) return false;
        if (!acceptsRectImage(pose, bx0, by0, bx1, by1, rx, ry, clips, opacity, 2048)) return false;
        gpu.flushOverlay();
        GpuTexture tex = external(handle, imgW, imgH);
        pushRectImage(pose, tex, false, imgW, imgH, bx0, by0, bx1, by1, px0, py0, sx, sy, x0, y0, x1, y1, rx, ry, 1, 0f, 0f, Tiling.NONE, clips, opacity);
        return true;
    }

    @Override
    public void waitForHost(long fence) {
        gpu.surface().waitForHost(fence);
    }

    private GpuTexture external(long handle, int w, int h) {
        GpuTexture t = externals.get(handle);
        if (t != null && t.width() == w && t.height() == h) return t;
        if (t != null) drain(); // 溜めた図形が、前の大きさの包みを貼るかもしれない
        GpuTexture made = textures.own(gpu.device.wrapExternal(handle, w, h));
        externals.put(handle, made);
        textures.release(t);
        return made;
    }

    @Override
    public boolean drawScene3D(Matrix2D pose, ViewportSnapshot view, PanelPixels panels, int fboW, int fboH,
                               float x0, float y0, float x1, float y1,
                               float[] rx, float[] ry, GpuClip[] clips, float opacity) {
        if (view == null || fboW <= 0 || fboH <= 0 || !(x1 > x0) || !(y1 > y0)) return false;
        if (!acceptsRectImage(pose, x0, y0, x1, y1, rx, ry, clips, opacity, 2048)) return false;
        gpu.flushOverlay();
        gpu.endPass();
        GpuTexture tex = scenes().render(gpu.activeFrame, view, panels, fboW, fboH);
        float w = x1 - x0, h = y1 - y0;
        float sx = (float) fboW / w, sy = (float) fboH / h;
        boolean opaque = view.world().look().clearColorArgb() >>> 24 == 0xFF; // 仕上げのパスが背景に重ねるので、場面が何であっても全ての画素が不透明
        pushRectImage(pose, tex, opaque, fboW, fboH, x0, y0, x1, y1, x0, y0, sx, sy, x0, y0, x1, y1, rx, ry, 1, 0f, 0f, Tiling.NONE, clips, opacity);
        return true;
    }

    /** 板の絵の無い窓を描く（単発の撮影）。 */
    Pixmap renderScene3DPixmap(ViewportSnapshot view, int fboW, int fboH) { return renderScene3DPixmap(view, PanelPixels.NONE, fboW, fboH); }

    @Override
    public Pixmap renderScene3DPixmap(ViewportSnapshot view, PanelPixels panels, int fboW, int fboH) {
        if (view == null || fboW <= 0 || fboH <= 0) return null;
        Pixmap pm = new Pixmap(fboW, fboH);
        if (gpu.activeFrame != null) {
            gpu.endPass();
            GpuTexture tex = scenes().render(gpu.activeFrame, view, panels, fboW, fboH);
            scenes().readTexturePixelsArgb(gpu.activeFrame, tex, fboW, fboH, pm.pixels());
        } else {
            gpu.inside(() -> {
                int[] argb = scenes().readTexturePixelsArgb(scenes().render(view, fboW, fboH), fboW, fboH);
                System.arraycopy(argb, 0, pm.pixels(), 0, Math.min(argb.length, pm.pixels().length));
            });
        }
        return pm;
    }

    /** 画像を貼る図形として受け取れるか（{@code maskBit} は図形の種類の切り分けの印）。 */
    boolean acceptsRectImage(Matrix2D pose, float bx0, float by0, float bx1, float by1, float[] rx, float[] ry,
                             GpuClip[] clips, float opacity, int maskBit) {
        RectStream rects = gpu.rects;
        if (rects == null || (gpu.rectOps & maskBit) == 0) return false;
        float m = 1f / Math.max((float) pose.meanScale(), 0.01f);
        return rects.acceptsImage(pose, bx0 - m, by0 - m, bx1 + m, by1 + m, rx, ry, clips, opacity);
    }

    /** テクスチャ {@code tex}（全ての画素が不透明なら {@code opaque}。分からなければ偽）を貼る図形を積む（溜めた図形と一緒に貼れる枚数を超えるなら先に吐く）。 */
    void pushRectImage(Matrix2D pose, GpuTexture tex, boolean opaque, int imgW, int imgH, float bx0, float by0, float bx1, float by1,
                       float px0, float py0, float sx, float sy, float x0, float y0, float x1, float y1,
                       float[] rx, float[] ry, int taps, float stepX, float stepY, Tiling tiling, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        float m = 1f / Math.max((float) pose.meanScale(), 0.01f);
        beforeShape(pose, bx0 - m, by0 - m, bx1 + m, by1 + m);
        gpuImages++;
        if ((gpu.rectOps & RectStream.COVERS) != 0 && rects.pushCover(tex, opaque, gpu.damage.current(), gpu.viewW, gpu.viewH, pose, bx0 - m, by0 - m, bx1 + m, by1 + m, px0, py0, sx, sy,
                x0, y0, x1, y1, rx, ry, imgW, imgH, taps, stepX, stepY, tiling, clips, opacity)) return;
        if (!rects.hasRoomFor(tex)) drain();
        rects.pushImage(tex, pose, bx0 - m, by0 - m, bx1 + m, by1 + m, px0, py0, sx, sy, x0, y0, x1, y1, rx, ry, imgW, imgH,
                taps, stepX, stepY, tiling, clips, opacity);
    }
}
