package io.github.bulixengine.core.l4_paint.shape_emission;

import io.github.bulixengine.core.l4_paint.software_renderer.layer_raster.OverPainter;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.shape_emission.Clip;
import io.github.bulixengine.core.l4_paint.shape_emission.ClipPart;
import io.github.bulixengine.core.l4_paint.shape_emission.GpuAttempt;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l4_paint.renderer_ports.GpuClip;
import io.github.bulixengine.core.l4_paint.renderer_ports.GpuSink;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.test_support.page_samples.TestItems;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.Collections;
import java.util.List;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

/** Phase A-2 第5弾: 画像・外部テクスチャの GPU 試行を {@link GpuAttempt} へ分けた後の挙動。 */
class ImageAttemptTest {

    private static final class ImageSink implements GpuSink {
        final boolean accept;
        int images, textures;
        Pixmap image;
        float bx0, by0, bx1, by1, px0, py0, sx, sy;
        int taps;
        long handle;
        int texW, texH;
        float tPx0, tPy0, tSx, tSy;

        ImageSink(boolean accept) { this.accept = accept; }

        @Override
        public boolean fillRoundRect(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                     int argb, GpuClip[] clips, float opacity) { return false; }

        @Override
        public boolean strokeRoundBorder(Matrix2D pose, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                         float ix0, float iy0, float ix1, float iy1, float[] irx, float[] iry, boolean innerEmpty,
                                         int[] colors, float[] widths, GpuClip[] clips, float opacity) { return false; }

        @Override
        public boolean drawImage(Matrix2D pose, Pixmap img, float bx0, float by0, float bx1, float by1, float px0, float py0,
                                 float sx, float sy, float x0, float y0, float x1, float y1, float[] rx, float[] ry,
                                 int taps, float stepX, float stepY, io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling tiling,
                                 GpuClip[] clips, float opacity) {
            images++; image = img; this.bx0 = bx0; this.by0 = by0; this.bx1 = bx1; this.by1 = by1;
            this.px0 = px0; this.py0 = py0; this.sx = sx; this.sy = sy; this.taps = taps;
            return accept;
        }

        @Override
        public boolean drawTexture(Matrix2D pose, long handle, int imgW, int imgH, float bx0, float by0, float bx1, float by1,
                                   float px0, float py0, float sx, float sy, float x0, float y0, float x1, float y1,
                                   float[] rx, float[] ry, GpuClip[] clips, float opacity) {
            textures++; this.handle = handle; texW = imgW; texH = imgH; tPx0 = px0; tPy0 = py0; tSx = sx; tSy = sy;
            return accept;
        }
    }

    private static final float[] Z = new float[4];
    private static final Clip OPEN = new Clip(List.of(), 0, 0, 10, 10, 0, 0, 10, 10);

    private static Clip manyClips() {
        ClipPart p = new ClipPart(Matrix2D.IDENTITY, 1f, 0, 0, 10, 10, Z, Z, 0, 0, 10, 10, 0, 0, 10, 10, 0, 0, 10, 10);
        return new Clip(Collections.nCopies(GpuSink.MAX_CLIPS + 1, p), 0, 0, 10, 10, 0, 0, 10, 10);
    }

    @Test
    void imageRangeIsTheBoxGrownByOnePixelClippedToThePlacedImage() {
        ImageSink s = new ImageSink(true);
        Pixmap pm = new Pixmap(4, 4);
        // 箱 (10,10) 40x30、画像は箱の中央 20x20（px0=20, py0=15）。拡大率 1 → 余白 1
        assertTrue(GpuAttempt.image(s, Matrix2D.IDENTITY, pm, 10, 10, 40, 30, 20, 15, 20, 20, 0.2f, 0.2f, Z, Z, 1, 1f, OPEN, 1f));
        assertSame(pm, s.image);
        assertEquals(20f, s.bx0);
        assertEquals(15f, s.by0);
        assertEquals(40f, s.bx1);
        assertEquals(35f, s.by1);
        assertEquals(1, s.taps);
        // 画像が箱より大きいときは箱 + 余白で切れる
        assertTrue(GpuAttempt.image(s, Matrix2D.IDENTITY, pm, 10, 10, 40, 30, 0, 0, 100, 100, 0.2f, 0.2f, Z, Z, 1, 2f, OPEN, 1f));
        assertEquals(10f - 0.5f, s.bx0);
        assertEquals(10f + 40 + 0.5f, s.bx1);
    }

