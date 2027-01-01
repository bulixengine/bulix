package io.github.bulixengine.core.l4_paint.box_painting.border_and_background;

import static io.github.bulixengine.test_support.page_samples.TestBoxes.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerBoxes;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerPositions;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerRepeats;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerSizes;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.MaskModes;
import io.github.bulixengine.core.l2_document.css.computed_style.VisualStyle;
import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations.Rect;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * BX-323B ①: 背景・マスクの層の値（{@code *-position}・{@code *-size}・{@code *-repeat}・{@code *-origin}・{@code *-clip}・{@code mask-mode}・
 * {@code border-image-source}）は、宣言を読むときに 1 回だけ型にし、描画は層の番号で引くだけ。以前は描画が層を組むたびに算出値を空白で
 * 区切り直し（括弧を見ないので {@code calc(100% - 10px)} が 3 語に割れて中央になった）、箱の名前を大文字・小文字を区別して比べ
 * （{@code Content-Box} は枠の箱）、位置と敷き方の読みをプロセスに 1 つの表に覚えていた。
 */
class TypedBackgroundLayersTest {
    private static final Rect AREA = new Rect(0, 0, 100, 60);

    @Test
    void calcPositionsAndSizesAreReadAsOneValue() {
        BoxDecorations.BackgroundLayer l = layer("background:linear-gradient(red, blue) no-repeat;"
                + "background-position:calc(100% - 10px) calc(50% + 5px);background-size:calc(10% + 10px) 10px");
        assertEquals(List.of(new Rect(70, 30, 20, 10)), tiles(l), "x = (100 − 20) − 10、y = (60 − 10) / 2 + 5");
        LayerPositions.Position p = LayerPositions.at(LayerPositions.parse("left calc(5px + 10%) bottom"), 0);
        assertEquals(15f, p.x().resolve(100), 1e-4f);
        assertEquals(100f, p.y().resolve(100), 1e-4f);
    }

    @Test
    void positionSyntaxesResolveFromTheirEdges() {
        float[][] expect = {
                {50, 0}, {0, 50}, {100, 50}, {50, 100}, {25, 10}, {80, 90}, {50, 0}, {0, 50}, {10, 50},
        };
        String[] values = {"top", "left", "right", "bottom", "25% 10px", "right 20px bottom 10%", "center top", "center left", "left 10px center"};
        for (int i = 0; i < values.length; i++) {
            LayerPositions.Position p = LayerPositions.at(LayerPositions.parse(values[i]), 0);
            assertEquals(expect[i][0], p.x().resolve(100), 1e-4f, values[i] + " の横");
            assertEquals(expect[i][1], p.y().resolve(100), 1e-4f, values[i] + " の縦");
        }
        LayerPositions two = LayerPositions.parse("left 40px top, 50%");
        assertEquals(2, two.size());
        assertEquals(40f, LayerPositions.at(two, 2).x().resolve(100), 1e-4f, "短いリストは繰り返す");
        assertSame(LayerPositions.ORIGIN, LayerPositions.at(null, 3), "宣言の無い箱は 0% 0%");
    }

    @Test
    void keywordsIgnoreCase() {
        String lower = "background:linear-gradient(red, blue);background-position:right 5px bottom;background-size:20px 10px;"
                + "background-repeat:repeat-x;background-origin:content-box;background-clip:padding-box;padding:4px;border:3px solid";
        String upper = lower.replace("right 5px bottom", "RIGHT 5PX Bottom").replace("repeat-x", "REPEAT-X")
                .replace("content-box", "Content-Box").replace("padding-box", "PADDING-BOX");
        BoxDecorations.BackgroundLayer a = layer(lower), b = layer(upper);
        assertEquals(LayerBoxes.Box.CONTENT_BOX, b.origin(), "Content-Box は内容の箱（以前は枠の箱として並べた）");
        assertEquals(LayerBoxes.Box.PADDING_BOX, b.clip());
        assertEquals(a.repeat(), b.repeat());
        assertEquals(new LayerRepeats.Repeat(LayerRepeats.Style.REPEAT, LayerRepeats.Style.NO_REPEAT), b.repeat());
        assertEquals(tiles(a), tiles(b));
        assertEquals(LayerSizes.Fit.COVER, LayerSizes.at(LayerSizes.parse("COVER"), 0).fit());
        assertTrue(LayerSizes.at(LayerSizes.parse("Auto AUTO"), 0).auto());
    }

