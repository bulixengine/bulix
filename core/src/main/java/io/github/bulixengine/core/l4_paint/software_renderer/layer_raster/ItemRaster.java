package io.github.bulixengine.core.l4_paint.software_renderer.layer_raster;

import io.github.bulixengine.core.l4_paint.shape_emission.SoftShapes;

import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.shape_emission.GpuAttempt;
import io.github.bulixengine.core.l4_paint.shape_emission.ShapeGeometry;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;

import io.github.bulixengine.core.l4_paint.paint_item.item_content.WorldContent;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.CanvasContent;
import io.github.bulixengine.core.l4_paint.renderer_ports.PanelPixels;
import io.github.bulixengine.core.l1_base.scene3d.scene_graph.ViewportSnapshot;
import io.github.bulixengine.core.l4_paint.box_painting.animated_values.AnimatedValues;
import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BorderDashPattern;
import io.github.bulixengine.core.l4_paint.paint_item.PaintItem;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ShadowShape;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.TextureRef;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.RasterImage;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageCrop;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.StoredOrientation;
import io.github.bulixengine.core.l4_paint.image_resources.CropImages;
import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BorderPath;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.GradientOp;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.ImageOp;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.PixelOps;
import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.pixel_ops.Ring;
import io.github.bulixengine.core.l4_paint.software_renderer.scene3d_on_cpu.SoftwareScene3DRasterizer;
import io.github.bulixengine.core.l4_paint.software_renderer.tile_compositor.LayerComposite;
import io.github.bulixengine.core.l4_paint.scene_traversal.SceneWalker.Resolved;
import io.github.bulixengine.core.l4_paint.paint_item.HostTextFace;
import io.github.bulixengine.core.l4_paint.paint_item.TextBlock;
import io.github.bulixengine.core.l4_paint.paint_item.TextProps;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.ItemFigure;
import io.github.bulixengine.core.l4_paint.paint_item.clip_and_shape.RoundedBorderSpec;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.ShaderGradient;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.image_decoding.ExifOrientation;
import io.github.bulixengine.core.l1_base.raster.Pixmap;

/** ソフトウェア描画の、項目の種類ごとの塗り（背景・グラデーション・影・角丸と円の枠線・画像・3D の場面・部品の図形）。座標の変換・クリップ・塗りの記録は {@link SceneRasterizer} が持つ。BX-102 で {@code SceneRasterizer} から切り出した（文字は {@link TextRaster}）。 */
final class ItemRaster {

    private final SceneRasterizer backend;

    ItemRaster(SceneRasterizer backend) {
        this.backend = backend;
    }

    /**
     * 字形をホストが描く書体（{@link HostTextFace}。拡張の {@code HostFont}。BX-365F）の文書の文字を、書体が返した中身で貼る。文書の文字
     * （1 行の欄・複数行の欄の文字は除く〈欄の内側の余白とキャレットは輪郭の書体で決まる〉）で、書体の解決がその書体を返した項目だけ。
     * 貼ったら（何も描かなかったときも）true、ほかは false で普段の描き方に任せる。
     */
    boolean drawHostText(PaintItem el, float[] rx, float[] ry, Resolved res, Clip clip, float opacity) {
        if (el.type().rasterRoute() != io.github.bulixengine.core.l4_paint.paint_item.ElementType.RasterRoute.TEXT_IF_ANY) return false;
        if (el.text() == null || el.text().isEmpty() || TextProps.blockOf(el.textProps()) != TextBlock.FLOW) return false;
        if (!(backend.resources.fonts().resolve(el.fontFamily(), el.textProps() != null ? el.textProps().language() : null) instanceof HostTextFace face)) return false;
        float w = el.width(), h = el.height();
        if (!(w > 0f) || !(h > 0f) || opacity <= 0f) return true;
        float scale = (float) res.pose().meanScale();
        int pw = Math.max(1, (int) Math.ceil(w * scale)), ph = Math.max(1, (int) Math.ceil(h * scale));
        paintDrawn(el, face.drawText(el, pw, ph), rx, ry, res, clip, opacity);
        return true;
    }

