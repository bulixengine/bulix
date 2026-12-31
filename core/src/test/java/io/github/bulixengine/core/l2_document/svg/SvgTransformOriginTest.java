package io.github.bulixengine.core.l2_document.svg;

import io.github.bulixengine.core.l1_base.raster.Pixmap;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * SVG の要素の {@code transform-origin}・{@code transform-box}・割合の移動・個別の変形プロパティ（BX-323B ②。{@link SvgTransforms#of}）を画素で確かめる。
 * 期待値は CSS Transforms 1 §5・§6.2 と CSS Transforms 2 §5・§9 の意味による（WPT の {@code transform-origin/svg-origin-*}・
 * {@code transform-box/*}・{@code individual-transform/translate-fill-box}・{@code clip-path-svg-child-transform-origin} と同じ形）。以前は原点を常に
 * 利用者空間の 0 0 に置き、割合と個別のプロパティを読まなかった。
 */
class SvgTransformOriginTest {
    private static final int GREEN = 0xFF008000;

    private static Pixmap draw(String svg) {
        SvgImage img = SvgImage.parse(svg);
        assertNotNull(img, "svg が見つからない: " + svg);
        return img.rasterize(200, 200, 0xFF000000, null, null);
    }

    private static void painted(Pixmap p, int x, int y) {
        assertEquals(GREEN, p.getStraight(x, y), "(" + x + ", " + y + ") は塗る");
    }

    private static void clear(Pixmap p, int x, int y) {
        assertEquals(0, p.getStraight(x, y) >>> 24, "(" + x + ", " + y + ") は塗らない");
    }

    /** 提示属性の {@code transform-origin} は単位の無い数を px として読み、{@code transform} 属性にも掛かる（{@code svg-origin-length-006}）。 */
    @Test
    void presentationAttributeOriginAppliesToTheTransformAttribute() {
        Pixmap p = draw("<svg width='200' height='200'><rect x='100' width='100' height='100' fill='green' transform='rotate(90)'"
                + " transform-origin='100 0'/></svg>");
        painted(p, 50, 50); // (100,0) を中心に 90° 回すと x 0〜100・y 0〜100
        clear(p, 150, 50);
        Pixmap px = draw("<svg width='200' height='200'><rect x='100' width='100' height='100' fill='green' transform='rotate(90)'"
                + " transform-origin='100px 0'/></svg>");
        painted(px, 50, 50);
        Pixmap none = draw("<svg width='200' height='200'><rect x='100' width='100' height='100' fill='green' transform='rotate(90)'/></svg>");
        clear(none, 50, 50); // 既定の原点は 0 0（x -100〜0 へ回って見えない）
    }

    /** CSS の値は単位の無い 0 以外の数を読めず、宣言ごと無効にして属性へ戻る。読めれば属性より上。 */
    @Test
    void cssOriginBeatsTheAttributeAndAnInvalidOneFallsBack() {
        Pixmap css = draw("<svg width='200' height='200'><style>rect { transform-origin: 100px 0 }</style>"
                + "<rect x='100' width='100' height='100' fill='green' transform='rotate(90)' transform-origin='0 0'/></svg>");
        painted(css, 50, 50);
        Pixmap invalid = draw("<svg width='200' height='200'><style>rect { transform-origin: 100 0 }</style>"
                + "<rect x='100' width='100' height='100' fill='green' transform='rotate(90)' transform-origin='100 0'/></svg>");
        painted(invalid, 50, 50);
    }

    /** {@code fill-box} の語と割合は要素の境界の箱に対して、片方だけの値のもう片方は {@code center}（{@code svg-origin-relative-length-*}）。 */
    @Test
    void fillBoxKeywordsAndPercentagesUseTheBoundingBox() {
        for (String origin : new String[]{"center", "50%", "50% 50%", "center center", "50", "left 50%", "top left"}) {
            Pixmap p = draw("<svg width='200' height='200'><style>rect { transform-box: fill-box }</style>"
                    + "<rect x='50' y='50' width='100' height='100' fill='green' transform='rotate(90)' transform-origin='" + origin + "'/></svg>");
            boolean center = !origin.contains("left");
            if (center) { // 箱の中心（100,100）で回すと同じ所に重なる
                painted(p, 60, 60);
                painted(p, 140, 140);
            } else if (origin.equals("top left")) { // 箱の左上（50,50）で回すと x -50〜50・y 50〜150
                painted(p, 40, 100);
                clear(p, 60, 100);
            } else { // left 50% = (50,100) で回すと x 0〜100・y 100〜200
                painted(p, 40, 140);
                clear(p, 60, 60);
            }
        }
        Pixmap wrongOrder = draw("<svg width='200' height='200'><style>rect { transform-box: fill-box; transform-origin: top 50% }</style>"
                + "<rect x='50' y='50' width='100' height='100' fill='green' transform='rotate(90)'/></svg>");
        painted(wrongOrder, 40, 100); // 語と割合の入れ替えは誤りなので既定の 0 0（箱の左上）
    }

    /** {@code fill-box} の既定の原点は箱の左上。割合の移動は箱の大きさに対して（{@code transform-box/fill-box-001}）。 */
    @Test
    void fillBoxDefaultOriginAndPercentTranslate() {
        Pixmap rotated = draw("<svg width='200' height='200'><style>rect { transform-box: fill-box; transform: rotate(90deg) }</style>"
                + "<rect x='100' y='100' width='100' height='100' fill='green'/></svg>");
        painted(rotated, 50, 150); // (100,100) を中心に回すと x 0〜100・y 100〜200
        clear(rotated, 150, 150);
        Pixmap moved = draw("<svg width='200' height='200'><style>rect { transform-box: fill-box; transform: translate(50%, -50%) }</style>"
                + "<rect x='50' y='50' width='100' height='100' fill='green'/></svg>");
        painted(moved, 150, 50);
        clear(moved, 75, 125);
    }

    /** {@code view-box}（既定）の割合はビューポートの {@code viewBox} の大きさに対して、入れ子の {@code svg} はその {@code viewBox}。 */
    @Test
    void viewBoxPercentagesUseTheNearestViewport() {
        Pixmap p = draw("<svg width='200' height='200'><style>rect { transform: translate(50%, 0) }</style>"
                + "<rect width='100' height='100' fill='green'/></svg>");
        painted(p, 150, 50);
        clear(p, 50, 50);
        Pixmap nested = draw("<svg width='200' height='200'><svg viewBox='0 0 100 100' width='200' height='200'>"
                + "<rect x='50' y='50' width='50' height='50' fill='green' style='transform: translate(-50%, -50%)'/></svg></svg>");
        painted(nested, 50, 50); // 入れ子の座標で (0,0)〜(50,50) = 画素の 0〜100
        clear(nested, 150, 150);
        // viewBox の無い入れ子の svg もビューポートを作る: 割合は 100×100 に対して（以前は外の 200×200 のまま -100 動いて見えなかった）
        Pixmap noViewBox = draw("<svg width='200' height='200'><svg width='100' height='100'>"
                + "<rect x='50' y='50' width='100' height='100' fill='green' style='transform: translate(-50%, -50%)'/></svg></svg>");
        painted(noViewBox, 75, 75);
        Pixmap percentLength = draw("<svg width='200' height='200'><svg width='100' height='100'>"
                + "<rect width='50%' height='50%' fill='green'/></svg></svg>");
        painted(percentLength, 40, 40);
        clear(percentLength, 60, 60);
    }

    /** {@code stroke-box} は線の太さの半分だけ広げた箱。{@code border-box} は CSS の箱の無い要素では {@code stroke-box}。 */
    @Test
    void strokeBoxIncludesHalfTheStroke() {
        for (String box : new String[]{"stroke-box", "border-box"}) {
            Pixmap p = draw("<svg width='200' height='200'><style>rect { transform-box: " + box + "; transform-origin: 0 0;"
                    + " transform: translate(-50%, 0) }</style>"
                    + "<rect x='100' y='50' width='80' height='80' fill='green' stroke='green' stroke-width='20'/></svg>");
            painted(p, 45, 90); // 箱の幅 100 の半分だけ左へ: 塗りは x 50〜130
            clear(p, 155, 90);
        }
    }

    /** 個別の変形プロパティは {@code transform} の前に translate・rotate・scale の順で掛け、原点はどれにも掛かる。 */
    @Test
    void individualTransformProperties() {
        Pixmap rotate = draw("<svg width='200' height='200'><style>rect { transform-box: fill-box; rotate: 90deg }</style>"
                + "<rect x='100' y='100' width='100' height='100' fill='green'/></svg>");
        painted(rotate, 50, 150);
        Pixmap translate = draw("<svg width='200' height='200'><style>rect { transform-box: fill-box; translate: 50% -50% }</style>"
                + "<rect x='50' y='50' width='100' height='100' fill='green'/></svg>");
        painted(translate, 150, 50);
        Pixmap scale = draw("<svg width='200' height='200'><style>rect { transform-box: fill-box; transform-origin: center; scale: 200% }</style>"
                + "<rect x='75' y='75' width='50' height='50' fill='green'/></svg>");
        painted(scale, 55, 55);
        clear(scale, 45, 45);
        Pixmap ordered = draw("<svg width='200' height='200'><style>rect { transform-box: fill-box; transform-origin: 25% 25%;"
                + " translate: 25% 25%; rotate: 180deg }</style><rect x='25' y='25' width='100' height='100' fill='green'/></svg>");
        painted(ordered, 30, 30); // 原点 (50,50) で回してから (25,25) 動かす: x 0〜100・y 0〜100
        clear(ordered, 110, 110);
        Pixmap textRotate = draw("<svg width='200' height='200'><rect width='100' height='100' fill='green' rotate='90'/></svg>");
        painted(textRotate, 50, 50); // rotate の属性（<text> の字の回転）は変換として読まない
    }

    /** {@code <clipPath>} の子の CSS の変換は子の原点のまわりに掛ける（{@code clip-path-svg-child-transform-origin}）。 */
    @Test
    void clipPathChildRotatesAboutItsOrigin() {
        String svg = "<svg width='200' height='200'><style>#r { transform: rotate(45deg); transform-origin: %s }</style>"
                + "<clipPath id='c'><rect id='r' x='50' y='50' width='100' height='100'/></clipPath>"
                + "<rect width='200' height='200' fill='green' clip-path='url(#c)'/></svg>";
        Pixmap about = draw(svg.formatted("100px 100px"));
        painted(about, 100, 35); // 中心で 45° 回した菱形の上の角（100, 29.3）の内側
        clear(about, 55, 55);    // 元の矩形の角は菱形の外
        Pixmap atZero = draw(svg.formatted("0 0"));
        clear(atZero, 100, 35);
    }

    /** {@code <use>} の変換は原点のまわりに、{@code x}・{@code y} の移動の前に掛ける（{@code clip-path-svg-use-child-transform-origin}）。 */
    @Test
    void useChildRotatesBeforeItsOffset() {
        Pixmap p = draw("<svg width='200' height='200'><style>#u { transform: rotate(90deg); transform-origin: 100px 0 }</style>"
                + "<defs><rect id='r' x='100' width='50' height='50'/></defs><clipPath id='c'><use id='u' href='#r' y='20'/></clipPath>"
                + "<rect width='200' height='200' fill='green' clip-path='url(#c)'/></svg>");
        // 矩形 x 100〜150・y 20〜70 を (100,0) で回すと x 30〜80・y 0〜50
        painted(p, 55, 25);
        clear(p, 125, 45);
        clear(p, 20, 25);
    }

    /**
     * 単位の付いた長さは倍精度のまま使う（BX-399A。{@code svg-origin-length-pt-001}）: {@code 80pt} の矩形を、同じ長さを数で書いた移動と 90° の回転で
     * 元の所へ戻すと、回さない矩形と同じ画素になる。換算を {@code float} で丸めると、辺が 5e-6 px ずれて 1 列の画素が変わる。
     */
    @Test
    void unitLengthsKeepDoublePrecision() {
        assertEquals(320 / 3.0, SvgStyle.root(io.github.bulixengine.core.l2_document.css.style_derivation.SvgContext.image(200, 200, 16, null), java.util.Map.of(), null, 0).length("80pt", 0, 0), 1e-12);
        assertEquals(2 * 40 / 3.0, SvgUnits.length("2em", 0, 0, () -> io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.UnitBasis.of(200, 200, 40 / 3.0, 16)), 1e-12); // 字の大きさ 10pt
        String red = "<rect x='1' y='1' width='104.666666667' height='104.666666667' fill='red'/>";
        Pixmap turned = draw("<svg width='200' height='200'><defs><linearGradient id='g' x2='0%' y2='100%'><stop offset='50%' stop-color='orange'/>"
                + "<stop offset='50%' stop-color='fuchsia'/></linearGradient></defs>" + red
                + "<rect width='80pt' height='80pt' fill='url(#g)' transform='translate(106.666667, 0) rotate(90)' transform-origin='0 0'/></svg>");
        Pixmap plain = draw("<svg width='200' height='200'><defs><linearGradient id='g'><stop offset='50%' stop-color='fuchsia'/>"
                + "<stop offset='50%' stop-color='orange'/></linearGradient></defs><rect width='80pt' height='80pt' fill='url(#g)'/></svg>");
        for (int y = 0; y < 200; y++) for (int x = 0; x < 200; x++)
            assertEquals(Integer.toHexString(plain.getStraight(x, y)), Integer.toHexString(turned.getStraight(x, y)), "(" + x + ", " + y + ")");
    }
}
