package io.github.bulixengine.whole_page.images_and_media;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l4_paint.image_resources.ImageProvider;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import io.github.bulixengine.core.l2_document.svg.SvgSnapshot;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * BX-323B ②: SVG の {@code <image>} 要素（SVG 2 §12.4・CSS Images 3 §5.2 の既定の大きさ・{@code image-orientation}）。以前は {@code <image>} を描かず
 * （描く要素に数えず、写しも {@code href} の画像を引かなかった）、WPT の {@code svg-image-orientation}・{@code -none}・{@code -aspect-ratio} は要素が
 * 丸ごと抜けた。画像はビューの画像の読み方から箱の組み立てが 1 度だけ引いて写しに載せる（マスクの層の画像と同じ表）。
 */
class SvgImageElementTest {
    private static final int W = 200, H = 160, WHITE = 0xFFFFFFFF, RED = 0xFFFF0000, BLUE = 0xFF0000FF;
    /** 50×50 の不透明な赤の正方形の {@code data:} の SVG。 */
    private static final String SQUARE = svgData("<svg xmlns='http://www.w3.org/2000/svg' width='50' height='50'><rect width='50' height='50' fill='red'/></svg>");
    /** 固有の寸法も {@code viewBox} も持たない SVG（ビューポートの大きさの文書として描く）。上半分を赤に塗る。 */
    private static final String NO_SIZE = svgData("<svg xmlns='http://www.w3.org/2000/svg'><rect width='100%' height='50%' fill='red'/></svg>");

    private static String svgData(String svg) {
        return "data:image/svg+xml," + svg.replace("<", "%3C").replace(">", "%3E").replace("'", "%27").replace(" ", "%20");
    }