    void drawScene3d(PaintItem el, float[] rx, float[] ry, Resolved res, Clip clip, float opacity) {
        if (el.content() instanceof io.github.bulixengine.core.l4_paint.paint_item.item_content.DrawnSceneContent dc) {
            drawDrawnScene(el, dc, rx, ry, res, clip, opacity);
            return;
        }
        if (!(el.content() instanceof WorldContent wc)) return; // ホストの場面はホストが描く
        ViewportSnapshot view = backend.worlds.viewport(wc.viewport()); // 描いているフレームの写し（BX-248B）
        if (view == null) {
            return;
        }
        float w = el.width(), h = el.height();
        if (!(w > 0f) || !(h > 0f)) {
            return;
        }
        float x0 = el.x(), y0 = el.y(), x1 = x0 + w, y1 = y0 + h;
        double pixelScale = Math.max(1.0, Math.max(backend.dpr, res.pose().meanScale()));
        int fboW = Math.max(1, (int) Math.ceil(w * pixelScale));
        int fboH = Math.max(1, (int) Math.ceil(h * pixelScale));

        PanelPixels panels = backend.worlds.panels(view, fboW, fboH);
        if (GpuAttempt.scene3D(backend.route.current(), res.pose(), view, panels, fboW, fboH, x0, y0, x1, y1, rx, ry, clip, opacity)) {
            return;
        }
        Pixmap gpuPm = GpuAttempt.renderScene3DPixmap(backend.route.current(), view, panels, fboW, fboH);
        // GPU の無い経路（SOFTWARE ターゲット・ヘッドレス CI）は、同じシーンモデルをソフトウェアで描く（X3-2）
        final Pixmap pm = gpuPm != null ? gpuPm : SoftwareScene3DRasterizer.render(view, panels, fboW, fboH);
        float scale = (float) res.pose().meanScale();
        float m = 1f / Math.max(scale, 0.01f);
        final float[] crx = backend.freezeRadii(rx), cry = backend.freezeRadii(ry);
        float sx = pm.width() / w, sy = pm.height() / h;
        backend.paint(res.pose(), x0 - m, y0 - m, x1 + m, y1 + m, clip, opacity, (lx, ly) -> {
            float cov = (crx == PixelOps.ZERO4 && cry == PixelOps.ZERO4) ? 1f
                    : SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, x0, y0, x1, y1, crx, cry), scale);
            if (cov <= 0f) return 0;
            float u = (lx - x0) * sx, v = (ly - y0) * sy;
            if (u < -0.5f || v < -0.5f || u > pm.width() + 0.5f || v > pm.height() + 0.5f) return 0;
            int sample = LayerComposite.bilinear(pm, u - 0.5f, v - 0.5f);
            return cov >= 1f ? sample : SoftShapes.scalePremul(sample, cov);
        }, Ring.PURE);
    }

    /**
     * 拡張の描き手が用意した中身（BX-363C）を内容の矩形へ貼る: 画素は画像と同じ経路（GPU は画素のテクスチャ・CPU は角の丸み・変形・切り抜き・
     * 不透明度を合わせて貼る）、テクスチャは GPU の受け口だけが貼る。求める画素の大きさは矩形の大きさにデバイスの拡大を掛けたもの。
     */
    private void drawDrawnScene(PaintItem el, io.github.bulixengine.core.l4_paint.paint_item.item_content.DrawnSceneContent dc, float[] rx, float[] ry, Resolved res,
                                Clip clip, float opacity) {
        float w = el.width(), h = el.height();
        if (!(w > 0f) || !(h > 0f) || opacity <= 0f) return;
        float scale = (float) res.pose().meanScale();
        int pw = Math.max(1, (int) Math.ceil(w * scale)), ph = Math.max(1, (int) Math.ceil(h * scale));
        paintDrawn(el, dc.drawer().draw(dc.element(), dc.id(), dc.attributes(), w, h, pw, ph), rx, ry, res, clip, opacity);
    }

    /** 描き手の中身 {@code drawn} を項目の矩形へ貼る（画素は画像と同じ経路、テクスチャは GPU の受け口だけ）。 */
    private void paintDrawn(PaintItem el, io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer.Drawn drawn, float[] rx, float[] ry, Resolved res,
                            Clip clip, float opacity) {
        float w = el.width(), h = el.height();
        float scale = (float) res.pose().meanScale();
        switch (drawn) {
            case null -> { }
            case io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer.Pixels p -> {
                Pixmap pm = p.pixmap();
                if (pm.width() <= 0 || pm.height() <= 0) return;
                ShapeGeometry.Image gi = ShapeGeometry.image(el, w, h, pm.width(), pm.height(), scale);
                if (gi != null) paintImage(pm, gi, Tiling.NONE, el.x(), el.y(), w, h, rx, ry, res, clip, opacity, scale);
            }
            case io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer.Texture t -> {
                TextureRef ref = new TextureRef(t.handle(), t.width(), t.height(), 0f, 0f, 1f, 1f, t.flipY());
                var sink = backend.route.current();
                if (!ref.isValid() || sink == null) return;
                if (t.fence() != 0L) sink.waitForHost(t.fence()); // ホストが描き終えるまで GPU の側で待ってから貼る（BX-365B）
                GpuAttempt.externalTexture(sink, el, ref, rx, ry, res.pose(), clip, opacity, scale);
            }
        }
    }

    /** 箱の塗りの種類。項目はどれか 1 つで、{@link #fillOf} だけが決める（影は影の形 {@code ShadowShape} を持つ項目だけ）。 */
    enum Fill { COLOR, GRADIENT, OUTER_SHADOW, HARD_SHADOW, INSET_SHADOW }

    static Fill fillOf(PaintItem el) {
        ShadowShape s = el.shadowShape();
        if (s != null) return s.inset() ? Fill.INSET_SHADOW : el.shadowBlur() > 0f ? Fill.OUTER_SHADOW : Fill.HARD_SHADOW;
        return el.shaderGradient() != null ? Fill.GRADIENT : Fill.COLOR;
    }

    void drawBackground(PaintItem el, AnimatedValues anim, float[] rx, float[] ry,
                                Resolved res, Clip clip, float opacity) {
        float x0 = el.x(), y0 = el.y(), x1 = el.x() + el.width(), y1 = el.y() + el.height();
        Fill kind = fillOf(el);
        switch (kind) {
            case COLOR -> backend.fillRoundRect(res.pose(), x0, y0, x1, y1, rx, ry, anim.bgColor(), clip, opacity);
            case GRADIENT -> backend.drawGradient(el.shaderGradient(), el.shapeShiftX(), el.shapeShiftY(), x0, y0, x1, y1, rx, ry, res, clip, opacity);
            case OUTER_SHADOW, HARD_SHADOW, INSET_SHADOW -> drawShadow(kind, el, anim, rx, ry, res, clip, opacity);
        }
    }

    /** シェーダーのグラデーション（座標を {@code (gdx, gdy)} ずらして読む）の CPU 命令を記録する（GPU に渡せなかったときだけ）。 */
    void recordGradient(ShaderGradient g, float gdx, float gdy, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                Resolved res, Clip clip, float opacity) {
        float scale = (float) res.pose().meanScale();
        float m = 1f / Math.max(scale, 0.01f);
        Matrix2D pose = res.pose();
        if (opacity <= 0f) return;
        Matrix2D inv = pose.invert();
        if (inv == null || !inv.isFinite()) return;
        int[] r = backend.paintRange(pose, x0 - m, y0 - m, x1 + m, y1 + m, clip);
        if (r == null) return;
        int[] px = backend.raster.target().pixels();
        int w = backend.raster.targetWidth();
        boolean clipped = !clip.parts().isEmpty();
        final int rx0 = r[0], rx1 = r[2], ry0 = r[1];
        GradientOp op = backend.pool.acquireGradient();
        op.px(px); op.w(w);
        op.x0(r[0]); op.y0(r[1]); op.x1(r[2]); op.y1(r[3]);
        op.pose(pose); op.inv(inv); op.clip(clip); op.clipped(clipped); op.opacity(opacity); op.gradient(g); op.gdx(gdx); op.gdy(gdy);
        op.sx0(x0); op.sy0(y0); op.sx1(x1); op.sy1(y1); op.rx(backend.freezeRadii(rx)); op.ry(backend.freezeRadii(ry)); op.scale(scale);
        op.ring(Ring.fill(x0, y0, x1, y1, op.rx(), op.ry(), scale, 1));
        float[] core = op.ring().coreBox(); // 角の丸みと縁の半画素から十分に内側なら被覆率は 1（距離の計算を省ける）
        op.coreX0(core[0]); op.coreY0(core[1]); op.coreX1(core[2]); op.coreY1(core[3]);
        op.axis(backend.fastSolid && pose.b() == 0.0 && pose.c() == 0.0);
        op.bounded(!(pose.b() == 0.0 && pose.c() == 0.0)); // 描く範囲（BX-270。PixelOps.PaintOp#bounded と同じ）
        if (op.bounded()) PixelOps.boundQuad(pose, x0 - m, y0 - m, x1 + m, y1 + m, op.bound);
        if (op.axis()) { // 局所の x は列だけ、y は行だけで決まる
            float[] lxs = op.lxs() != null && op.lxs().length >= rx1 - rx0 ? op.lxs() : new float[rx1 - rx0];
            float[] lys = op.lys() != null && op.lys().length >= r[3] - ry0 ? op.lys() : new float[r[3] - ry0];
            for (int x = rx0; x < rx1; x++) lxs[x - rx0] = (float) inv.applyX(x + 0.5, ry0 + 0.5);
            for (int y = ry0; y < r[3]; y++) lys[y - ry0] = (float) inv.applyY(rx0 + 0.5, y + 0.5);
            op.lxs(lxs); op.lys(lys);
        }
        backend.queue.submit(op, true); // 行は互いに独立（書き込む画素も別）。帯ごとに並列で塗る
    }

    /**
     * ぼかした影。要素の矩形は影が消える所までの広さで、外側の影はそこから {@code BoxDecorationPainter#SHADOW_REACH} ×
     * ぼかし半径だけ内側が影の形、箱そのものは影を抜く穴。内側の影は穴の外を塗る。濃さは形を 2 次元でガウスぼかしした値（標準偏差 = 半径 / 2。{@link SoftShapes#blurredRoundRect}）。
     * ぼかしの無い外側の影は {@link #drawHardShadow}。{@code kind} は {@link #fillOf} の影の 3 つのどれか（影の形は必ずある）。
     */
    private void drawShadow(Fill kind, PaintItem el, AnimatedValues anim, float[] rx, float[] ry,
                            Resolved res, Clip clip, float opacity) {
        int color = anim.bgColor();
        if ((color >>> 24) == 0) return;
        int pm = Pixmap.premultiply(color);
        float blur = el.shadowBlur();
        float sigma = blur / 2f;
        float scale = (float) res.pose().meanScale();
        float qx0 = el.x(), qy0 = el.y(), qx1 = el.x() + el.width(), qy1 = el.y() + el.height();
        ShadowShape shape = el.shadowShape();
        // 穴の形は命令の基準の座標なので、項目の基準のずれを足す（{@link ShadowShape#offset} と同じ式。形を作らない。BX-209F）
        float sdx = el.shapeShiftX(), sdy = el.shapeShiftY();
        final float hx0 = shape.x0() + sdx, hy0 = shape.y0() + sdy, hx1 = shape.x1() + sdx, hy1 = shape.y1() + sdy;

        if (kind == Fill.INSET_SHADOW) {
            float[] hrx = GpuAttempt.shapeRx(shape);
            float[] hry = GpuAttempt.shapeRy(shape);
            if (GpuAttempt.insetShadow(backend.route.current(), res.pose(), qx0, qy0, qx1, qy1, rx, ry, sigma, shape, sdx, sdy, color, clip, opacity)) return;
            final float[] crx = backend.freezeRadii(rx), cry = backend.freezeRadii(ry);
            backend.paint(res.pose(), qx0 - 1, qy0 - 1, qx1 + 1, qy1 + 1, clip, opacity, (lx, ly) -> {
                float inRect = SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, qx0, qy0, qx1, qy1, crx, cry), scale);
                if (inRect <= 0f) return 0;
                float a = 1f - SoftShapes.blurredRoundRect(lx, ly, hx0, hy0, hx1, hy1, hrx, hry, sigma);
                return a <= 0f ? 0 : SoftShapes.scalePremulRounded(pm, a * inRect); // 濃さは丸めて掛ける（GPU と同じ。薄い裾を切り捨てない）
            });
            return;
        }

        if (kind == Fill.HARD_SHADOW) {
            drawHardShadow(qx0, qy0, qx1, qy1, rx, ry, shape, sdx, sdy, color, pm, scale, res, clip, opacity);
            return;
        }
        ShapeGeometry.OuterShadow os = ShapeGeometry.outerShadow(qx0, qy0, qx1, qy1, blur, rx, ry);
        if (os == null) return;
        float sx0 = os.sx0(), sy0 = os.sy0(), sx1 = os.sx1(), sy1 = os.sy1();
        float[] srx = os.srx(), sry = os.sry();
        final float[] holeRx = GpuAttempt.shapeRx(shape), holeRy = GpuAttempt.shapeRy(shape);
        if (GpuAttempt.outerShadow(backend.route.current(), res.pose(), qx0, qy0, qx1, qy1, sx0, sy0, sx1, sy1, srx, sry, sigma, shape, sdx, sdy, color, clip, opacity)) return;
        // 影を抜く穴（箱そのもの）の被覆率 1 の内側は、下のシェーダーが必ず 0 を返す: 形の値の穴として飛ばす（BX-237・BX-253）
        backend.paint(res.pose(), qx0, qy0, qx1, qy1, clip, opacity, (lx, ly) -> {
            float a = SoftShapes.blurredRoundRect(lx, ly, sx0, sy0, sx1, sy1, srx, sry, sigma);
            if (a <= 0f) return 0;
            a *= 1f - SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, hx0, hy0, hx1, hy1, holeRx, holeRy), scale);
            return a <= 0f ? 0 : SoftShapes.scalePremulRounded(pm, a); // 濃さは丸めて掛ける（GPU と同じ）
        }, Ring.hole(hx0, hy0, hx1, hy1, holeRx, holeRy, scale));
    }

    /**
     * ぼかしの無い外側の影: 影の形 {@code q}（角丸 {@code rx, ry}）から穴（箱そのもの）を抜いた輪。辺は被覆率で滑らかにする（GPU も同じ。σ = 0）。
     * 描くときの単位（docs/COVERAGE.html §2）: 形の値（{@link Ring#ring}）の区間。穴の被覆率 1 の内側は飛ばし、影の形の被覆率 1 の内側のうち
     * 穴の縁が届かない所は行ごとに埋め、残り（影の縁と穴の縁）だけを画素ごとに評価する。
     */
    private void drawHardShadow(float qx0, float qy0, float qx1, float qy1, float[] rx, float[] ry, ShadowShape shape, float sdx, float sdy,
                                int color, int pm, float scale, Resolved res, Clip clip, float opacity) {
        float m = 1f / Math.max(scale, 0.01f);
        float hx0 = shape.x0() + sdx, hy0 = shape.y0() + sdy, hx1 = shape.x1() + sdx, hy1 = shape.y1() + sdy;
        float[] hrx = GpuAttempt.shapeRx(shape), hry = GpuAttempt.shapeRy(shape);
        if (GpuAttempt.outerShadow(backend.route.current(), res.pose(), qx0 - m, qy0 - m, qx1 + m, qy1 + m, qx0, qy0, qx1, qy1, rx, ry, 0f,
                shape, sdx, sdy, color, clip, opacity)) return;
        final float[] crx = backend.freezeRadii(rx), cry = backend.freezeRadii(ry);
        backend.paint(res.pose(), qx0 - m, qy0 - m, qx1 + m, qy1 + m, clip, opacity, (lx, ly) -> {
            float a = SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, qx0, qy0, qx1, qy1, crx, cry), scale);
            if (a <= 0f) return 0;
            a *= 1f - SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, hx0, hy0, hx1, hy1, hrx, hry), scale);
            return a <= 0f ? 0 : SoftShapes.scalePremul(pm, a);
        }, Ring.ring(qx0, qy0, qx1, qy1, crx, cry, hx0, hy0, hx1, hy1, hrx, hry, scale, pm));
    }

    void drawRoundedBorder(PaintItem el, RoundedBorderSpec spec, float[] rx, float[] ry,
                                   Resolved res, Clip clip, float opacity) {
        ShapeGeometry.Border g = ShapeGeometry.border(el.x(), el.y(), el.width(), el.height(), spec, rx, ry);
        float x0 = g.x0(), y0 = g.y0(), x1 = g.x1(), y1 = g.y1();
        float ix0 = g.ix0(), iy0 = g.iy0(), ix1 = g.ix1(), iy1 = g.iy1();
        boolean innerEmpty = g.innerEmpty();
        float[] irx = g.irx(), iry = g.iry(), widths = g.widths(), pcx = g.pcx(), pcy = g.pcy();
        int[] colors = g.colors();
        float wt = widths[0], wr = widths[1], wb = widths[2], wl = widths[3];
        float bx = g.bx(), by = g.by(), cxm = g.cxm(), cym = g.cym();
        BorderDashPattern pattern = g.dash();
        final BorderDashPattern dash = pattern;
        if (dash != null || spec.dashKind() == BorderPath.SOLID) {
            boolean taken = dash == null
                    ? GpuAttempt.roundBorder(backend.route.current(), res.pose(), x0, y0, x1, y1, rx, ry, ix0, iy0, ix1, iy1, irx, iry, innerEmpty,
                            spec, widths, clip, opacity)
                    : GpuAttempt.dashedBorder(backend.route.current(), res.pose(), x0, y0, x1, y1, rx, ry, ix0, iy0, ix1, iy1, irx, iry, innerEmpty,
                            spec, widths, bx, by, cxm, cym, pcx, pcy, dash, wt, clip, opacity);
            if (taken) return;
        }
        final float fbx = bx, fby = by;
        final float thickness = wt;

        float scale = (float) res.pose().meanScale();
        float m = 1f / Math.max(scale, 0.01f);
        final float[] crx = backend.freezeRadii(rx), cry = backend.freezeRadii(ry);
        backend.paint(res.pose(), x0 - m, y0 - m, x1 + m, y1 + m, clip, opacity, (lx, ly) -> {
            float outer = SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, x0, y0, x1, y1, crx, cry), scale);
            if (outer <= 0f) return 0;
            float inner = innerEmpty ? 0f
                    : SoftShapes.coverage(SoftShapes.sdRoundRect(lx, ly, ix0, iy0, ix1, iy1, irx, iry), scale);
            float cov = outer * (1f - inner);
            if (cov <= 0f) return 0;
            // 辺の色: 外側の角と内側の角を結ぶ線（継ぎ目）で辺を分ける（辺からの距離 / 太さが小さい辺）。継ぎ目の両側 0.5 画素は
            // 次に近い辺の色と、継ぎ目からの距離で混ぜる（継ぎ目の上の画素で辺の選び方が丸めに左右されない。GPU と同じ式）
            int side = -1, next = -1;
            float best = Float.MAX_VALUE, second = Float.MAX_VALUE;
            for (int s = 0; s < 4; s++) {
                if (widths[s] <= 0f) continue;
                float v = (s == 0 ? ly - y0 : s == 1 ? x1 - lx : s == 2 ? y1 - ly : lx - x0) / widths[s];
                if (v < best) { second = best; next = side; best = v; side = s; } else if (v < second) { second = v; next = s; }
            }
            if (side < 0) return 0;
            int c = next < 0 ? colors[side] : SoftShapes.joinPremul(colors[side], colors[next],
                    (second - best) / SoftShapes.joinGradient(side, next, widths[side], widths[next]), scale);
            if (dash != null) {
                float s = BorderPath.param(lx - cxm, ly - cym, fbx, fby, pcx, pcy);
                float phase = s - dash.period() * (float) Math.floor(s / dash.period());
                float along = Math.abs(phase - dash.period() / 2f);
                float on;
                if (dash.round()) {
                    float perp = Math.abs(SoftShapes.sdRoundRect(lx, ly, x0, y0, x1, y1, crx, cry) + thickness / 2f);
                    on = Math.clamp(dash.dash() / 2f - (float) Math.hypot(along, perp) + 0.5f, 0f, 1f);
                } else {
                    on = Math.clamp(dash.dash() / 2f - along + 0.5f, 0f, 1f);
                }
                cov *= on;
                if (cov <= 0f) return 0;
            }
            return SoftShapes.scalePremul(c, cov);
        }, Ring.border(x0, y0, x1, y1, crx, cry, innerEmpty, ix0, iy0, ix1, iy1, irx, iry, widths, dash == null ? colors : null, scale));
    }

    /** 円の枠線（円の外半径 = 短い辺の半分、4 方向で色が違ってよい）。描いたら true。 */
    boolean drawCircleBorder(PaintItem el, AnimatedValues anim, Resolved res, Clip clip, float opacity) {
        ShapeGeometry.Circle c = ShapeGeometry.circle(el, anim);
        if (c == null) return false;
        int[] colors = c.premul();
        float cx = c.cx(), cy = c.cy(), outerR = c.outerR(), innerR = c.innerR();
        if (GpuAttempt.circleBorder(backend.route.current(), res.pose(), cx, cy, outerR, innerR, c.bx0(), c.by0(), c.bx1(), c.by1(),
                c.straight(), clip, opacity)) return true;
        float scale = (float) res.pose().meanScale();
        backend.paint(res.pose(), c.bx0(), c.by0(), c.bx1(), c.by1(), clip, opacity, (lx, ly) -> {
            float dx = lx - cx, dy = ly - cy;
            float dist = (float) Math.hypot(dx, dy);
            float cov = SoftShapes.coverage(dist - outerR, scale) * (innerR > 0f ? 1f - SoftShapes.coverage(dist - innerR, scale) : 1f);
            if (cov <= 0f) return 0;
            // 辺の色は対角線で分け、対角線の両側 0.5 画素は隣の辺の色と対角線からの距離で混ぜる（GPU と同じ式）
            float ay = Math.abs(dy), ax = Math.abs(dx);
            int side = ay >= ax ? (dy < 0 ? 0 : 2) : (dx > 0 ? 1 : 3), other = ay >= ax ? (dx > 0 ? 1 : 3) : (dy < 0 ? 0 : 2);
            return SoftShapes.scalePremul(SoftShapes.joinPremul(colors[side], colors[other], Math.abs(ay - ax) * 0.70710678f, scale), cov);
        });
        return true;
    }

    /**
     * 画像の項目の画素（BX-323B ②）。エンジンが描いた画素（{@link RasterImage}）はそのまま、切り出し（{@link ImageCrop}）は URL の画像を読み手から
     * 引いて切り出し、ほかは読み手（ホストの差し替えを含む）に項目ごと渡す。項目の文字を形として区切り直さない。URL の画像はファイルの向き
     * （EXIF）に直して描き、{@link StoredOrientation}（{@code image-orientation: none}）の項目と {@link ImageCrop#stored} の切り出しだけ保存の
     * 向きのまま（CSS Images 3 §5.4）。
     */
    private ImageProvider.Image image(PaintItem el, int boxW, int boxH) {
        String src = el.text();
        return switch (el.content()) {
            case RasterImage r -> new ImageProvider.Image(r.entry().pixmap(), r.cssWidth(), r.cssHeight());
            // <canvas>: 箱の組み立てが写した画素（BX-366B。描いていなければ描かない。ホストの読み手には渡さない）
            case CanvasContent c -> c.pixels() == null ? null : new ImageProvider.Image(c.pixels().pixmap(), c.width(), c.height());
            case ImageCrop c -> {
                if (src == null || src.isEmpty()) yield null;
                ImageProvider.Image whole = backend.resources.images().load(src, boxW, boxH);
                yield CropImages.crop(c, c.stored() ? whole : upright(whole));
            }
            case StoredOrientation s -> src == null || src.isEmpty() ? null : backend.resources.images().load(el, boxW, boxH);
            case null, default -> src == null || src.isEmpty() ? null : upright(backend.resources.images().load(el, boxW, boxH));
        };
    }

    /**
     * ファイルの向き（EXIF）を持つ画像を、向きを直した画素にする（{@code image-orientation: from-image}。CSS Images 3 §5.4）。固有の大きさも
     * 5〜8 の向きでは幅と高さを入れ替える。向きを持たない・null ならそのまま。直した画素は元の画素が持つ（{@link ExifOrientation#upright}）。
     */
    private static ImageProvider.Image upright(ImageProvider.Image src) {
        if (src == null || src.orientation() == ExifOrientation.NORMAL) return src;
        boolean swap = ExifOrientation.swapsAxes(src.orientation());
        return new ImageProvider.Image(ExifOrientation.upright(src.pixmap(), src.orientation()), swap ? src.cssH() : src.cssW(),
                swap ? src.cssW() : src.cssH());
    }

    void drawImage(PaintItem el, float[] rx, float[] ry, Resolved res, Clip clip, float opacity) {
        float x0 = el.x(), y0 = el.y(), w = el.width(), h = el.height();
        float scale = (float) res.pose().meanScale();
        // 格子は命令の基準の座標（グラデーション・影の形と同じ）。項目の原点の座標へ直す（PaintItem#shapeShiftX）
        Tiling tiling = el.imageTiling();
        if (tiling != null) tiling = tiling.shift(el.shapeShiftX(), el.shapeShiftY());
        ImageProvider.Image img = tiling != null ? image(el, (int) Math.ceil(tiling.w() * scale), (int) Math.ceil(tiling.h() * scale))
                : image(el, (int) Math.ceil(w * scale), (int) Math.ceil(h * scale));
        if (img == null || img.pixmap().width() <= 0 || img.pixmap().height() <= 0) return;
        Pixmap pm = img.pixmap();
        if (tiling != null) {
            // 敷き詰め（背景・マスクの層と枠画像の辺。BX-323B ②）: 最初のタイルに画像を貼り、画素の位置を最初のタイルへ畳む（Tiling）
            ShapeGeometry.Image gi = ShapeGeometry.tiled(x0, y0, w, h, tiling, pm.width(), pm.height(), scale, el.pixelated());
            if (gi != null) paintImage(pm, gi, tiling, x0, y0, w, h, rx, ry, res, clip, opacity, scale);
            return;
        }
        float iw = img.cssW() > 0 ? img.cssW() : pm.width(), ih = img.cssH() > 0 ? img.cssH() : pm.height();
        ShapeGeometry.Image gi = ShapeGeometry.image(el, iw, ih, pm.width(), pm.height(), scale);
        if (gi == null) return;
        paintImage(pm, gi, Tiling.NONE, x0, y0, w, h, rx, ry, res, clip, opacity, scale);
    }

    /**
     * 画素 {@code pm} を置き方 {@code gi} で、箱 {@code (x0, y0, w, h)}（角の丸み {@code rx}・{@code ry}）の中へ貼る。{@code tiling} が敷き詰めなら
     * 画素の位置を最初のタイル（{@code gi} の置き方）へ畳む。
     */
    private void paintImage(Pixmap pm, ShapeGeometry.Image gi, Tiling tiling, float x0, float y0, float w, float h, float[] rx, float[] ry,
                            Resolved res, Clip clip, float opacity, float scale) {
        float px0 = gi.px0(), py0 = gi.py0(), sx = gi.sx(), sy = gi.sy();
        int taps = gi.taps();
        if (GpuAttempt.image(backend.route.current(), res.pose(), pm, gi, tiling, x0, y0, w, h, rx, ry, scale, clip, opacity)) return;
        Matrix2D pose = res.pose();
        float bx0 = gi.bx0(), by0 = gi.by0(), bx1 = gi.bx1(), by1 = gi.by1();
        if (opacity <= 0f || !(bx1 > bx0) || !(by1 > by0)) return;
        Matrix2D inv = pose.invert();
        if (inv == null || !inv.isFinite()) return;
        int[] r = backend.paintRange(pose, bx0, by0, bx1, by1, clip);
        if (r == null) return;
        ImageOp op = backend.pool.acquireImage();
        op.px(backend.raster.target().pixels());
        op.w(backend.raster.targetWidth());
        op.x0(r[0]); op.y0(r[1]); op.x1(r[2]); op.y1(r[3]);
        op.src(pm.pixels()); op.sw(pm.width()); op.sh(pm.height());
        op.px0(px0); op.py0(py0); op.sx(sx); op.sy(sy);
        op.nearest(taps == ShapeGeometry.Image.NEAREST);
        op.taps(Math.max(1, taps)); op.stepX(sx / scale); op.stepY(sy / scale);
        op.tiling(tiling);
        op.ex0(x0); op.ey0(y0); op.ex1(x0 + w); op.ey1(y0 + h); op.scale(scale);
        op.rx(backend.freezeRadii(rx)); op.ry(backend.freezeRadii(ry));
        float[] core = Ring.fill(x0, y0, x0 + w, y0 + h, rx, ry, scale, 0).coreBox();
        op.cx0(core[0]); op.cy0(core[1]); op.cx1(core[2]); op.cy1(core[3]);
        op.inv(inv); op.clip(clip); op.clipped(!clip.parts().isEmpty()); op.opacity(opacity);
        op.fast(backend.fastSolid);
        op.axis(pose.b() == 0.0 && pose.c() == 0.0);
        op.bounded(!op.axis()); // 描く範囲（BX-270。PixelOps.PaintOp#bounded と同じ）
        if (op.bounded()) PixelOps.boundQuad(pose, bx0, by0, bx1, by1, op.bound);
        backend.queue.submit(op, true); // 画素は互いに独立で、元の画像は読むだけ。帯ごとに並列で貼る
    }

    /**
     * 部品の図形（{@link ItemFigure}。項目の箱に相対の角丸の矩形と線分）を、丸めた項目の箱に対して解いて塗る（BX-323C ②）。部品の種類は読まない。
     * 色は図形ごとの出所（固定の色か項目の今の色）で、角の丸み {@link ItemFigure#ITEM} は項目の箱に収めた角の丸み {@code rx}・{@code ry}。
     */
    void drawFigure(PaintItem el, AnimatedValues anim, float[] rx, float[] ry, Resolved res, Clip clip, float opacity) {
        ItemFigure f = el.figure();
        float x = el.x(), y = el.y(), w = el.width(), h = el.height();
        Matrix2D pose = res.pose();
        int itemColor = anim.color();
        for (int i = 0; i < f.size(); i++) {
            int argb = f.color(i, itemColor);
            float x0 = x + f.len(i, 0, w, h), y0 = y + f.len(i, 1, w, h), x1 = x + f.len(i, 2, w, h), y1 = y + f.len(i, 3, w, h);
            if (f.kind(i) == ItemFigure.LINE) {
                drawSegment(pose, x0, y0, x1, y1, f.len(i, 4, w, h), argb, clip, opacity);
                continue;
            }
            float[] ax = backend.scratchRadA, ay = backend.scratchRadB;
            int corners = f.corners(i);
            switch (f.rounding(i)) {
                case ItemFigure.PILL -> {
                    float r = Math.min(f.len(i, 4, w, h), Math.min(x1 - x0, y1 - y0) / 2f);
                    for (int c = 0; c < 4; c++) ax[c] = ay[c] = (corners & (1 << c)) != 0 ? Math.max(0f, r) : 0f;
                }
                case ItemFigure.ITEM -> {
                    for (int c = 0; c < 4; c++) {
                        boolean on = (corners & (1 << c)) != 0;
                        ax[c] = on ? rx[c] : 0f;
                        ay[c] = on ? ry[c] : 0f;
                    }
                }
                default -> {
                    ax = PixelOps.ZERO4;
                    ay = PixelOps.ZERO4;
                }
            }
            backend.fillRoundRect(pose, x0, y0, x1, y1, ax, ay, argb, clip, opacity);
        }
    }

    /** 太さ {@code width} の線分（両端は丸）。 */
    private void drawSegment(Matrix2D pose, float x0, float y0, float x1, float y1, float width, int argb, Clip clip, float opacity) {
        float half = width / 2f;
        float[] segRad = backend.fill4(backend.scratchRadA, half);
        float dx = x1 - x0, dy = y1 - y0;
        double len = Math.hypot(dx, dy);
        if (len <= 1e-4) {
            backend.fillRoundRect(pose, x0 - half, y0 - half, x0 + half, y0 + half, segRad, segRad, argb, clip, opacity);
            return;
        }
        double c = dx / len, s = dy / len;
        Matrix2D segPose = new Matrix2D(
                pose.a() * c + pose.c() * s,
                pose.b() * c + pose.d() * s,
                pose.c() * c - pose.a() * s,
                pose.d() * c - pose.b() * s,
                pose.a() * x0 + pose.c() * y0 + pose.e(),
                pose.b() * x0 + pose.d() * y0 + pose.f());
        backend.fillRoundRect(segPose, -half, -half, (float) len + half, half, segRad, segRad, argb, clip, opacity);
    }
}