    @Test
    void imagesAreReadOnceAndChosenByDensity() {
        ImageLayers l = ImageLayers.parse("image-set(url(a.png) 1x, \"b.png\" 2x), URL(\"c.png\"), url(d.png), linear-gradient(red, blue), none");
        assertEquals(new ImageChoice("a.png", 1.0), l.image(0, 1.0));
        assertEquals(new ImageChoice("b.png", 2.0), l.image(0, 2.0), "密度は描くときに選ぶ（候補は 1 回だけ読む）");
        assertEquals("c.png", l.image(1, 1.0).url(), "引用符と関数名の大文字に依らない");
        assertEquals("d.png", l.image(2, 1.0).url());
        assertNull(l.image(3, 1.0));
        assertNotNull(l.gradientOf(3, 1.0));
        assertNull(l.image(4, 1.0));
        assertNull(l.gradientOf(4, 1.0));

        TestBoxes.Box box = find(TestBoxes.layout("<div id=b style='border:10px solid;border-image-source:URL(\"frame.png\")'></div>", 200, 100), "b");
        assertEquals("frame.png", BorderImage.sourceUrl(box.style()));
        assertEquals(ImageLayers.Kind.URL, box.style().typed().visual.borderImageSource.kind(0));
    }

    @Test
    void clipTextAndMaskModeAreTyped() {
        TestBoxes.Box root = TestBoxes.layout("<div id=t style='background-image:none, none;background-clip:border-box, TEXT'></div>"
                + "<div id=m style='mask-image:linear-gradient(red, blue);mask-mode:LUMINANCE, alpha;mask-clip:content-box'></div>"
                + "<div id=n></div>", 200, 100);
        ComputedStyle t = find(root, "t").style(), m = find(root, "m").style(), n = find(root, "n").style();
        assertTrue(find(root, "t").layer.clipsBackgroundToText());
        assertFalse(find(root, "n").layer.clipsBackgroundToText());
        assertEquals(LayerBoxes.Box.TEXT, BoxDecorations.colorClip(t), "背景色は最後の層の箱");
        assertEquals(LayerBoxes.Box.BORDER_BOX, BoxDecorations.colorClip(n));
        VisualStyle v = m.typed().visual;
        assertTrue(MaskModes.luminance(v.maskMode));
        assertFalse(MaskModes.luminance(MaskModes.parse("alpha, luminance")), "読むのは先頭の層");
        assertEquals(LayerBoxes.Box.CONTENT_BOX, BoxDecorations.maskLayersView(m, 1.0).getFirst().clip());
        assertEquals("LUMINANCE, alpha", m.get("mask-mode"), "算出値の書き方は宣言のまま");
    }

    /** 大文字・小文字と式の書き方だけが違う文書は同じ画素に描く（以前は Content-Box・calc() の層がずれた）。 */
    @Test
    void equivalentSpellingsPaintTheSamePixels() {
        String doc = "<style>html,body{margin:0;background:#fff}div{position:absolute;width:80px;height:50px;padding:5px;border:4px solid #000}</style>"
                + "<div style='left:5px;top:5px;background:linear-gradient(red, blue) no-repeat;background-size:30px 20px;"
                + "background-position:right 6px bottom;background-origin:content-box'></div>"
                + "<div style='left:105px;top:5px;background:repeating-linear-gradient(90deg, red 0 5px, #0a0 5px 10px) repeat-y;"
                + "background-size:20px 20px;background-position:50px 0;background-clip:padding-box'></div>";
        String spelled = doc.replace("right 6px bottom", "RIGHT 6PX BOTTOM").replace("content-box", "Content-Box")
                .replace("50px 0", "calc(100% - 20px) 0").replace("padding-box", "Padding-Box").replace("repeat-y", "REPEAT-Y");
        assertNotEquals(doc, spelled);
        int[] a = render(doc), b = render(spelled);
        int inked = 0;
        for (int i = 0; i < a.length; i++) {
            assertEquals(a[i], b[i], "画素 " + (i % 200) + "," + (i / 200));
            if (a[i] != 0xFFFFFFFF) inked++;
        }
        assertTrue(inked > 3000, "2 つの箱が描かれている: " + inked);
    }

    /**
     * 背景の {@code url()} の画像は、レイアウトの置換要素と同じビューの画像の読み方から固有の大きさを引く。以前は描画がホストの解決
     * （MOD の画像の登録簿）だけを引き、単体のビューでは大きさが分からず、{@code no-repeat} の 4×4 の画像が箱いっぱいに伸びた。
     */
    @Test
    void backgroundImagesTakeTheirSizeFromTheViewImages() throws Exception {
        String png = redPng(4, 4);
        String doc = "<style>html,body{margin:0;background:#fff}</style><div style='width:100px;height:60px;"
                + "background:url(" + png + ") no-repeat 10px 20px'></div><img src='" + png + "' style='display:block'>";
        int[] px = render(doc);
        int red = 0, minX = 999, minY = 999;
        for (int i = 0; i < 200 * 60; i++) {
            if (px[i] == 0xFFFF0000) {
                red++;
                minX = Math.min(minX, i % 200);
                minY = Math.min(minY, i / 200);
            }
        }
        assertEquals(16, red, "4×4 の画像を 1 枚だけ描く（以前は箱の 100×60 に伸びた）");
        assertEquals(10, minX);
        assertEquals(20, minY);
        int img = 0;
        for (int i = 200 * 60; i < 200 * 80; i++) if (px[i] == 0xFFFF0000) img++;
        assertEquals(16, img, "置換要素も同じ大きさ");
    }

