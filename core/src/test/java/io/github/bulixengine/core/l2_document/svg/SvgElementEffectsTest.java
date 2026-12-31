package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.raster.vector_path.Matrix2D;
import io.github.bulixengine.core.l1_base.raster.Pixmap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SVG の要素に掛けた {@code clip-path}（基本図形と {@code <clipPath>}）と {@code mask}（{@code <mask>}）を画素で確かめる（BX-323B ②。
 * {@link SvgEffects}）。期待値は CSS Masking 1 §5〜§7 の意味による（WPT の {@code clip-path-svg-content}・{@code clip-path-shape-svg-*}・
 * {@code svg-clip-path-*}・{@code mask-nested-clip-path-*}・{@code mask-image-3h} と同じ形）。
 */
class SvgElementEffectsTest {
    private static final int GREEN = 0xFF008000;

    private static Pixmap draw(String svg, int w, int h) {
        SvgImage img = SvgImage.parse(svg);
        assertNotNull(img, "svg が見つからない: " + svg);
        return img.rasterize(w, h, 0xFF000000, null, null);
    }

    private static void painted(Pixmap p, int x, int y) {
        assertEquals(GREEN, p.getStraight(x, y), "(" + x + ", " + y + ") は塗る");
    }

    private static void clear(Pixmap p, int x, int y) {
        assertEquals(0, p.getStraight(x, y) >>> 24, "(" + x + ", " + y + ") は切る");
    }

    /** 基本図形の参照の箱は要素の fill-box（利用者空間の境界の箱）。円の半径の % は箱の √((w²+h²)/2) に対して。 */
    @Test
    void basicShapeUsesTheElementsBoundingBox() {
        Pixmap p = draw("<svg width='200' height='200'><rect x='30' y='30' width='100' height='100' fill='green'"
                + " style='clip-path: circle(50%)'/></svg>", 200, 200);
        painted(p, 80, 80);
        painted(p, 80, 32);   // 箱の上の辺の中央（半径 70.7 の円の内側）
        clear(p, 33, 33);      // 箱の角は円の外
        Pixmap fixed = draw("<svg width='300' height='300'><rect x='200' y='0' width='100' height='100' fill='green'"
                + " style='clip-path: inset(10px 20px 30px 40px)'/></svg>", 300, 300);
        painted(fixed, 245, 15);
        clear(fixed, 235, 15); // 左の 40px は切る（箱の x=200 から測る）
        clear(fixed, 285, 15);
        clear(fixed, 245, 75);
    }

    /** 既定の参照の箱は stroke-box、view-box は最も近いビューポートを要素の利用者空間（変換の後）に置いた箱。 */
    @Test
    void strokeBoxAndViewBox() {
        Pixmap stroke = draw("<svg width='100' height='100'><rect x='10' y='10' width='80' height='80' fill='green' stroke='green'"
                + " stroke-width='20' style='clip-path: inset(0)'/></svg>", 100, 100);
        painted(stroke, 2, 50); // 線の外側の半分も stroke-box の内側
        Pixmap fill = draw("<svg width='100' height='100'><rect x='10' y='10' width='80' height='80' fill='green' stroke='green'"
                + " stroke-width='20' style='clip-path: inset(0) fill-box'/></svg>", 100, 100);
        clear(fill, 5, 50);
        painted(fill, 12, 50);
        Pixmap view = draw("<svg width='400' height='400'><rect width='200' height='200' transform='scale(2)' fill='green'"
                + " style='clip-path: inset(0 300px 0 0) view-box'/></svg>", 400, 400);
        painted(view, 190, 100); // 利用者空間の x < 100 = 画素の x < 200
        clear(view, 210, 100);
    }

    /** {@code <clipPath>} 自身の {@code clip-path} は参照する要素の座標で重ねて掛ける（入れ子も）。 */
    @Test
    void clipPathOnTheClipPathIntersects() {
        Pixmap p = draw("<svg width='200' height='200'><clipPath id='c2'><rect x='50' y='50' width='100' height='100'/></clipPath>"
                + "<clipPath id='c1' clip-path='url(#c2)'><circle cx='100' cy='100' r='100'/></clipPath>"
                + "<rect width='200' height='200' fill='green' clip-path='url(#c1)'/></svg>", 200, 200);
        painted(p, 60, 60);
        clear(p, 30, 100); // 円の内側だが c2 の外
        Pixmap bbox = draw("<svg width='200' height='200'><clipPath id='c2'><rect x='50' y='50' width='150' height='150'/></clipPath>"
                + "<clipPath id='c1' clipPathUnits='objectBoundingBox' clip-path='url(#c2)'><rect width='0.75' height='0.75'/></clipPath>"
                + "<rect width='200' height='200' fill='green' clip-path='url(#c1)'/></svg>", 200, 200);
        painted(bbox, 100, 100);
        clear(bbox, 40, 100);  // c2（利用者空間）の外
        clear(bbox, 160, 100); // c1（箱の 0.75）の外
    }

