package com.nishiyu.enderframelib.common;

import com.nishiyu.enderframelib.core.paint.model.CanvasContent;
import com.nishiyu.enderframelib.core.raster.RasterImageEntry;

import com.nishiyu.enderframelib.common.TestItem;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.ImageFitMode;
import com.nishiyu.enderframelib.core.raster.RasterImageStore;
import com.nishiyu.enderframelib.core.text.model.FontResolver;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** R8: 置換要素（インライン SVG・画像としての SVG・canvas・srcset / image-set・object-fit）のレイアウトと描画項目。 */
public class ReplacedElementsTest {

    private static final int W = 400;
    private static final int H = 300;

    /** 次の render() が文書に与えるデバイスピクセル比（文書ごとの値。グローバル状態ではない）。 */
    private static float dppx = 1f;

    @AfterEach
    void resetDensity() {
        dppx = 1f;
        RasterImageStore.clear();
    }

    private record Rendered(TestBoxes.Box root, List<TestItem> elements) {}

    private static Rendered render(String html) {
        UiDocumentCompiler parser = new UiDocumentCompiler();
        Document doc = parser.parseDocument(
                "<html><head><style>body { margin: 0; }</style></head><body>" + html + "</body></html>", "", W, H);
        doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withResolution(dppx));
        TestBoxes.Box root = TestBoxes.root(parser.layoutDocument(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK));
        return new Rendered(root, TestItems.of(com.nishiyu.enderframelib.common.FrameRender.document(doc, W, H, java.util.Map.of(), new com.nishiyu.enderframelib.common.ScrollState(), FontResolver.FALLBACK, new com.nishiyu.enderframelib.core.dom.InteractionState())));
    }

    private static TestBoxes.Box find(TestBoxes.Box box, String id) {
        if (box.node != null && id.equals(box.node.getAttribute("id"))) return box;
        for (TestBoxes.Box child : TestBoxes.elements(box)) {
            TestBoxes.Box hit = find(child, id);
            if (hit != null) return hit;
        }
        return null;
    }

    private static TestItem item(Rendered r, String id) {
        return r.elements.stream().filter(e -> e.id().equals(id)).findFirst().orElse(null);
    }

    private static String dataUri(String svg) {
        return "data:image/svg+xml;utf8," + URLEncoder.encode(svg, StandardCharsets.UTF_8).replace("+", "%20");
    }

    private static int[] sizeOf(String rasterSrc) {
        int at = rasterSrc.lastIndexOf('@');
        String[] wh = rasterSrc.substring(at + 1).split("x");
        return new int[]{Integer.parseInt(wh[0]), Integer.parseInt(wh[1])};
    }

    private static int pixel(String rasterSrc, int x, int y) {
        int at = rasterSrc.lastIndexOf('@');
        RasterImageEntry e = RasterImageStore.get(RasterImageStore.keyOf(rasterSrc.substring(0, at)));
        assertNotNull(e, "ラスタ画像がストアに無い: " + rasterSrc);
        return e.pixmap().getStraight(x, y);
    }

    // ------------------------------------------------------------------ インライン SVG

    @Test
    public void inlineSvgGetsIntrinsicSizeFromAttributesAndRasterizesItsShapes() {
        Rendered r = render("<svg id=\"s\" width=\"40\" height=\"20\"><rect width=\"20\" height=\"20\" fill=\"#ff0000\"/>"
                + "<rect x=\"20\" width=\"20\" height=\"20\" fill=\"#0000ff\"/></svg>");
        TestBoxes.Box box = find(r.root, "s");
        assertEquals(40, box.w(), 0.01);
        assertEquals(20, box.h(), 0.01);
        TestItem svg = item(r, "s_svg");
        assertNotNull(svg);
        assertEquals(ElementType.IMAGE, svg.type());
        assertTrue(RasterImageStore.isRasterSrc(svg.text()));
        assertArrayEquals(new int[]{40, 20}, sizeOf(svg.text()));
        assertEquals(0xFFFF0000, pixel(svg.text(), 5, 10));
        assertEquals(0xFF0000FF, pixel(svg.text(), 35, 10));
    }

    @Test
    public void inlineSvgChildrenDoNotBecomeBoxes() {
        Rendered r = render("<svg id=\"s\" width=\"40\" height=\"20\"><rect width=\"20\" height=\"20\"/><g><circle r=\"5\"/></g></svg>");
        assertTrue(TestBoxes.elements(find(r.root, "s")).isEmpty());
        assertEquals(1, r.elements.stream().filter(e -> e.id().startsWith("s_")).count());
    }

    @Test
    public void svgWithoutSizeIs300By150AndViewBoxSetsTheRatio() {
        assertEquals(300, find(render("<svg id=\"s\"></svg>").root, "s").w(), 0.01);
        assertEquals(150, find(render("<svg id=\"s\"></svg>").root, "s").h(), 0.01);
        TestBoxes.Box vb = find(render("<svg id=\"s\" viewBox=\"0 0 80 20\"></svg>").root, "s");
        assertEquals(80, vb.w(), 0.01);
        assertEquals(20, vb.h(), 0.01);
    }

    @Test
    public void cssSizeStretchesTheSvgAndRasterizesAtThatSize() {
        Rendered r = render("<svg id=\"s\" viewBox=\"0 0 10 10\" style=\"width: 100px; height: 100px\">"
                + "<rect width=\"5\" height=\"10\" fill=\"#00ff00\"/></svg>");
        TestItem svg = item(r, "s_svg");
        assertArrayEquals(new int[]{100, 100}, sizeOf(svg.text()));
        assertEquals(0xFF00FF00, pixel(svg.text(), 20, 50));
        assertEquals(0, pixel(svg.text(), 80, 50));
    }

    @Test
    public void svgUsesTheElementColorForCurrentColor() {
        Rendered r = render("<svg id=\"s\" width=\"10\" height=\"10\" style=\"color: #ff00ff\"><rect width=\"10\" height=\"10\" fill=\"currentColor\"/></svg>");
        assertEquals(0xFFFF00FF, pixel(item(r, "s_svg").text(), 5, 5));
    }

    @Test
    public void devicePixelRatioScalesTheRasterButNotTheCssSize() {
        dppx = 2f;
        Rendered r = render("<svg id=\"s\" width=\"40\" height=\"20\"><rect width=\"40\" height=\"20\" fill=\"red\"/></svg>");
        String src = item(r, "s_svg").text();
        assertArrayEquals(new int[]{40, 20}, sizeOf(src));
        int at = src.lastIndexOf('@');
        RasterImageEntry e = RasterImageStore.get(RasterImageStore.keyOf(src.substring(0, at)));
        assertEquals(80, e.pixmap().width());
        assertEquals(40, e.pixmap().height());
    }

    @Test
    public void identicalSvgsShareOneRaster() {
        render("<svg width=\"10\" height=\"10\"><rect width=\"10\" height=\"10\"/></svg>"
                + "<svg width=\"10\" height=\"10\"><rect width=\"10\" height=\"10\"/></svg>");
        assertEquals(1, RasterImageStore.size());
    }

    // ------------------------------------------------------------------ img の SVG

    @Test
    public void imgWithSvgDataUriUsesViewBoxSizeAndRasterizes() {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 30 10\"><rect width=\"15\" height=\"10\" fill=\"red\"/></svg>";
        Rendered r = render("<img id=\"i\" src=\"" + dataUri(svg) + "\">");
        TestBoxes.Box box = find(r.root, "i");
        assertEquals(30, box.w(), 0.01);
        assertEquals(10, box.h(), 0.01);
        TestItem img = item(r, "i_img");
        assertTrue(RasterImageStore.isRasterSrc(img.text()), img.text());
        assertEquals(0xFFFF0000, pixel(img.text(), 5, 5));
    }

    @Test
    public void imgSvgKeepsItsAspectUnderObjectFitContainAndCover() {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 20 10\"><rect width=\"20\" height=\"10\" fill=\"blue\"/></svg>";
        Rendered contain = render("<img id=\"i\" src=\"" + dataUri(svg) + "\" style=\"width: 100px; height: 100px; object-fit: contain\">");
        TestItem c = item(contain, "i_img");
        assertEquals(ImageFitMode.CONTAIN, c.fitMode());
        assertArrayEquals(new int[]{100, 50}, sizeOf(c.text()));
        Rendered cover = render("<img id=\"i\" src=\"" + dataUri(svg) + "\" style=\"width: 100px; height: 100px; object-fit: cover; object-position: left top\">");
        TestItem v = item(cover, "i_img");
        assertArrayEquals(new int[]{200, 100}, sizeOf(v.text()));
        assertEquals(new com.nishiyu.enderframelib.core.paint.model.ObjectPosition(0, 0, 0, 0), v.objectPosition(), "left top は左上");
    }

    @Test
    public void remoteOrUnloadedSvgPaintsNothingYet() {
        Rendered r = render("<img id=\"i\" src=\"res:icons/none.svg\" style=\"width: 20px; height: 20px\">");
        TestItem img = item(r, "i_img");
        assertNotNull(img);
        assertEquals("", img.text());
    }

    // ------------------------------------------------------------------ srcset / image-set

    @Test
    public void srcsetPicksTheCandidateForTheDensity() {
        String html = "<img id=\"i\" src=\"a.png\" srcset=\"a.png 1x, b.png 2x, c.png 3x\" style=\"width: 20px; height: 20px\">";
        assertEquals("a.png", item(render(html), "i_img").text());
        dppx = 2f;
        assertEquals("b.png", item(render(html), "i_img").text());
        dppx = 2.5f;
        assertEquals("c.png", item(render(html), "i_img").text());
        dppx = 5f;
        assertEquals("c.png", item(render(html), "i_img").text());
    }

    /** 2 つの Surface（文書）が違う密度でも、互いの選びに影響しない（順に何度交互に描いても）。 */
    @Test
    public void devicePixelRatioIsIsolatedPerDocument() {
        String html = "<img id=\"i\" src=\"a.png\" srcset=\"a.png 1x, b.png 2x\" style=\"width: 20px; height: 20px\">"
                + "<svg id=\"s\" width=\"40\" height=\"20\"><rect width=\"40\" height=\"20\" fill=\"red\"/></svg>"
                + "<div id=\"d\" style=\"width: 50px; height: 50px; background-image: image-set(url(a.png) 1x, url(b.png) 2x)\"></div>";
        UiDocumentCompiler parser = new UiDocumentCompiler();
        String page = "<html><head><style>body { margin: 0; }</style></head><body>" + html + "</body></html>";
        Document low = parser.parseDocument(page, "", W, H);
        Document high = parser.parseDocument(page, "", W, H);
        low.sheet.updateMediaEnvironment(low.sheet.mediaEnvironment().withResolution(1f));
        high.sheet.updateMediaEnvironment(high.sheet.mediaEnvironment().withResolution(2f));

        for (int round = 0; round < 2; round++) {
            TestBoxes.Box lowRoot = TestBoxes.root(parser.layoutDocument(low, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK));
            TestBoxes.Box highRoot = TestBoxes.root(parser.layoutDocument(high, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK));
            List<TestItem> lowItems = TestItems.of(com.nishiyu.enderframelib.common.FrameRender.document(low, W, H, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new com.nishiyu.enderframelib.core.dom.InteractionState()));
            List<TestItem> highItems = TestItems.of(com.nishiyu.enderframelib.common.FrameRender.document(high, W, H, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new com.nishiyu.enderframelib.core.dom.InteractionState()));

            assertEquals("a.png", item(new Rendered(lowRoot, lowItems), "i_img").text());
            assertEquals("b.png", item(new Rendered(highRoot, highItems), "i_img").text());
            assertEquals("a.png", lowItems.stream().filter(e -> e.type() == ElementType.IMAGE && e.text().endsWith(".png")
                    && e.id().contains("bgl")).findFirst().orElseThrow().text());
            assertEquals("b.png", highItems.stream().filter(e -> e.type() == ElementType.IMAGE && e.text().endsWith(".png")
                    && e.id().contains("bgl")).findFirst().orElseThrow().text());
            RasterImageEntry lowEntry = rasterOf(item(new Rendered(lowRoot, lowItems), "s_svg").text());
            RasterImageEntry highEntry = rasterOf(item(new Rendered(highRoot, highItems), "s_svg").text());
            assertEquals(40, lowEntry.pixmap().width());
            assertEquals(80, highEntry.pixmap().width());
        }
    }

    private static RasterImageEntry rasterOf(String src) {
        return RasterImageStore.get(RasterImageStore.keyOf(src.substring(0, src.lastIndexOf('@'))));
    }

    @Test
    public void srcsetWithWidthDescriptorsUsesSizes() {
        String html = "<img id=\"i\" srcset=\"s.png 200w, m.png 400w, l.png 800w\" sizes=\"(max-width: 500px) 200px, 800px\" style=\"width: 20px; height: 20px\">";
        // ビューポート 400px → sizes は 200px。200w は 1x、400w は 2x
        assertEquals("s.png", item(render(html), "i_img").text());
        dppx = 2f;
        assertEquals("m.png", item(render(html), "i_img").text());
    }

    @Test
    public void backgroundImageSetPicksByDensity() {
        String html = "<div id=\"d\" style=\"width: 50px; height: 50px; background-image: image-set(url(a.png) 1x, url(b.png) 2x)\"></div>";
        List<TestItem> one = render(html).elements.stream().filter(e -> e.type() == ElementType.IMAGE).toList();
        assertEquals(1, one.size());
        assertEquals("a.png", one.getFirst().text());
        dppx = 2f;
        List<TestItem> two = render(html).elements.stream().filter(e -> e.type() == ElementType.IMAGE).toList();
        assertEquals("b.png", two.getFirst().text());
    }

    @Test
    public void backgroundSvgIsRasterizedAtTheTileSize() {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 10 10\"><rect width=\"10\" height=\"10\" fill=\"#00ff00\"/></svg>";
        Rendered r = render("<div id=\"d\" style=\"width: 60px; height: 40px; background-image: url('" + dataUri(svg) + "'); background-size: 30px 20px; background-repeat: no-repeat\"></div>");
        TestItem tile = r.elements.stream().filter(e -> e.type() == ElementType.IMAGE).findFirst().orElseThrow();
        assertTrue(RasterImageStore.isRasterSrc(tile.text()), tile.text());
        assertArrayEquals(new int[]{30, 20}, sizeOf(tile.text()));
    }

    // ------------------------------------------------------------------ canvas

    @Test
    public void canvasHasDefaultAndAttributeSizesAndCarriesThemToThePainter() {
        Rendered d = render("<canvas id=\"c\"></canvas>");
        TestBoxes.Box box = find(d.root, "c");
        assertEquals(300, box.w(), 0.01);
        assertEquals(150, box.h(), 0.01);
        Rendered a = render("<canvas id=\"c\" width=\"64\" height=\"32\" style=\"object-fit: contain\"></canvas>");
        assertEquals(64, find(a.root, "c").w(), 0.01);
        TestItem item = item(a, "c_canvas");
        assertEquals(ElementType.CANVAS, item.type());
        assertEquals(ImageFitMode.CONTAIN, item.fitMode());
        assertEquals(new CanvasContent(64, 32), item.content(), "画素の大きさは箱の組み立てが読んだ固有の大きさ（M9-3B ②）");
        assertEquals(new CanvasContent(300, 150), item(d, "c_canvas").content(), "属性が無ければ既定の 300×150");
        Rendered bad = render("<canvas id=\"c\" width=\"x\" height=\"9000\"></canvas>");
        assertEquals(new CanvasContent(300, 150), item(bad, "c_canvas").content(), "読めない値・上限を超える値は既定");
    }

    @Test
    public void cssSizeStretchesTheCanvasBitmapBox() {
        Rendered r = render("<canvas id=\"c\" width=\"10\" height=\"10\" style=\"width: 100px; height: 50px\"></canvas>");
        assertEquals(100, find(r.root, "c").w(), 0.01);
        assertEquals(50, find(r.root, "c").h(), 0.01);
    }
}
