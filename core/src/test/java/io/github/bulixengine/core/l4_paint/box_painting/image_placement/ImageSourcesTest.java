package io.github.bulixengine.core.l4_paint.box_painting.image_placement;

import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.LayerPositions;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ImageFitMode;
import io.github.bulixengine.core.l4_paint.paint_item.item_content.ObjectPosition;
import io.github.bulixengine.core.l1_base.media.image_request.ImageChoice;
import io.github.bulixengine.core.l2_document.css.stylesheet.SourceSizes;
import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.*;

/** srcset / sizes（HTML §4.8.4.3）・image-set()（CSS Images 4）の候補選びと object-fit / object-position。 */
class ImageSourcesTest {

    @Test
    void densityDescriptorsPickSmallestAtLeastTheDeviceRatioElseLargest() {
        String set = "a.png, b.png 2x, c.png 3x";
        assertEquals("a.png", SourceSizes.forImg(null, set, null, 800, 600, 1).url());
        assertEquals("b.png", SourceSizes.forImg(null, set, null, 800, 600, 1.5).url());
        assertEquals("b.png", SourceSizes.forImg(null, set, null, 800, 600, 2).url());
        assertEquals("c.png", SourceSizes.forImg(null, set, null, 800, 600, 2.01).url());
        assertEquals("c.png", SourceSizes.forImg(null, set, null, 800, 600, 9).url());
        assertEquals(3, SourceSizes.forImg(null, set, null, 800, 600, 9).density());
    }

    @Test
    void widthDescriptorsDivideBySourceSize() {
        String set = "s.png 320w, m.png 640w, l.png 1280w";
        // sizes 無しは 100vw = 640px
        assertEquals("m.png", SourceSizes.forImg(null, set, null, 640, 480, 1).url());
        assertEquals("l.png", SourceSizes.forImg(null, set, null, 640, 480, 2).url());
        assertEquals(2, SourceSizes.forImg(null, set, null, 640, 480, 2).density());
        // sizes の最初に合う条件
        String sizes = "(max-width: 400px) 320px, (min-width: 401px) 50vw, 100vw";
        assertEquals("s.png", SourceSizes.forImg(null, set, sizes, 400, 300, 1).url());
        assertEquals("m.png", SourceSizes.forImg(null, set, sizes, 1280, 300, 1).url());
    }

    @Test
    void sizesSupportCalcAndMediaCombinations() {
        assertEquals(500, SourceSizes.evaluate("calc(100vw - 100px)", 600, 400), 1e-9);
        assertEquals(200, SourceSizes.evaluate("(min-width: 500px) and (max-width: 800px) 200px, 50px", 600, 400), 1e-9);
        assertEquals(50, SourceSizes.evaluate("(min-width: 500px) and (max-width: 800px) 200px, 50px", 900, 400), 1e-9);
        assertEquals(600, SourceSizes.evaluate("bogus", 600, 400), 1e-9);
    }

    /**
     * BX-330 ④: {@code sizes} の長さは CSS の数式と単位の表、条件は文書の {@code @media} と同じ評価器で読む。以前の写し（空白で切って足し引き
     * するだけの {@code calc()}・px/vw/vh/em/rem だけの単位・幅と高さだけの条件）では、どれも次の候補か {@code 100vw} になった。
     */
    @Test
    void sizesReadLengthsAndConditionsWithTheCssEvaluators() {
        assertEquals(250, SourceSizes.evaluate("calc(50vw*0.5 + 100px)", 600, 400), 1e-9, "空白の無い * と、掛けてから足す");
        assertEquals(300, SourceSizes.evaluate("min(50vw, 400px)", 600, 400), 1e-9, "min()");
        assertEquals(96, SourceSizes.evaluate("72pt", 600, 400), 1e-9, "絶対の長さの pt");
        assertEquals(32, SourceSizes.evaluate("2em", 600, 400), 1e-9, "字の単位は font-size の初期値（16px）が基準");
        assertEquals(120, SourceSizes.evaluate("(orientation: landscape) 120px, 80px", 600, 400), 1e-9, "横長の条件");
        assertEquals(80, SourceSizes.evaluate("(orientation: portrait) 120px, 80px", 600, 400), 1e-9);
        assertEquals(40, SourceSizes.evaluate("(min-width: 30em) 40px, 10px", 600, 400), 1e-9, "条件の em（30em = 480px）");
        assertEquals(10, SourceSizes.evaluate("50%, 10px", 600, 400), 1e-9, "割合は大きさに取らない");
        assertEquals(10, SourceSizes.evaluate("-5px, 10px", 600, 400), 1e-9, "負の長さは取らない");
        assertEquals(0, SourceSizes.evaluate("calc(10px - 50vw)", 600, 400), 1e-9, "式の負は 0 に丸める");
    }