    /**
     * 小さな画像を敷き詰めた箱は、箱の全ての画素を描く（隣のタイルとの継ぎ目も画像の画素どおり）。以前は 1 枚を 1 項目にして 1 層 400 項目で
     * 打ち切ったので、2×1 の画像は 800 画素だけを描き、残りは白のままだった（今は層が 1 項目。{@code TiledImageTest}）。
     */
    @Test
    void smallRepeatedImagesCoverTheWholeBox() throws Exception {
        String png = png(2, 1, (x, y) -> x == 0 ? 0xFFFF0000 : 0xFF0000FF);
        int[] px = render("<style>html,body{margin:0;background:#fff}</style><div style='width:200px;height:60px;"
                + "background:url(" + png + ") 1px 0'></div>");
        for (int y = 0; y < 60; y++) {
            for (int x = 0; x < 200; x++) {
                int want = Math.floorMod(x - 1, 2) == 0 ? 0xFFFF0000 : 0xFF0000FF;
                assertEquals(want, px[y * 200 + x], "(" + x + ", " + y + ")");
            }
        }
        assertEquals(0xFFFFFFFF, px[60 * 200 + 5], "箱の外は描かない");
    }

    /**
     * 伸ばしたタイルの縁の画素は自分の画像の端の色で、隣のタイルの画素と混ざらない（参照の 1 枚ずつの画像と同じ）。描画器は位置を最初のタイルへ
     * 畳んでから標本を取る（BX-323B ②）。以前の並べた 1 枚を伸ばす描き方は、継ぎ目の画素に隣のタイルの色が 1/4 混ざった（WPT の
     * background-repeat-space-6）。
     */
    @Test
    void stretchedTilesDoNotBleedIntoTheirNeighbours() throws Exception {
        String png = png(2, 1, (x, y) -> x == 0 ? 0xFFFF0000 : 0xFF0000FF);
        int[] px = render("<style>html,body{margin:0;background:#fff}</style><div style='width:200px;height:6px;"
                + "background:url(" + png + ");background-size:4px 1px'></div>");
        for (int y = 0; y < 6; y++) {
            for (int x = 0; x < 200; x += 4) {
                assertEquals(0xFFFF0000, px[y * 200 + x], "タイルの左端は赤のまま (" + x + ", " + y + ")");
                assertEquals(0xFF0000FF, px[y * 200 + x + 3], "タイルの右端は青のまま (" + (x + 3) + ", " + y + ")");
            }
        }
    }

    private static String redPng(int w, int h) throws java.io.IOException {
        return png(w, h, (x, y) -> 0xFFFF0000);
    }

    private static String png(int w, int h, java.util.function.IntBinaryOperator argb) throws java.io.IOException {
        java.awt.image.BufferedImage im = new java.awt.image.BufferedImage(w, h, java.awt.image.BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) im.setRGB(x, y, argb.applyAsInt(x, y));
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        javax.imageio.ImageIO.write(im, "png", out);
        return "data:image/png;base64," + java.util.Base64.getEncoder().encodeToString(out.toByteArray());
    }

    private static BoxDecorations.BackgroundLayer layer(String style) {
        TestBoxes.Box b = find(TestBoxes.layout("<div id=b style='width:100px;height:60px;" + style + "'></div>", 400, 300), "b");
        return BoxDecorations.layersView(b.style(), 1.0).getFirst();
    }

    private static List<Rect> tiles(BoxDecorations.BackgroundLayer l) {
        BoxDecorations.Grid g = BoxDecorations.tiles(l, AREA, AREA, null);
        List<Rect> out = new java.util.ArrayList<>();
        if (g != null) for (int j = 0; j < g.ny(); j++) for (int i = 0; i < g.nx(); i++) out.add(g.tile(i, j));
        return out;
    }

    private static int[] render(String html) {
        StandaloneHost view = new StandaloneHost(html, 200, 80, FontResolver.FALLBACK);
        try (SoftwareRenderBackend cpu = new SoftwareRenderBackend(200, 80, 1f)) {
            view.frame(1000, cpu, true);
            return java.util.Arrays.copyOf(cpu.pixmap().pixels(), 200 * 80);
        } finally {
            view.close();
        }
    }
}