    @Test
    void noSinkRefusalOrTooManyClipsMeansFalse() {
        Pixmap pm = new Pixmap(2, 2);
        assertFalse(GpuAttempt.image(null, Matrix2D.IDENTITY, pm, 0, 0, 5, 5, 0, 0, 5, 5, 1, 1, Z, Z, 1, 1f, OPEN, 1f));
        ImageSink no = new ImageSink(false);
        assertFalse(GpuAttempt.image(no, Matrix2D.IDENTITY, pm, 0, 0, 5, 5, 0, 0, 5, 5, 1, 1, Z, Z, 1, 1f, OPEN, 1f));
        assertEquals(1, no.images);
        ImageSink yes = new ImageSink(true);
        assertFalse(GpuAttempt.image(yes, Matrix2D.IDENTITY, pm, 0, 0, 5, 5, 0, 0, 5, 5, 1, 1, Z, Z, 1, 1f, manyClips(), 1f));
        assertEquals(0, yes.images);
    }

    private static String pngDataUri(int w, int h, int argb) throws Exception {
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) img.setRGB(x, y, argb);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(img, "png", out);
        return "data:image/png;base64," + Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static String html(String src) {
        return "<html><body style=\"margin:0\"><img style=\"width:40px;height:30px\" src=\"" + src + "\"></body></html>";
    }

    private static int[] cpu(String html, GpuSink sink) {
        io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items = TestItems.sceneFrame(html, 60, 40);
        try (OverPainter b = new OverPainter(60, 40, 1f)) {
            if (sink == null) b.render(items.at(0)); else b.paintOver(items.at(0), sink);
            return b.pixmap().pixels().clone();
        }
    }

    @Test
    void decodedImageReachesTheGpuAndRefusalFallsBackToIdenticalPixels() throws Exception {
        String uri = pngDataUri(4, 4, 0xFF336699);
        ImageSink acc = new ImageSink(true);
        io.github.bulixengine.core.l4_paint.scene_traversal.frame_snapshot.RenderFrame items = TestItems.sceneFrame(html(uri), 60, 40);
        try (OverPainter b = new OverPainter(60, 40, 1f)) {
            b.paintOver(items.at(0), acc);
            assertNull(b.dirtyBounds(), "GPU が受け取った画像は CPU が塗らない");
        }
        assertEquals(1, acc.images);
        assertEquals(4, acc.image.width());
        assertEquals(4f / 40f, acc.sx, 1e-5f, "局所 1 単位あたりの画像の画素数");
        ImageSink no = new ImageSink(false);
        int[] with = cpu(html(uri), no);
        assertEquals(1, no.images);
        assertArrayEquals(cpu(html(uri), null), with);
    }

    /** 字形をホストが描く書体（{@code tex}）: 文字の片ごとに {@code t} を返す。 */
    private static final class TextureFace extends io.github.bulixengine.core.l1_base.text.text_types.BitmapFontFace
            implements io.github.bulixengine.core.l4_paint.paint_item.HostTextFace {
        final io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer.Texture t;

        TextureFace(io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer.Texture t) {
            this.t = t;
        }

        @Override protected float naturalAdvance(String text, boolean bold) { return 5f * text.length(); }

        @Override
        public io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer.Drawn drawText(io.github.bulixengine.core.l4_paint.paint_item.PaintItem item, int pw, int ph) {
            return t;
        }
    }

    /** 書体 {@code tex} の文字の片に {@code t} を貼る描画器（BX-365F。以前は内部の {@code HostTextures} の口が項目ごとに参照を返した）。 */
    private static OverPainter hosted(io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer.Texture t) {
        TextureFace face = new TextureFace(t);
        io.github.bulixengine.core.l1_base.text.text_types.FontResolver fonts = family -> family != null && family.contains("tex") ? face
                : io.github.bulixengine.core.l1_base.text.text_types.FontResolver.FALLBACK.resolve(family);
        return new OverPainter(60, 40, 1f, new io.github.bulixengine.core.l4_paint.image_resources.PaintResources().fonts(fonts));
    }

    private static final String TEXT = "<html><body style='margin:0'><span style='font:20px tex'>abcd</span></body></html>";

    @Test
    void aHostTextTextureIsDrawnAndBottomUpFlips() {
        ImageSink s = new ImageSink(true);
        try (OverPainter b = hosted(new io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer.Texture(7, 16, 16, 0L, false))) {
            b.paintOver(TestItems.sceneFrame(TEXT, 60, 40).at(0), s);
        }
        assertEquals(1, s.textures);
        assertEquals(0, s.images, "受け取られた外部テクスチャは画像として読み込まない");
        assertEquals(7L, s.handle);
        assertEquals(16, s.texW);
        assertTrue(s.tSy > 0f);
        ImageSink f = new ImageSink(true);
        try (OverPainter b = hosted(new io.github.bulixengine.core.l4_paint.paint_item.item_content.SceneDrawer.Texture(7, 16, 16, 0L, true))) {
            b.paintOver(TestItems.sceneFrame(TEXT, 60, 40).at(0), f);
        }
        assertTrue(f.tSy < 0f, "行が下から上へ並ぶテクスチャ（bottomUp）は sy が負");
        assertEquals(16f / f.tSy * -1f, f.tPy0 - 0f, 1e-3f, "反転では上端を行 height から数える");
    }
}