    @Test
    void invalidSrcsetFallsBackToSrc() {
        assertEquals("fallback.png", SourceSizes.forImg("fallback.png", "", null, 100, 100, 1).url());
        assertEquals("fallback.png", SourceSizes.forImg("fallback.png", "x.png 0x, y.png -1x", null, 100, 100, 1).url());
        assertNull(SourceSizes.forImg("", "", null, 100, 100, 1));
    }

    @Test
    void urlsWithCommasKeepTheirDescriptor() {
        ImageChoice s = SourceSizes.forImg(null, "data:image/png;base64,AAA= 2x, b.png 1x", null, 100, 100, 2);
        assertEquals("data:image/png;base64,AAA=", s.url());
    }

    @Test
    void forImgFallsBackToSrc() {
        assertEquals("p.png", SourceSizes.forImg("p.png", null, null, 100, 100, 1).url());
        assertNull(SourceSizes.forImg(null, null, null, 100, 100, 1));
    }

    @Test
    void imageSetPicksByResolution() {
        ImageLayers v = ImageLayers.parse("image-set(url(a.png) 1x, url(\"b.png\") 2x, 'c.png' 192dpi)");
        assertEquals("a.png", v.image(0, 1).url());
        assertEquals("b.png", v.image(0, 1.5).url());
        // 192dpi = 2dppx。同じ密度は先のもの
        assertEquals("b.png", v.image(0, 2).url());
        assertEquals(2, v.image(0, 2).density());
        assertEquals("a.png", ImageLayers.parse("-webkit-image-set(url(a.png) 1x)").image(0, 3).url());
        assertEquals("a.png", ImageLayers.parse(" IMAGE-SET(url(a.png))").image(0, 1).url(), "大文字の関数名も読む");
    }

    /** 候補の画像は勾配・単色でもよく、式の解像度を解き、読めない {@code type()} と 0 の解像度の候補は選ばない（CSS Images 4 §2.3）。 */
    @Test
    void imageSetOptionsAreAnyImage() {
        ImageLayers v = ImageLayers.parse("image-set(linear-gradient(red, blue) 1x, 'b.png' calc(1x * 2))");
        assertNull(v.image(0, 1));
        assertEquals(2, v.gradientOf(0, 1).stops().size());
        assertEquals("b.png", v.image(0, 2).url());
        assertNull(v.gradientOf(0, 2));
        ImageLayers typed = ImageLayers.parse("image-set('a.avif' 1x type('image/unsupported'), 'b.png' type('IMAGE/PNG') 1x)");
        assertEquals("b.png", typed.image(0, 1).url());
        for (String none : new String[]{"image-set('a.png' 0x)", "image-set('a.png' calc(-1 * 1x))", "image-set('a.png' type('image/unsupported'))"}) {
            ImageLayers l = ImageLayers.parse(none);
            assertNull(l.image(0, 1), none);
            assertFalse(l.paints(), none);
        }
    }

    // ------------------------------------------------------------------ ObjectFit

