package io.github.bulixengine.whole_page.form_controls;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.CanvasContent;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.RasterImage;
import io.github.bulixengine.core.l1_base.raster.image_decoding.RasterImageEntry;

import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageFitMode;
import io.github.bulixengine.core.l1_base.raster.image_decoding.RasterImageStore;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** BX-023: 置換要素（インライン SVG・画像としての SVG・canvas・srcset / image-set・object-fit）のレイアウトと描画項目。 */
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
        Document doc = DocumentLoader.parseDocument(
                "<html><head><style>body { margin: 0; }</style></head><body>" + html + "</body></html>", "", W, H);
        doc.sheet.updateMediaEnvironment(doc.sheet.mediaEnvironment().withResolution(dppx));
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
        return new Rendered(root, TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, W, H, java.util.Map.of(), new io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState())));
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

    /** エンジンが描いた SVG の画素（項目の置換の中身。BX-323B ② で項目の文字 {@code raster:…} を区切り直す形を消した）。 */
    private static RasterImage raster(TestItem item) {
        assertTrue(item.content() instanceof RasterImage, "描いた画素を項目が持つ: " + item);
        assertEquals("", item.text(), "項目の文字に画素の出どころを書かない");
        return (RasterImage) item.content();
    }

    private static int[] sizeOf(TestItem item) {
        RasterImage r = raster(item);
        return new int[]{r.cssWidth(), r.cssHeight()};
    }

    private static int pixel(TestItem item, int x, int y) {
        return raster(item).entry().pixmap().getStraight(x, y);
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
        assertArrayEquals(new int[]{40, 20}, sizeOf(svg));
        assertEquals(0xFFFF0000, pixel(svg, 5, 10));
        assertEquals(0xFF0000FF, pixel(svg, 35, 10));
    }

    @Test
    public void inlineSvgChildrenDoNotBecomeBoxes() {
        Rendered r = render("<svg id=\"s\" width=\"40\" height=\"20\"><rect width=\"20\" height=\"20\"/><g><circle r=\"5\"/></g></svg>");
        assertTrue(TestBoxes.elements(find(r.root, "s")).isEmpty());
        assertEquals(1, r.elements.stream().filter(e -> e.id().startsWith("s_")).count());
    }

    /**
     * 寸法も {@code viewBox} も無い svg は既定の物の大きさ 300 x 150。{@code viewBox} だけなら比だけを持ち、行の幅いっぱいに広がって高さは比で
     * 決まる（CSS 2 §10.3.2・CSS Images 3 §5.2。BX-323B ②。以前は {@code viewBox} の数 80 x 20 を固有の大きさにした）。
     */
    @Test
    public void svgWithoutSizeIs300By150AndAViewBoxOnlySvgFillsTheLine() {
        assertEquals(300, find(render("<svg id=\"s\"></svg>").root, "s").w(), 0.01);
        assertEquals(150, find(render("<svg id=\"s\"></svg>").root, "s").h(), 0.01);
        TestBoxes.Box vb = find(render("<svg id=\"s\" viewBox=\"0 0 80 20\"></svg>").root, "s");
        assertEquals(W, vb.w(), 0.01);
        assertEquals(W / 4f, vb.h(), 0.01);
        TestBoxes.Box sized = find(render("<svg id=\"s\" width=\"80\" viewBox=\"0 0 80 20\"></svg>").root, "s");
        assertEquals(80, sized.w(), 0.01, "幅があれば比で高さ");
        assertEquals(20, sized.h(), 0.01);
    }

    @Test
    public void cssSizeStretchesTheSvgAndRasterizesAtThatSize() {
        Rendered r = render("<svg id=\"s\" viewBox=\"0 0 10 10\" style=\"width: 100px; height: 100px\">"
                + "<rect width=\"5\" height=\"10\" fill=\"#00ff00\"/></svg>");
        TestItem svg = item(r, "s_svg");
        assertArrayEquals(new int[]{100, 100}, sizeOf(svg));
        assertEquals(0xFF00FF00, pixel(svg, 20, 50));
        assertEquals(0, pixel(svg, 80, 50));
    }

    @Test
    public void svgUsesTheElementColorForCurrentColor() {
        Rendered r = render("<svg id=\"s\" width=\"10\" height=\"10\" style=\"color: #ff00ff\"><rect width=\"10\" height=\"10\" fill=\"currentColor\"/></svg>");
        assertEquals(0xFFFF00FF, pixel(item(r, "s_svg"), 5, 5));
    }

    @Test
    public void devicePixelRatioScalesTheRasterButNotTheCssSize() {
        dppx = 2f;
        Rendered r = render("<svg id=\"s\" width=\"40\" height=\"20\"><rect width=\"40\" height=\"20\" fill=\"red\"/></svg>");
        TestItem svg = item(r, "s_svg");
        assertArrayEquals(new int[]{40, 20}, sizeOf(svg));
        RasterImageEntry e = raster(svg).entry();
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

    /**
     * {@code viewBox} だけの SVG（固有の比 3:1 だけを持ち、固有の幅も高さも持たない）の {@code img} は、包含ブロックの幅いっぱいに広がり、
     * 高さは比で決まる（CSS 2 §10.3.2・CSS Images 3 §5.2。BX-323B ②）。以前は {@code viewBox} の数（30 x 10）を固有の大きさにした。
     */
    @Test
    public void imgWithViewBoxOnlySvgFillsTheContainingBlockWidth() {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 30 10\"><rect width=\"15\" height=\"10\" fill=\"red\"/></svg>";
        Rendered r = render("<img id=\"i\" src=\"" + dataUri(svg) + "\">");
        TestBoxes.Box box = find(r.root, "i");
        assertEquals(W, box.w(), 0.01);
        assertEquals(W / 3f, box.h(), 0.1);
        TestItem img = item(r, "i_img");
        assertEquals(0xFFFF0000, pixel(img, 5, 5));
    }

    /** 寸法を持つ SVG はその大きさ。幅だけなら比で高さ、比も無ければ高さは既定の 150（CSS Images 3 §5.2）。 */
    @Test
    public void imgWithSizedSvgUsesItsNaturalDimensions() {
        String both = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"40\" height=\"20\" viewBox=\"0 0 30 10\"/>";
        TestBoxes.Box a = find(render("<img id=\"i\" src=\"" + dataUri(both) + "\">").root, "i");
        assertEquals(40, a.w(), 0.01);
        assertEquals(20, a.h(), 0.01);
        String widthAndViewBox = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"60\" viewBox=\"0 0 30 10\"/>";
        TestBoxes.Box b = find(render("<img id=\"i\" src=\"" + dataUri(widthAndViewBox) + "\">").root, "i");
        assertEquals(60, b.w(), 0.01);
        assertEquals(20, b.h(), 0.01);
        String widthOnly = "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"60\"/>";
        TestBoxes.Box c = find(render("<img id=\"i\" src=\"" + dataUri(widthOnly) + "\">").root, "i");
        assertEquals(60, c.w(), 0.01);
        assertEquals(150, c.h(), 0.01);
        String none = "<svg xmlns=\"http://www.w3.org/2000/svg\"/>";
        TestBoxes.Box d = find(render("<img id=\"i\" src=\"" + dataUri(none) + "\">").root, "i");
        assertEquals(300, d.w(), 0.01);
        assertEquals(150, d.h(), 0.01);
    }

    /**
     * 比だけの SVG は縮小して合わせる箱（縦の flex の中央揃え）の中では使える幅に収まる: min-content は 0、max-content は既定の幅 300
     * （WPT {@code align-items-007}。以前は 300 x 150 のまま幅 100 の容器からはみ出した）。
     */
    @Test
    public void aRatioOnlySvgShrinksToTheAvailableWidthInAFitContentBox() {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 200 100\"/>";
        Rendered r = render("<div style=\"display:flex;flex-direction:column;width:100px;height:100px;align-items:center\"><img id=\"i\" src=\""
                + dataUri(svg) + "\"></div><div style=\"float:left\"><img id=\"f\" src=\"" + dataUri(svg) + "\"></div>");
        TestBoxes.Box box = find(r.root, "i");
        assertEquals(100, box.w(), 0.01);
        assertEquals(50, box.h(), 0.01);
        TestBoxes.Box inFloat = find(r.root, "f");
        assertEquals(300, inFloat.w(), 0.01, "浮動の中では max-content の既定の幅");
        assertEquals(150, inFloat.h(), 0.01);
    }

    @Test
    public void imgSvgKeepsItsAspectUnderObjectFitContainAndCover() {
        String svg = "<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 20 10\"><rect width=\"20\" height=\"10\" fill=\"blue\"/></svg>";
        Rendered contain = render("<img id=\"i\" src=\"" + dataUri(svg) + "\" style=\"width: 100px; height: 100px; object-fit: contain\">");
        TestItem c = item(contain, "i_img");
        assertEquals(ImageFitMode.CONTAIN, c.fitMode());
        assertArrayEquals(new int[]{100, 50}, sizeOf(c));
        Rendered cover = render("<img id=\"i\" src=\"" + dataUri(svg) + "\" style=\"width: 100px; height: 100px; object-fit: cover; object-position: left top\">");
        TestItem v = item(cover, "i_img");
        assertArrayEquals(new int[]{200, 100}, sizeOf(v));
        assertEquals(new io.github.bulixengine.core.l4_paint.paint_item.item_content.ObjectPosition(0, 0, 0, 0), v.objectPosition(), "left top は左上");
    }

    @Test
    public void remoteOrUnloadedSvgPaintsNothingYet() {
        Rendered r = render("<img id=\"i\" src=\"res:icons/none.svg\" style=\"width: 20px; height: 20px\">");
        TestItem img = item(r, "i_img");
        assertNotNull(img);
        assertEquals("", img.text());
        assertNull(img.content(), "描く画素が無い");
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
        String page = "<html><head><style>body { margin: 0; }</style></head><body>" + html + "</body></html>";
        Document low = DocumentLoader.parseDocument(page, "", W, H);
        Document high = DocumentLoader.parseDocument(page, "", W, H);
        low.sheet.updateMediaEnvironment(low.sheet.mediaEnvironment().withResolution(1f));
        high.sheet.updateMediaEnvironment(high.sheet.mediaEnvironment().withResolution(2f));

        for (int round = 0; round < 2; round++) {
            TestBoxes.Box lowRoot = TestBoxes.root(FrameRender.document(low, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
            TestBoxes.Box highRoot = TestBoxes.root(FrameRender.document(high, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
            List<TestItem> lowItems = TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(low, W, H, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));
            List<TestItem> highItems = TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(high, W, H, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));

            assertEquals("a.png", item(new Rendered(lowRoot, lowItems), "i_img").text());
            assertEquals("b.png", item(new Rendered(highRoot, highItems), "i_img").text());
            assertEquals("a.png", lowItems.stream().filter(e -> e.type() == ElementType.IMAGE && e.text().endsWith(".png")
                    && e.id().contains("bgl")).findFirst().orElseThrow().text());
            assertEquals("b.png", highItems.stream().filter(e -> e.type() == ElementType.IMAGE && e.text().endsWith(".png")
                    && e.id().contains("bgl")).findFirst().orElseThrow().text());
            RasterImageEntry lowEntry = raster(item(new Rendered(lowRoot, lowItems), "s_svg")).entry();
            RasterImageEntry highEntry = raster(item(new Rendered(highRoot, highItems), "s_svg")).entry();
            assertEquals(40, lowEntry.pixmap().width());
            assertEquals(80, highEntry.pixmap().width());
        }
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
        assertArrayEquals(new int[]{30, 20}, sizeOf(tile));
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
        assertEquals(new CanvasContent(64, 32), item.content(), "画素の大きさは箱の組み立てが読んだ固有の大きさ（BX-323B ②）");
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
