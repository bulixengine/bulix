package com.nishiyu.enderframelib.core.paint.gpu;

import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuPass;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.GpuTexture;
import com.nishiyu.enderframelib.core.kernel.gpu.rhi.TextureDesc;
import com.nishiyu.enderframelib.core.paint.RetainPlan;
import com.nishiyu.enderframelib.core.paint.model.BlendMode;
import com.nishiyu.enderframelib.core.paint.model.FilterOp;
import com.nishiyu.enderframelib.core.paint.model.ShaderGradient;
import com.nishiyu.enderframelib.core.paint.port.GpuClip;
import com.nishiyu.enderframelib.core.paint.port.GpuScrollLayer;
import com.nishiyu.enderframelib.core.paint.port.GpuSink;
import com.nishiyu.enderframelib.core.raster.Matrix2D;
import com.nishiyu.enderframelib.core.raster.Pixmap;
import com.nishiyu.enderframelib.core.scene3d.Scene3DSnapshot;
import com.nishiyu.enderframelib.core.text.font.GlyphBitmap;
import java.nio.ByteBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * GPU の描画器（{@link GpuRenderBackend}）の画布: 図形・字形・画像を GPU の命令（{@link RectStream}）にする受け口
 * （M3b-4.28 で描画器から切り出した。描画器は自分を受け口として渡さない）。描画器が回す {@code SceneRasterizer} が図形ごとに
 * ここへ渡し、受け取れなかった図形（{@code false}）だけを CPU の画素へ描く。層の口（グループ・マスク・スクロールの保持層・読み戻し）は
 * 描画先と層のスタックを持つ描画器が受け持つ。
 *
 * <p>字形のアトラス・画像のテクスチャ・外部テクスチャ・3D の場面の描画器はここが持つ。CPU が先に描いた画素があれば、
 * GPU の図形を積む前に描画器に重ねさせて描く順を保つ（{@link GpuRenderBackend#flushOverlay}）。
 */
final class GpuCanvas implements GpuSink {
    private static final int ATLAS_SIZE = 1024;
    private static final int ATLAS_MAX_SIZE = 4096;
    private static final int IMAGE_CACHE_LIMIT = 64;

    private final GpuRenderBackend gpu;
    private final AtlasPacker atlas = new AtlasPacker(ATLAS_SIZE, ATLAS_MAX_SIZE);
    private final ImageTextureCache<Pixmap> imageTex = new ImageTextureCache<>(IMAGE_CACHE_LIMIT);
    private final Map<Long, GpuTexture> externalTexCache = new HashMap<>();
    private GpuTexture atlasTex;
    /** 溜めている図形が貼る画像のテクスチャ（溜めた図形は 1 つの画像しか貼れない。違う画像の前に吐く）。 */
    private GpuTexture rectRunImg;
    private Scene3DRenderer scene3dRenderer;
    private ByteBuffer scratchGlyphBuf;
    long gpuGlyphs, gpuImages;

    GpuCanvas(GpuRenderBackend gpu) {
        this.gpu = gpu;
    }

    /** 資源を作る（描画器の資源の初期化の中で、ホストの文脈に入った状態で呼ぶ）。 */
    void init() {
        atlas.setMaxSize(Math.min(ATLAS_MAX_SIZE, gpu.device.caps().maxTextureSize()));
        this.atlasTex = gpu.device.createTexture(TextureDesc.r8(ATLAS_SIZE, ATLAS_SIZE));
    }

    /** フレームの頭。 */
    void beginFrame() {
        rectRunImg = null;
    }

    int atlasSize() { return atlas.size(); }

    Scene3DRenderer scene3dRenderer() { return scene3dRenderer; }

    /** 溜めてまだ吐いていない図形を捨てる（走査をやり直す: 捨てた走査の図形を、消し直した主の描画先へ描かない。M9-2H）。 */
    void abandon() {
        if (gpu.rects != null) gpu.rects.skipPending();
        rectRunImg = null;
    }

    /** 溜めた図形を今の描画先へ吐く。 */
    void drain() {
        RectStream rects = gpu.rects;
        if (rects == null || rects.pending() == 0) return;
        GpuPass pass = gpu.ensurePass();
        GpuTexture img = rectRunImg != null ? rectRunImg : gpu.dummyTex;
        rects.drain(pass, atlasTex, img, gpu.viewW, gpu.viewH);
        rectRunImg = null;
    }

    /** 書体が変わった・閉じる: アトラスとテクスチャを捨てる。 */
    void close() {
        if (scene3dRenderer != null) { scene3dRenderer.close(); scene3dRenderer = null; }
        if (atlasTex != null) { atlasTex.close(); atlasTex = null; }
        for (Object h : imageTex.clearHandles()) ((GpuTexture) h).close();
        for (GpuTexture t : externalTexCache.values()) t.close();
        externalTexCache.clear();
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
    @Override public RetainPlan planScrollLayer(GpuScrollLayer l) {
        int[] bb = l.bounds();
        return gpu.planScrollLayerBounds(l.key(), l.token(), l.pose(), bb[0], bb[1], bb[2], bb[3]);
    }
    @Override public RetainPlan planScrollLayerBounds(String key, Object token, Matrix2D pose, int x0, int y0, int x1, int y1) {
        return gpu.planScrollLayerBounds(key, token, pose, x0, y0, x1, y1);
    }
    @Override public void drawScrollLayer(GpuScrollLayer l) { gpu.drawScrollLayer(l); }
    @Override public void beginScrollLayer(GpuScrollLayer l) { gpu.beginScrollLayer(l); }
    @Override public boolean endScrollLayer(GpuScrollLayer l) { return gpu.endScrollLayer(l); }

    // ------------------------------------------------------------------ 図形

    private void beforeShape(Matrix2D pose, float x0, float y0, float x1, float y1) {
        gpu.batch.settleIdle(); // 親へ図形を足す前に、閉じた兄弟の層を重ねる（M9-1 ⑦）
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
     * 今の描く先の全面 {@code w × h}（デバイス画素）を、切り抜き {@code clips} の中だけ不透明な白で塗る（祖先の切り抜きの覆い率の層。M9-1 ①）。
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
        if (rects != null && (gpu.rectOps & 16) != 0 && rects.acceptsWithExt(pose, x0, y0, x1, y1, rx, ry, clips, opacity)) {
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
        if (atlasTex != null) atlasTex.close();
        atlasTex = gpu.device.createTexture(TextureDesc.r8(atlas.size(), atlas.size()));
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
                             int taps, float stepX, float stepY, GpuClip[] clips, float opacity) {
        if (image.width() > 8192 || image.height() > 8192) return false;
        if (!acceptsRectImage(pose, bx0, by0, bx1, by1, rx, ry, clips, opacity, 64)) return false;
        gpu.flushOverlay();
        GpuTexture tex = imageTexture(image);
        boolean flip = gpu.device.caps().bottomUpFramebuffer();
        float adjPy0 = flip ? py0 + image.height() / sy : py0;
        float adjSy = flip ? -sy : sy;
        pushRectImage(pose, tex, image.width(), image.height(), bx0, by0, bx1, by1, px0, adjPy0, sx, adjSy,
                x0, y0, x1, y1, rx, ry, taps, stepX, stepY, clips, opacity);
        return true;
    }

    @Override
    public boolean drawTexture(Matrix2D pose, long handle, int imgW, int imgH, float bx0, float by0, float bx1, float by1,
                               float px0, float py0, float sx, float sy,
                               float x0, float y0, float x1, float y1, float[] rx, float[] ry, GpuClip[] clips, float opacity) {
        if (handle <= 0 || handle > Integer.MAX_VALUE || imgW <= 0 || imgH <= 0 || imgW > 16384 || imgH > 16384) return false;
        if (!acceptsRectImage(pose, bx0, by0, bx1, by1, rx, ry, clips, opacity, 2048)) return false;
        gpu.flushOverlay();
        GpuTexture tex = wrapExternalCached(handle, imgW, imgH);
        pushRectImage(pose, tex, imgW, imgH, bx0, by0, bx1, by1, px0, py0, sx, sy, x0, y0, x1, y1, rx, ry, 1, 0f, 0f, clips, opacity);
        return true;
    }

    private GpuTexture wrapExternalCached(long handle, int w, int h) {
        GpuTexture t = externalTexCache.get(handle);
        if (t != null && t.width() == w && t.height() == h) return t;
        if (t != null) t.close();
        t = gpu.device.wrapExternal(handle, w, h);
        externalTexCache.put(handle, t);
        return t;
    }

    @Override
    public boolean drawScene3D(Matrix2D pose, Scene3DSnapshot world, int fboW, int fboH,
                               float x0, float y0, float x1, float y1,
                               float[] rx, float[] ry, GpuClip[] clips, float opacity) {
        if (world == null || fboW <= 0 || fboH <= 0 || !(x1 > x0) || !(y1 > y0)) return false;
        if (!acceptsRectImage(pose, x0, y0, x1, y1, rx, ry, clips, opacity, 2048)) return false;
        gpu.flushOverlay();
        gpu.endPass();
        if (scene3dRenderer == null) scene3dRenderer = new Scene3DRenderer(gpu.device);
        GpuTexture tex = scene3dRenderer.render(gpu.activeFrame, world, fboW, fboH);
        float w = x1 - x0, h = y1 - y0;
        boolean flip = gpu.device.caps().bottomUpFramebuffer();
        float sx = (float) fboW / w;
        float py0 = flip ? y1 : y0;
        float sy = flip ? -(float) fboH / h : (float) fboH / h;
        pushRectImage(pose, tex, fboW, fboH, x0, y0, x1, y1, x0, py0, sx, sy, x0, y0, x1, y1, rx, ry, 1, 0f, 0f, clips, opacity);
        return true;
    }

    @Override
    public Pixmap renderScene3DPixmap(Scene3DSnapshot world, int fboW, int fboH) {
        if (world == null || fboW <= 0 || fboH <= 0) return null;
        if (scene3dRenderer == null) scene3dRenderer = new Scene3DRenderer(gpu.device);
        Pixmap pm = new Pixmap(fboW, fboH);
        if (gpu.activeFrame != null) {
            gpu.endPass();
            GpuTexture tex = scene3dRenderer.render(gpu.activeFrame, world, fboW, fboH);
            scene3dRenderer.readTexturePixelsArgb(gpu.activeFrame, tex, fboW, fboH, pm.pixels());
        } else {
            gpu.host.enter();
            try {
                GpuTexture tex = scene3dRenderer.render(world, fboW, fboH);
                int[] argb = scene3dRenderer.readTexturePixelsArgb(tex, fboW, fboH);
                System.arraycopy(argb, 0, pm.pixels(), 0, Math.min(argb.length, pm.pixels().length));
            } finally {
                gpu.host.exit();
            }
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

    /** テクスチャ {@code tex} を貼る図形を積む（溜めた図形が別の画像を貼るなら先に吐く）。 */
    void pushRectImage(Matrix2D pose, GpuTexture tex, int imgW, int imgH, float bx0, float by0, float bx1, float by1,
                       float px0, float py0, float sx, float sy, float x0, float y0, float x1, float y1,
                       float[] rx, float[] ry, int taps, float stepX, float stepY, GpuClip[] clips, float opacity) {
        RectStream rects = gpu.rects;
        float m = 1f / Math.max((float) pose.meanScale(), 0.01f);
        if (rects.pending() > 0 && rectRunImg != null && rectRunImg != tex) drain();
        beforeShape(pose, bx0 - m, by0 - m, bx1 + m, by1 + m);
        rectRunImg = tex;
        rects.pushImage(pose, bx0 - m, by0 - m, bx1 + m, by1 + m, px0, py0, sx, sy, x0, y0, x1, y1, rx, ry, imgW, imgH,
                taps, stepX, stepY, clips, opacity);
        gpuImages++;
    }

    private GpuTexture imageTexture(Pixmap image) {
        ImageTextureCache.Entry e = imageTex.get(image);
        if (e != null) {
            GpuTexture tex = (GpuTexture) e.handle;
            if (e.version != image.version()) {
                gpu.flushAll();
                gpu.endPass();
                uploadArgbFull(tex, image);
                e.version = image.version();
            }
            return tex;
        }
        if (imageTex.isFull()) {
            ImageTextureCache.Entry old = imageTex.evictOldest();
            GpuTexture oldTex = (GpuTexture) old.handle;
            if (oldTex == rectRunImg) gpu.flushAll();
            oldTex.close();
        }
        gpu.endPass();
        GpuTexture tex = gpu.device.createTexture(TextureDesc.rgba8Linear(image.width(), image.height(), false));
        uploadArgbFull(tex, image);
        imageTex.putHandle(image, tex, image.version());
        return tex;
    }

    private void uploadArgbFull(GpuTexture dst, Pixmap pm) {
        int w = pm.width(), h = pm.height();
        int[] src = pm.pixels();
        int bytes = w * h * 4;
        ByteBuffer buf = gpu.ensureScratchRgba(bytes);
        IntBuffer ib = buf.asIntBuffer();
        for (int i = 0; i < src.length; i++) {
            ib.put(Integer.rotateLeft(src[i], 8));
        }
        buf.limit(bytes).position(0);
        gpu.activeFrame.upload(dst, 0, 0, w, h, buf);
    }
}