    @Test
    void objectFitSizes() {
        assertArrayEquals(new float[]{100, 50}, ObjectFit.objectSize(ImageFitMode.FILL, 20, 10, 100, 50), 1e-4f);
        assertArrayEquals(new float[]{100, 50}, ObjectFit.objectSize(ImageFitMode.CONTAIN, 20, 10, 100, 100), 1e-4f);
        assertArrayEquals(new float[]{200, 100}, ObjectFit.objectSize(ImageFitMode.COVER, 20, 10, 100, 100), 1e-4f);
        assertArrayEquals(new float[]{20, 10}, ObjectFit.objectSize(ImageFitMode.NONE, 20, 10, 100, 100), 1e-4f);
        assertArrayEquals(new float[]{20, 10}, ObjectFit.objectSize(ImageFitMode.SCALE_DOWN, 20, 10, 100, 100), 1e-4f);
        assertArrayEquals(new float[]{10, 5}, ObjectFit.objectSize(ImageFitMode.SCALE_DOWN, 20, 10, 10, 10), 1e-4f);
    }

    @Test
    void objectPositionDefaultsToCenterAndSupportsKeywordsLengthsAndPercents() {
        ImagePlacement c = ObjectFit.place(ImageFitMode.NONE, null, 20, 10, 100, 100);
        assertEquals(40, c.x(), 1e-4);
        assertEquals(45, c.y(), 1e-4);
        ImagePlacement lt = ObjectFit.place(ImageFitMode.NONE, pos("left top"), 20, 10, 100, 100);
        assertEquals(0, lt.x(), 1e-4);
        assertEquals(0, lt.y(), 1e-4);
        ImagePlacement rb = ObjectFit.place(ImageFitMode.NONE, pos("bottom right"), 20, 10, 100, 100);
        assertEquals(80, rb.x(), 1e-4);
        assertEquals(90, rb.y(), 1e-4);
        ImagePlacement mixed = ObjectFit.place(ImageFitMode.NONE, pos("25% 10px"), 20, 10, 100, 100);
        assertEquals(20, mixed.x(), 1e-4);
        assertEquals(10, mixed.y(), 1e-4);
        ImagePlacement offset = ObjectFit.place(ImageFitMode.NONE, pos("right 5px bottom 3px"), 20, 10, 100, 100);
        assertEquals(75, offset.x(), 1e-4);
        assertEquals(87, offset.y(), 1e-4);
        ImagePlacement cover = ObjectFit.place(ImageFitMode.COVER, pos("left top"), 20, 10, 100, 100);
        assertEquals(0, cover.x(), 1e-4);
        assertEquals(200, cover.w(), 1e-4);
    }

    /**
     * BX-323B ②: {@code object-position} の長さは算出の段で px になり、{@code calc()} は 1 つの値。以前は項目の属性の文字列を置くたびに
     * 空白で区切って読み直し、{@code em} は 16px 固定、{@code calc()}・{@code vw} は読めずに中央へ戻った。
     */
    @Test
    void objectPositionResolvesLengthsAndCalc() {
        ObjectPosition em = ObjectPosition.of(LayerPositions.parse("left 20px top 20px"));
        assertEquals(new ObjectPosition(0, 20, 0, 20), em);
        ImagePlacement calc = ObjectFit.place(ImageFitMode.NONE, ObjectPosition.of(LayerPositions.parse("calc(50% + 5px) 60px")),
                20, 10, 100, 100);
        assertEquals(45, calc.x(), 1e-4, "(100 − 20) × 50% + 5");
        assertEquals(60, calc.y(), 1e-4);
        assertSame(ObjectPosition.CENTER, ObjectPosition.of(LayerPositions.parse("CENTER")), "中央は初期値と同じ値");
        assertSame(ObjectPosition.CENTER, ObjectPosition.of(null));
    }

    private static ObjectPosition pos(String value) {
        return ObjectPosition.of(LayerPositions.parse(value));
    }
}
