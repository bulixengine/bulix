package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.css.property_values.shape_and_corner.ClipPath;
import io.github.bulixengine.core.l2_document.css.stylesheet.CssParser;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerBoxes;
import io.github.bulixengine.core.l2_document.css.stylesheet.StyleSheet;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.core.l2_document.dom.html_parser.HtmlParser;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SVG の要素のマスクの層（BX-323B ②。{@link SvgMaskLayers}）・部分木の外の参照（{@link SvgOutsideRefs}）・CSS の幾何のプロパティ（{@link SvgShapes}）を
 * 画素で確かめる。期待値は CSS Masking 1 §7 と SVG 2 §10 の意味による（WPT の {@code mask-image-3i}・{@code mask-repeat-*-svg}・
 * {@code mask-position-1a-svg}・{@code mask-clip-2}・{@code mask-origin-3}・{@code mask-composite-2d}・{@code bad-mask-image-svg-2} と同じ形）。
 */
class SvgMaskLayersTest {
    private static final int GREEN = 0xFF008000;
    /** 50×50 の不透明な青の画像としての SVG（WPT の {@code 50x50-opaque-blue.svg} と同じ形）。 */
    private static final SvgSnapshot.Image BLUE_50 = new SvgSnapshot.Image(
            SvgImage.parse("<svg xmlns='http://www.w3.org/2000/svg' width='50' height='50'><rect width='50' height='50' fill='blue'/></svg>"), null, 1);
    private static final Function<String, SvgSnapshot.Image> IMAGES = url -> url.equals("a.svg") ? BLUE_50 : null;

    /** 文書 {@code html} の {@code id='t'} の {@code <svg>} を、規則 {@code css} と画像の口 {@code images} で写して描く。 */
    private static Pixmap draw(String html, String css, Function<String, SvgSnapshot.Image> images, int w, int h) {
        return snapshot(html, css, images).render(w, h, 0xFF000000, null, null);
    }