    /** 左半分が赤・右半分が青の {@code w × h} の画素。 */
    private static Pixmap halves(int w, int h) {
        Pixmap p = new Pixmap(w, h);
        for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) p.setStraight(x, y, x < w / 2 ? RED : BLUE);
        return p;
    }

    /** {@code name → (画素, ファイルの向き)} を返す読み手（届くまでは {@code ready[0]} が偽）。 */
    private static ImageProvider provider(Map<String, Pixmap> images, Map<String, Integer> orientations, boolean[] ready) {
        return new ImageProvider() {
            @Override
            public Image load(String src, int boxW, int boxH) {
                Pixmap p = ready[0] ? images.get(src) : null;
                return p == null ? null : new Image(p, p.width(), p.height(), orientations.getOrDefault(src, 1));
            }

            @Override
            public int[] intrinsicSize(String src) {
                Pixmap p = ready[0] ? images.get(src) : null;
                return p == null ? null : ImageProvider.withOrientation(new int[]{p.width(), p.height()}, orientations.getOrDefault(src, 1));
            }
        };
    }

    private static int[] render(String svgBody, ImageProvider images) {
        String html = "<style>html,body{margin:0;background:#fff}</style><svg width='" + W + "' height='" + H + "' style='display:block'>"
                + svgBody + "</svg>";
        try (StandaloneHost view = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            if (images != null) view.images(images);
            view.frame(1000, cpu, true);
            return Arrays.copyOf(cpu.pixmap().pixels(), W * H);
        }
    }

    private static int[] render(String svgBody, Map<String, Pixmap> images, Map<String, Integer> orientations) {
        return render(svgBody, provider(images, orientations, new boolean[]{true}));
    }

    private static int at(int[] px, int x, int y) {
        return px[y * W + x];
    }

    private static int count(int[] px, int argb) {
        int n = 0;
        for (int p : px) if (p == argb) n++;
        return n;
    }

    /** 幅と高さの無い {@code <image>} は画像の固有の大きさで {@code x}・{@code y} に置く（属性の大文字は HTML の読み方で小文字になる）。 */
    @Test
    void aRasterImageTakesItsNaturalSizeAtXY() {
        int[] px = render("<image href='a.png' X='10' Y='20'/>", Map.of("a.png", halves(40, 20)), Map.of());
        assertEquals(20 * 20, count(px, RED));
        assertEquals(20 * 20, count(px, BLUE));
        assertEquals(RED, at(px, 10, 20));
        assertEquals(BLUE, at(px, 49, 39));
        assertEquals(WHITE, at(px, 50, 30));
        assertEquals(WHITE, at(px, 9, 20));
    }

    /** {@code xlink:href} も読み、片方だけの寸法はもう片方を固有の比で決める（CSS Images 3 §5.2）。 */
    @Test
    void xlinkHrefAndOneAutoDimension() {
        int[] px = render("<image xlink:href='a.png' width='80'/>", Map.of("a.png", halves(40, 20)), Map.of());
        assertEquals(RED, at(px, 20, 20));
        assertEquals(BLUE, at(px, 60, 20));
        assertEquals(WHITE, at(px, 20, 41), "高さは 80 / 2 = 40");
    }

    /** {@code preserveAspectRatio} の meet・slice・none でビューポートに写し、ビューポートの外は切る。 */
    @Test
    void preserveAspectRatioPlacesAndClips() {
        Map<String, Pixmap> img = Map.of("a.png", halves(40, 20));
        int[] meet = render("<image href='a.png' width='60' height='60'/>", img, Map.of());
        assertEquals(WHITE, at(meet, 30, 10), "xMidYMid meet は 60×30 を縦の中央（15..45）に");
        assertEquals(RED, at(meet, 10, 30));
        assertEquals(BLUE, at(meet, 50, 30));
        assertEquals(WHITE, at(meet, 30, 50));
        int[] sliceMin = render("<image href='a.png' width='60' height='60' preserveAspectRatio='xMinYMin slice'/>", img, Map.of());
        assertEquals(RED, at(sliceMin, 55, 55), "120×60 の左の 60 だけ（全て赤）");
        assertEquals(WHITE, at(sliceMin, 65, 30), "ビューポートの外は切る");
        int[] sliceMax = render("<image href='a.png' width='60' height='60' preserveAspectRatio='xMaxYMin slice'/>", img, Map.of());
        assertEquals(BLUE, at(sliceMax, 5, 5));
        int[] none = render("<image href='a.png' width='60' height='60' preserveAspectRatio='none'/>", img, Map.of());
        assertEquals(RED, at(none, 10, 55));
        assertEquals(BLUE, at(none, 50, 5));
    }

    /**
     * ラスタの画像はファイルの向き（EXIF）で直してから固有の大きさを読み、{@code image-orientation: none}（継ぐ）なら保存の向きのまま（WPT
     * {@code svg-image-orientation}・{@code -none}）。
     */
    @Test
    void theFileOrientationTurnsTheImageUnlessImageOrientationIsNone() {
        Map<String, Pixmap> img = Map.of("a.jpg", halves(40, 20));
        Map<String, Integer> rotated = Map.of("a.jpg", 6); // 時計回りに 90°: 保存の左の列が上の行になる
        int[] turned = render("<image href='a.jpg'/>", img, rotated);
        assertEquals(20 * 20, count(turned, RED));
        assertEquals(RED, at(turned, 10, 5));
        assertEquals(BLUE, at(turned, 10, 35));
        assertEquals(WHITE, at(turned, 25, 5), "幅は 20");
        int[] stored = render("<g style='image-orientation:none'><image href='a.jpg'/></g>", img, rotated);
        assertEquals(RED, at(stored, 5, 10));
        assertEquals(BLUE, at(stored, 35, 10));
        assertEquals(WHITE, at(stored, 5, 25), "高さは 20");
    }

    /** 画像としての SVG は固有の大きさ・比で写し、持たなければビューポートの大きさの文書として描く。 */
    @Test
    void svgDocumentImages() {
        int[] sized = render("<image href=\"" + SQUARE + "\" x='10' y='10' width='100' height='60'/>", null);
        assertEquals(RED, at(sized, 60, 40), "50×50 を 60×60 に（xMidYMid meet で 30..90）");
        assertEquals(WHITE, at(sized, 25, 40));
        assertEquals(WHITE, at(sized, 95, 40));
        int[] natural = render("<image href=\"" + SQUARE + "\"/>", null);
        assertEquals(50 * 50, count(natural, RED), "固有の大きさ 50×50");
        int[] viewport = render("<image href=\"" + NO_SIZE + "\" width='100' height='80'/>", null);
        assertEquals(100 * 40, count(viewport, RED), "ビューポート 100×80 の文書の上半分");
    }

    /** 幅か高さが 0・{@code href} が無い・読めない画像は描かない。不透明度と {@code clip-path}（参照の箱はビューポート）は要素に掛かる。 */
    @Test
    void emptyImagesDrawNothingAndEffectsApply() {
        Map<String, Pixmap> img = Map.of("a.png", halves(40, 20));
        assertEquals(0, count(render("<image href='a.png' width='40' height='0'/>", img, Map.of()), RED));
        assertEquals(0, count(render("<image width='40' height='20'/>", img, Map.of()), RED));
        assertEquals(0, count(render("<image href='missing.png' width='40' height='20'/>", img, Map.of()), RED));
        int[] half = render("<image href='a.png' opacity='0.5'/>", img, Map.of());
        int p = at(half, 5, 5);
        assertTrue(Math.abs(((p >> 8) & 0xFF) - 128) <= 2, "不透明度 0.5 の赤は白の上で緑の成分が半分: " + Integer.toHexString(p));
        int[] clipped = render("<image href='a.png' x='20' style='clip-path:inset(0 50% 0 0)'/>", img, Map.of());
        assertEquals(20 * 20, count(clipped, RED));
        assertEquals(0, count(clipped, BLUE), "右半分（青）は inset で切る");
    }

    /** 写しは {@code <image>} の画像を引き、画像の同一性が署名に入る（届けば写しが変わる）。 */
    @Test
    void theSnapshotReferencesTheImage() {
        HtmlNode svg = firstSvg(HtmlParser.parse("<svg><image href='a.png'/></svg>"));
        SvgSnapshot before = SvgSnapshot.copyOf(svg, null, () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), src -> null, null);
        assertTrue(before.referencesImages(), "<image> の href は文書の外の画像");
        SvgSnapshot after = SvgSnapshot.copyOf(svg, null, () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), src -> new SvgSnapshot.Image(null, halves(4, 2), 1), before);
        assertNotEquals(before.signature(), after.signature());
        HtmlNode local = firstSvg(HtmlParser.parse("<svg><image href='#x'/></svg>"));
        assertEquals(false, SvgSnapshot.copyOf(local, null, () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), src -> null, null).referencesImages(), "#id は文書の中の参照");
    }

    /** 画像が後から届いたら写し直して描く（以前は描かなかった）。 */
    @Test
    void theImageIsDrawnWhenItArrives() {
        String html = "<style>html,body{margin:0;background:#fff}</style><svg width='200' height='160' style='display:block'>"
                + "<image href='late.png' x='10' y='10'/></svg>";
        boolean[] ready = {false};
        try (StandaloneHost v = new StandaloneHost(html, W, H, FontResolver.FALLBACK);
             SoftwareRenderBackend cpu = new SoftwareRenderBackend(W, H, 1f)) {
            v.images(provider(Map.of("late.png", halves(40, 20)), Map.of(), ready));
            v.frame(1000, cpu, true);
            assertEquals(0, count(Arrays.copyOf(cpu.pixmap().pixels(), W * H), RED), "届く前は描かない");
            ready[0] = true;
            v.ui().imagesArrived();
            v.frame(1016, cpu, true);
            assertEquals(20 * 20, count(Arrays.copyOf(cpu.pixmap().pixels(), W * H), RED), "届いた画像を描く");
        }
    }

    private static HtmlNode firstSvg(HtmlNode n) {
        if (n.nodeType == NodeType.ELEMENT && n.tag.equals("svg")) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode f = firstSvg(c);
            if (f != null) return f;
        }
        return null;
    }
}