    /** 子ごとの {@code clip-path} は子の形を切ってから和を取る。 */
    @Test
    void childClipPathsClipEachChildBeforeTheUnion() {
        Pixmap p = draw("<svg width='200' height='200'><clipPath id='a'><rect x='0' y='0' width='100' height='200'/></clipPath>"
                + "<clipPath id='b'><rect x='100' y='0' width='100' height='100'/></clipPath>"
                + "<clipPath id='c'><circle cx='100' cy='100' r='75' clip-path='url(#a)'/><circle cx='100' cy='100' r='75' clip-path='url(#b)'/></clipPath>"
                + "<rect width='200' height='200' fill='green' clip-path='url(#c)'/></svg>", 200, 200);
        painted(p, 60, 140);  // 左の半円
        painted(p, 140, 60);  // 右上の四分円
        clear(p, 140, 140);   // 右下は a・b のどちらでも切られる
        clear(p, 10, 10);
    }

    /** {@code <clipPath>} の CSS の {@code transform}（単位つき）と、図形を指す {@code <use>} の子。 */
    @Test
    void cssTransformOnClipPathAndUseChild() {
        Pixmap p = draw("<svg width='200' height='200'><clipPath id='c' style='transform: scale(10) translate(5px, 5px);'>"
                + "<rect width='10' height='10'/></clipPath><rect width='200' height='200' fill='green' clip-path='url(#c)'/></svg>", 200, 200);
        painted(p, 100, 100);
        clear(p, 40, 100);
        clear(p, 160, 100);
        Pixmap use = draw("<svg width='200' height='200'><defs><rect id='r' x='50' y='50' width='150' height='150'/></defs>"
                + "<clipPath id='c2'><rect width='150' height='150'/></clipPath>"
                + "<clipPath id='c1' clip-path='url(#c2)'><use href='#r'/></clipPath>"
                + "<rect width='200' height='200' fill='green' clip-path='url(#c1)'/></svg>", 200, 200);
        painted(use, 100, 100);
        clear(use, 40, 100);
        clear(use, 170, 100);
    }

    /** {@code <clipPath>} の中の {@code g} は形にならない（中身は図形・文字・use だけ）。塗りの色と線は使わず、clip-rule で塗る。 */
    @Test
    void clipPathContentRules() {
        Pixmap g = draw("<svg width='100' height='100'><clipPath id='c'><g><rect width='100' height='100'/></g></clipPath>"
                + "<rect width='100' height='100' fill='green' clip-path='url(#c)'/></svg>", 100, 100);
        clear(g, 50, 50);
        Pixmap rule = draw("<svg width='200' height='200'><clipPath id='c'><polygon fill='none' stroke='red' stroke-width='40'"
                + " points='0 0, 200 0, 200 200, 0 200, 0 50, 150 50, 150 150, 50 150, 50 50, 0 50' clip-rule='evenodd'/></clipPath>"
                + "<rect width='200' height='200' fill='green' clip-path='url(#c)'/></svg>", 200, 200);
        painted(rule, 25, 100);
        clear(rule, 100, 100); // evenodd の穴
    }

    /** 参照が輪になれば、輪を閉じる参照を無いものとして扱う（WPT {@code clip-path-recursion-002}。子の形では切る）。 */
    @Test
    void referenceCycleDropsTheClosingReference() {
        Pixmap p = draw("<svg width='200' height='200'><clipPath id='a'><rect x='50' width='50' height='50' clip-path='url(#a)'/></clipPath>"
                + "<rect x='50' width='100' height='100' fill='green' clip-path='url(#a)'/></svg>", 200, 200);
        painted(p, 75, 25);
        clear(p, 125, 25);
        clear(p, 75, 75);
    }

    /** {@code objectBoundingBox} の中身の長さの割合は実際のビューポートに対して解く（WPT {@code clip-path-objectboundingbox-002}）。 */
    @Test
    void objectBoundingBoxPercentagesUseTheViewport() {
        Pixmap p = draw("<svg width='400' height='400'><clipPath id='c' clipPathUnits='objectBoundingBox'>"
                + "<rect x='0.0625%' y='0.0625%' width='0.125%' height='0.125%'/></clipPath>"
                + "<rect width='200' height='200' fill='green' clip-path='url(#c)'/></svg>", 400, 400);
        painted(p, 100, 100);
        clear(p, 40, 100);
        clear(p, 160, 100);
    }