    private static SvgSnapshot snapshot(String html, String css, Function<String, SvgSnapshot.Image> images) {
        HtmlNode svg = byId(HtmlParser.parse(html), "t");
        assertNotNull(svg, "id='t' の svg が無い");
        StyleSheet sheet = css == null ? null : CssParser.parse(css, 800);
        return SvgSnapshot.copyOf(svg, sheet, () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), images, null);
    }

    private static HtmlNode byId(HtmlNode n, String id) {
        if (n.nodeType == NodeType.ELEMENT && id.equals(n.getAttribute("id"))) return n;
        for (HtmlNode c : n.children()) {
            HtmlNode f = byId(c, id);
            if (f != null) return f;
        }
        return null;
    }

    private static void painted(Pixmap p, int x, int y) {
        assertEquals(GREEN, p.getStraight(x, y), "(" + x + ", " + y + ") は塗る");
    }

    private static void clear(Pixmap p, int x, int y) {
        assertEquals(0, p.getStraight(x, y) >>> 24, "(" + x + ", " + y + ") はマスクで消える");
    }

    private static String rect(String attrs) {
        return "<svg id='t' width='200' height='200'><rect " + attrs + " fill='green'/></svg>";
    }

    /** 文書の外の画像の層は mask-position で置き、no-repeat なら 1 枚（以前は層を足さず、要素を素のまま描いた。WPT mask-position-1a-svg）。 */
    @Test
    void externalImageLayerIsPositionedOnce() {
        Pixmap p = draw(rect("width='100' height='100'"), "rect{mask-image:url(a.svg);mask-repeat:no-repeat;mask-position:right 10px bottom 20px}",
                IMAGES, 200, 200);
        painted(p, 60, 50);   // 40..90 × 30..80
        clear(p, 20, 20);
        clear(p, 95, 95);
    }

    /** repeat と space の格子は HTML の箱の層と同じ 1 か所（LayerRepeats#axis）で決める（WPT mask-repeat-1-svg・-2-svg）。 */
    @Test
    void repeatAndSpaceUseTheSharedGrid() {
        Pixmap repeat = draw(rect("width='120' height='50'"), "rect{mask-image:url(a.svg);mask-repeat:repeat-x}", IMAGES, 200, 200);
        painted(repeat, 110, 25);
        Pixmap space = draw(rect("width='128' height='50'"), "rect{mask-image:url(a.svg);mask-repeat:space no-repeat}", IMAGES, 200, 200);
        painted(space, 25, 25);
        clear(space, 64, 25); // 2 枚の間の 28px の隙間
        painted(space, 103, 25);
    }

    /** mask-origin・mask-clip は CSS の箱を持たない要素の箱（content/padding/fill → fill-box、border/stroke → stroke-box）で読む（WPT mask-clip-2・mask-origin-3）。 */
    @Test
    void originAndClipUseTheSvgBoxes() {
        String svg = "<svg id='t' width='200' height='200'><rect x='50' y='50' width='100' height='100' fill='green' stroke='green'"
                + " stroke-width='20'/></svg>";
        Pixmap stroke = draw(svg, "rect{mask-image:url(a.svg)}", IMAGES, 200, 200);
        painted(stroke, 45, 100); // 既定の border-box は stroke-box（線の外側の半分まで）
        Pixmap fill = draw(svg, "rect{mask-image:url(a.svg);mask-clip:fill-box}", IMAGES, 200, 200);
        clear(fill, 45, 100);
        painted(fill, 55, 100);
        Pixmap origin = draw(svg, "rect{mask-image:url(a.svg);mask-repeat:no-repeat;mask-origin:content-box}", IMAGES, 200, 200);
        painted(origin, 55, 55);  // fill-box の左上（50, 50）から 50×50
        clear(origin, 45, 45);
        clear(origin, 105, 105);
        assertEquals(ClipPath.Box.FILL, LayerBoxes.svgAt(LayerBoxes.parse("padding-box"), 0));
        assertEquals(ClipPath.Box.VIEW, LayerBoxes.svgAt(LayerBoxes.parse("view-box"), 0));
        assertNull(LayerBoxes.svgAt(LayerBoxes.parse("no-clip"), 0));
        assertEquals(LayerBoxes.Box.CONTENT_BOX, LayerBoxes.at(LayerBoxes.parse("fill-box"), 0, LayerBoxes.Box.BORDER_BOX),
                "CSS の箱では fill-box は content-box（CSS Masking 1 §7.5）");
    }

    /** 層が 1 つだけで解けなければマスクしない。2 つ以上なら解けない層は透明な黒（WPT bad-mask-image-svg-2・bad-mask-image-svg・mask-image-1d）。 */
    @Test
    void unresolvedLayers() {
        painted(draw(rect("width='100' height='100'"), "rect{mask-image:url(missing.png)}", IMAGES, 200, 200), 50, 50);
        painted(draw(rect("width='100' height='100' mask='url(#nothing)'"), null, IMAGES, 200, 200), 50, 50);
        clear(draw(rect("width='100' height='100'"), "rect{mask-image:url(missing.png),url(missing.png)}", IMAGES, 200, 200), 50, 50);
        Pixmap noneAndImage = draw(rect("width='100' height='100'"), "rect{mask-image:none,url(a.svg);mask-repeat:no-repeat}", IMAGES, 200, 200);
        painted(noneAndImage, 25, 25);
        clear(noneAndImage, 75, 75);
    }

    /** mask-composite は下の層から層ごとの演算で重ね、mask-mode: luminance は画素の明るさで読む（WPT mask-composite-2d）。 */
    @Test
    void compositeAndMode() {
        String layers = "rect{mask-image:url(a.svg),url(a.svg);mask-repeat:no-repeat;mask-position:0 0,25px 25px;mask-composite:";
        Pixmap intersect = draw(rect("width='100' height='100'"), layers + "intersect}", IMAGES, 200, 200);
        painted(intersect, 35, 35);
        clear(intersect, 10, 10);
        clear(intersect, 60, 60);
        Pixmap exclude = draw(rect("width='100' height='100'"), layers + "exclude}", IMAGES, 200, 200);
        clear(exclude, 35, 35);
        painted(exclude, 10, 10);
        painted(exclude, 60, 60);
        Pixmap subtract = draw(rect("width='100' height='100'"), layers + "subtract}", IMAGES, 200, 200);
        painted(subtract, 10, 10); // 上の層（0 0）から下の層（25 25）を引く
        clear(subtract, 35, 35);
        clear(subtract, 60, 60);
        Pixmap luminance = draw(rect("width='100' height='100'"), "rect{mask-image:url(a.svg);mask-mode:luminance}", IMAGES, 200, 200);
        assertTrue((luminance.getStraight(10, 10) >>> 24) < 40, "青の明るさは 0.07 程度");
    }

    /** mask の短縮形は文書の宣言と同じ展開器でロングハンドに開く（以前は値全体を画像の並びとして読んだ）。 */
    @Test
    void maskShorthandExpands() {
        Pixmap p = draw(rect("width='100' height='100'"), "rect{mask:url(a.svg) no-repeat 50px 0}", IMAGES, 200, 200);
        painted(p, 75, 25);
        clear(p, 25, 25);
        clear(p, 75, 75);
    }

    /**
     * 隠した別の {@code <svg>} の {@code <mask>}・勾配・{@code <symbol>} を引く（以前は部分木の id だけを引き、マスクを無いものとして描いた。
     * WPT mask-image-3i）。引いた id は写しが持ち（箱の組み立てが参照の表へ載せる）、引いた要素の内容は署名に入る。
     */
    @Test
    void referencesIntoAnotherSvg() {
        String defs = "<svg width='0' height='0'><mask id='m' x='0' y='0' width='1' height='1'><circle cx='50' cy='50' r='25' fill='white'/></mask>"
                + "<linearGradient id='g'><stop offset='0' stop-color='#008000'/><stop offset='1' stop-color='#008000'/></linearGradient>"
                + "<symbol id='icon'><rect width='10' height='10' fill='green'/></symbol></svg>";
        Pixmap masked = draw(defs + rect("width='100' height='100' mask='url(#m)'"), null, IMAGES, 200, 200);
        painted(masked, 50, 50);
        clear(masked, 10, 10);
        Pixmap gradient = draw(defs + "<svg id='t' width='20' height='20'><rect width='20' height='20' fill='url(#g)'/></svg>", null, IMAGES, 20, 20);
        painted(gradient, 10, 10);
        Pixmap use = draw(defs + "<svg id='t' width='20' height='20'><use href='#icon'/></svg>", null, IMAGES, 20, 20);
        painted(use, 5, 5);
        SvgSnapshot s = snapshot(defs + rect("width='100' height='100' mask='url(#m)'"), null, IMAGES);
        assertArrayEquals(new String[]{"m"}, s.outsideIds());
        SvgSnapshot bigger = snapshot(defs.replace("r='25'", "r='40'") + rect("width='100' height='100' mask='url(#m)'"), null, IMAGES);
        assertNotEquals(s.signature(), bigger.signature(), "引いた要素の内容は署名に入る");
        assertEquals(0, snapshot(rect("width='10' height='10'"), null, IMAGES).outsideIds().length);
    }

    /** 引いた画像の同一性は署名に入り、届く前と後で写しが変わる。文書の外の画像を引く写しは画像の到着で作り直す対象になる。 */
    @Test
    void imageArrivalChangesTheSnapshot() {
        String html = rect("width='100' height='100'");
        String css = "rect{mask-image:url(a.svg),url(a.svg)}";
        SvgSnapshot waiting = snapshot(html, css, url -> null);
        assertTrue(waiting.referencesImages());
        SvgSnapshot arrived = SvgSnapshot.copyOf(byId(HtmlParser.parse(html), "t"), CssParser.parse(css, 800), () -> io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), IMAGES, waiting);
        assertNotSame(waiting, arrived);
        assertNotEquals(waiting.signature(), arrived.signature());
        clear(waiting.render(200, 200, 0xFF000000, null, null), 25, 25);
        painted(arrived.render(200, 200, 0xFF000000, null, null), 25, 25);
        assertFalse(snapshot(rect("width='10' height='10'"), null, IMAGES).referencesImages());
    }

    /** ラスタの画像の層は画素を敷き、ファイルの向き（EXIF）を image-orientation: from-image で直す。 */
    @Test
    void rasterImageLayerUsesTheOrientation() {
        Pixmap tall = new Pixmap(10, 40); // 保存の向きは縦長。向き 6（90° 回す）で横長 40×10
        java.util.Arrays.fill(tall.pixels(), 0xFF0000FF);
        Map<String, SvgSnapshot.Image> images = Map.of("a.png", new SvgSnapshot.Image(null, tall, 6));
        Pixmap turned = draw(rect("width='100' height='100'"), "rect{mask-image:url(a.png);mask-repeat:no-repeat}", images::get, 200, 200);
        painted(turned, 35, 5);
        clear(turned, 5, 25);
        Pixmap stored = draw(rect("width='100' height='100'"), "rect{mask-image:url(a.png);mask-repeat:no-repeat;image-orientation:none}",
                images::get, 200, 200);
        painted(stored, 5, 25);
        clear(stored, 35, 5);
    }

    /**
     * 勾配の層は固有の大きさの無い画像として画像の層と同じく敷き、1 枚のタイルの画素は描き手を呼ぶ側が渡す口が塗る（HTML の箱の層と同じ
     * {@code Gradients#tile}）。以前は勾配の層を数えなかった。口が無ければ描けない画像（層が 1 つだけならマスクしない）。
     */
    @Test
    void gradientLayersAreTiledLikeImages() {
        GradientPainter paint = io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients::tile;
        String half = "linear-gradient(to right, black 50%, transparent 50%)";
        Pixmap whole = snapshot(rect("width='100' height='100'"), "rect{mask-image:" + half + "}", IMAGES).render(200, 200, 0xFF000000, null, paint);
        painted(whole, 25, 50);
        clear(whole, 75, 50);
        Pixmap stripes = snapshot(rect("width='100' height='100'"), "rect{mask-image:" + half + ";mask-size:20px 100%}", IMAGES)
                .render(200, 200, 0xFF000000, null, paint);
        painted(stripes, 5, 50);
        clear(stripes, 15, 50);
        painted(stripes, 85, 50);
        clear(stripes, 95, 50);
        Pixmap placed = snapshot(rect("width='100' height='100'"), "rect{mask-image:linear-gradient(black, black);mask-size:30px 30px;"
                + "mask-repeat:no-repeat;mask-position:center}", IMAGES).render(200, 200, 0xFF000000, null, paint);
        painted(placed, 50, 50);
        clear(placed, 30, 50);
        Pixmap withImage = snapshot(rect("width='100' height='100'"), "rect{mask-image:url(a.svg)," + half + ";mask-repeat:no-repeat;"
                + "mask-composite:intersect}", IMAGES).render(200, 200, 0xFF000000, null, paint);
        painted(withImage, 25, 25);
        clear(withImage, 25, 75);
        clear(withImage, 75, 25);
        Pixmap current = snapshot("<svg id='t' width='100' height='100'><rect width='100' height='100' fill='green' style='color:transparent'/></svg>",
                "rect{mask-image:linear-gradient(currentcolor, currentcolor)}", IMAGES).render(100, 100, 0xFF000000, null, paint);
        clear(current, 50, 50);
        Pixmap radial = snapshot(rect("width='100' height='100'"), "rect{mask-image:radial-gradient(closest-side, black 99%, transparent)}",
                IMAGES).render(200, 200, 0xFF000000, null, paint);
        painted(radial, 50, 50);
        clear(radial, 3, 3);
        painted(snapshot(rect("width='100' height='100'"), "rect{mask-image:" + half + "}", IMAGES).render(200, 200, 0xFF000000, null, null),
                75, 50);
    }

    /** SVG 2 の幾何のプロパティは CSS の宣言（規則・style 属性）が属性より勝つ（以前は属性だけを読み、CSS で大きさを書いた図形を描かなかった）。 */
    @Test
    void geometryPropertiesFromCss() {
        Pixmap p = draw("<svg id='t' width='100' height='100'><rect width='5' height='5' fill='green'/></svg>",
                "rect{width:40px;height:30px;x:10px}", IMAGES, 100, 100);
        painted(p, 20, 10);
        clear(p, 5, 10);
        clear(p, 60, 10);
        Pixmap d = draw("<svg id='t' width='100' height='100'><path fill='green' style='d: path(\"M0 0 H40 V40 Z\")'/></svg>", null, IMAGES, 100, 100);
        painted(d, 30, 5);
        clear(d, 5, 30);
        Pixmap circle = draw("<svg id='t' width='100' height='100'><circle fill='green' style='cx:50px;cy:50px;r:10px'/></svg>", null, IMAGES, 100, 100);
        painted(circle, 50, 50);
        clear(circle, 50, 30);
        clear(draw("<svg id='t' width='100' height='100'><rect width='50' height='50' fill='green' style='width:auto'/></svg>", null, IMAGES, 100, 100),
                10, 10);
    }

    /** 引く先は SVG の要素だけで、{@code <svg>} の祖先を写さない。 */
    @Test
    void outsideTargetsAreSvgElementsOnly() {
        SvgSnapshot s = snapshot("<div id='host'><svg id='t' width='10' height='10'><rect width='10' height='10' fill='url(#host)'/></svg></div>",
                null, IMAGES);
        assertArrayEquals(new String[]{"host"}, s.outsideIds());
        assertEquals(List.of(), s.outside(), "祖先の div は写さない");
    }
}