    /** {@code transform} 属性は単位を許さず（誤りは変換しない）、{@code style} の CSS の値が無効なら属性へ戻る。 */
    @Test
    void transformAttributeAndCssFallback() {
        Pixmap units = draw("<svg width='100' height='100'><rect width='50' height='50' fill='green' transform='translate(50px 50px)'/></svg>", 100, 100);
        painted(units, 25, 25);
        clear(units, 75, 75);
        Pixmap fallback = draw("<svg width='100' height='100'><rect width='50' height='50' fill='green' style='transform: scale(invalid)'"
                + " transform='translate(50 50)'/></svg>", 100, 100);
        painted(fallback, 75, 75);
        Pixmap css = draw("<svg width='100' height='100'><rect width='50' height='50' fill='green' style='transform: translate(50px, 50px)'"
                + " transform='translate(10 10)'/></svg>", 100, 100);
        painted(css, 75, 75);
        clear(css, 25, 25);
    }

    /** {@code mask}: 領域（既定は箱の −10%・120%）の中に描いた中身の明るさ × 不透明度。{@code mask-type: alpha} は不透明度。 */
    @Test
    void maskUsesLuminanceInsideTheRegion() {
        Pixmap p = draw("<svg width='200' height='100'><mask id='m'><rect width='100' height='100' fill='white'/>"
                + "<rect x='100' width='100' height='100' fill='black'/></mask>"
                + "<rect width='200' height='100' fill='green' mask='url(#m)'/></svg>", 200, 100);
        painted(p, 50, 50);
        clear(p, 150, 50);
        Pixmap alpha = draw("<svg width='200' height='100'><mask id='m' style='mask-type: alpha'><rect width='200' height='100' fill='black'/></mask>"
                + "<rect width='200' height='100' fill='green' mask='url(#m)'/></svg>", 200, 100);
        painted(alpha, 150, 50); // 黒でも不透明なら通す
        Pixmap region = draw("<svg width='200' height='100'><mask id='m' x='0' y='0' width='0.5' height='1'>"
                + "<rect width='200' height='100' fill='white'/></mask>"
                + "<rect width='200' height='100' fill='green' style='mask-image: url(#m)'/></svg>", 200, 100);
        painted(region, 50, 50);
        clear(region, 150, 50); // 領域の外
    }

    /** {@code <mask>} の中身の要素の基本図形の {@code clip-path}（WPT {@code mask-image-3h}）と、マスクの中身の {@code <clipPath>}。 */
    @Test
    void clipPathInsideMaskContent() {
        Pixmap p = draw("<svg width='100' height='100'><mask id='m' x='0' y='0' width='1' height='1'>"
                + "<rect x='25' y='25' width='50' height='50' fill='white' clip-path='circle(50% at 50% 50%)'/></mask>"
                + "<rect width='100' height='100' fill='green' mask='url(#m)'/></svg>", 100, 100);
        painted(p, 50, 50);
        clear(p, 27, 27); // 小さな矩形の角は円の外
        clear(p, 10, 50);
    }

    /** 根の {@code svg} の {@code clip-path} 属性は CSS の箱の座標で切る。 */
    @Test
    void rootSvgClipPathAttribute() {
        Pixmap p = draw("<svg width='200' height='200' clip-path='url(#c)'><clipPath id='c'><rect x='50' y='50' width='100' height='100'/></clipPath>"
                + "<rect width='200' height='200' fill='green'/></svg>", 200, 200);
        painted(p, 100, 100);
        clear(p, 20, 20);
    }

    /**
     * 変換の字句: CSS の単位（px・in・deg・turn）と大文字・小文字を問わない関数名。CSS の移動の割合は参照の箱（既定は view-box）に対して読み、単位の
     * 無い角度は無効で属性へ戻る。
     */
    @Test
    void transformSyntax() {
        assertEquals(10, transform("translate(10px, 5px)", null).e(), 1e-9);
        assertEquals(96, transform("translateX(1in)", null).e(), 1e-9);
        assertEquals(-1, transform("rotate(0.5turn)", null).a(), 1e-9);
        assertEquals(Math.tan(Math.toRadians(30)), transform("skewx(30deg)", null).c(), 1e-9);
        assertEquals(100, transform("translate(50%)", "translate(7)").e(), 1e-9); // 箱 200×100 の幅の半分
        assertEquals(25, transform("translate(0, 25%)", null).f(), 1e-9);
        assertEquals(7, transform("rotate(90)", "translate(7)").e(), 1e-9);
        assertNull(transform("none", "translate(7)"));
        assertEquals(3, SvgTransforms.attribute("translate(3,4) skewX(0)").e(), 1e-9);
        assertNull(SvgTransforms.attribute("skewX(45deg)"));
        assertNull(SvgTransforms.attribute("translate(50%)"));
    }

    /** 要素の CSS の {@code transform} が {@code css}、属性が {@code attribute} の変換（参照の箱は 200×100）。 */
    private static Matrix2D transform(String css, String attribute) {
        HtmlNode el = HtmlElement.create("rect");
        if (attribute != null) el.setAttribute("transform", attribute);
        return SvgTransforms.of(el, name -> name.equals("transform") ? css : null, kind -> new double[]{0, 0, 200, 100});
    }
}
