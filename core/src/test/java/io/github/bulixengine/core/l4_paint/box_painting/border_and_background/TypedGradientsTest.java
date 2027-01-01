package io.github.bulixengine.core.l4_paint.box_painting.border_and_background;

import static io.github.bulixengine.test_support.page_samples.TestBoxes.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Gradients;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.CssGradient;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.Gradient;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.ImageLayers;
import io.github.bulixengine.core.l4_paint.box_painting.border_and_background.BoxDecorations.Rect;
import io.github.bulixengine.core.l4_paint.software_renderer.SoftwareRenderBackend;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

/**
 * BX-323B ②: 背景・マスクの層のグラデーションは宣言を読むときに 1 回だけ型にし（{@link CssGradient}。{@link ImageLayers} が層ごとに持つ）、描画は
 * 箱の寸法で停止点の位置・半径・中心を解くだけ。以前は描画が層の書き方の {@code currentcolor} を要素の色に置き換えた文字列を読み（プロセスに
 * 1 つの表 {@code Gradients#PARSE_CACHE} に覚えた）、位置・半径・中心を描くたびに文字列から読み直していた。
 */
class TypedGradientsTest {
    @Test
    void gradientsAreReadOnceWithTheDeclaration() {
        ImageLayers l = ImageLayers.parse("url(a.png), radial-gradient(circle 10px at right 5px bottom 20%, red, blue), -webkit-linear-gradient(red, blue)");
        assertNull(l.gradientOf(0, 1.0), "画像の層は勾配を持たない");
        CssGradient.RadialGradient r = assertInstanceOf(CssGradient.RadialGradient.class, l.gradientOf(1, 1.0));
        assertSame(r, l.gradientOf(1, 1.0), "層の勾配は読んだ 1 つ");
        assertTrue(r.circle());
        assertNull(r.extent(), "明示した半径");
        assertEquals(10f, r.radii(100, 60)[1], 1e-4f, "円は縦も同じ半径");
        assertEquals(ImageLayers.Kind.LINEAR_GRADIENT, l.kind(2), "古い書き方も勾配の層として数える");
        assertNull(l.gradientOf(2, 1.0), "-webkit- の古い書き方は読まない（以前と同じ）");

        BoxDecorations.BackgroundLayer a = layer("background:linear-gradient(red, blue), linear-gradient(lime, red)");
        BoxDecorations.BackgroundLayer b = layer("background:linear-gradient(red, blue), linear-gradient(lime, red)");
        assertInstanceOf(CssGradient.LinearGradient.class, a.gradient());
        assertEquals(a.gradient(), b.gradient());
    }

    @Test
    void keywordsAndFunctionNamesIgnoreCase() {
        Gradient lower = CssGradient.parse("radial-gradient(circle closest-side at right 10px top 20%, red, blue 40%)");
        Gradient upper = CssGradient.parse("RADIAL-GRADIENT(CIRCLE Closest-Side AT RIGHT 10PX TOP 20%, RED, BLUE 40%)");
        Rect tile = new Rect(0, 0, 100, 60);
        assertEquals(Gradients.shaderGradient(lower, tile.x(), tile.y(), tile.w(), tile.h()), Gradients.shaderGradient(upper, tile.x(), tile.y(), tile.w(), tile.h()));
        assertNull(CssGradient.parse("radial-gradient(at, red, blue)"), "at の後ろに位置が無ければ無効");
    }

    /** 中心は {@code <position>}（辺からのずれ・{@code calc()}）をタイルの大きさで解く。以前は語の並びを描くたびに読み直した。 */
    @Test
    void centersAndRadiiResolveAgainstTheTile() {
        Rect tile = new Rect(10, 20, 100, 60);
        CssGradient.RadialGradient r = (CssGradient.RadialGradient) CssGradient.parse(
                "radial-gradient(20% 25% at right 20px top calc(10% + 3px), red, blue)");
        float[] c = Gradients.resolveCenter(r.center(), tile.x(), tile.y(), tile.w(), tile.h());
        assertEquals(10 + 80, c[0], 1e-4f, "右から 20px");
        assertEquals(20 + 9, c[1], 1e-4f, "上から 10% + 3px");
        float[] radii = Gradients.radialRadii(r, tile.x(), tile.y(), tile.w(), tile.h(), c[0], c[1]);
        assertEquals(20f, radii[0], 1e-4f, "横の % は幅に対する");
        assertEquals(15f, radii[1], 1e-4f, "縦の % は高さに対する");

        CssGradient.ConicGradient conic = (CssGradient.ConicGradient) CssGradient.parse("conic-gradient(at bottom, red, blue)");
        float[] bottom = Gradients.resolveCenter(conic.center(), tile.x(), tile.y(), tile.w(), tile.h());
        assertEquals(60f, bottom[0], 1e-4f);
        assertEquals(80f, bottom[1], 1e-4f);
    }

    @Test
    void stopPositionsAreCompiledLengthsAndAngles() {
        Gradient g = CssGradient.parse("linear-gradient(90deg, red calc(50% - 10px), 20px, blue 0, lime 80px)");
        Gradients.ResolvedStops s = Gradients.resolveStops(g.stops(), 100, 0xFF000000);
        assertEquals(0.40f, s.positions()[0], 1e-5f, "calc(50% − 10px) は線の長さ 100px で 40px");
        assertEquals(0.40f, s.positions()[1], 1e-5f, "0 は前の停止点へ揃える");
        assertEquals(0.80f, s.positions()[2], 1e-5f, "80px");
        assertEquals(0.40f, s.hints()[0], 1e-5f, "20px のヒントは区間 [0.4, 0.4] の中へ収める");

        Gradient conic = CssGradient.parse("conic-gradient(red calc(45deg + 45deg), blue 0.5turn, lime 75%)");
        Gradients.ResolvedStops a = Gradients.resolveStops(conic.stops(), 1, 0xFF000000);
        assertEquals(0.25f, a.positions()[0], 1e-5f, "角度の式は読むときに割合へ");
        assertEquals(0.50f, a.positions()[1], 1e-5f);
        assertEquals(0.75f, a.positions()[2], 1e-5f);
    }

    /** 素の {@code currentcolor} の停止点は描く要素の {@code color}。同じ宣言でも要素ごとに違う色になる。 */
    @Test
    void currentColorStopsTakeEachElementsColor() {
        Gradient g = CssGradient.parse("linear-gradient(CurrentColor, currentcolor)");
        assertTrue(g.stops().getFirst().currentColor());
        int[] px = render("<style>html,body{margin:0;background:#fff}div{position:absolute;top:0;width:40px;height:40px;"
                + "background:linear-gradient(currentcolor, currentcolor)}</style>"
                + "<div style='left:0;color:rgb(255,0,0)'></div><div style='left:50px;color:rgb(0,0,255)'></div>");
        assertEquals(0xFFFF0000, px[20 * 200 + 20], "赤の要素");
        assertEquals(0xFF0000FF, px[20 * 200 + 70], "青の要素");
    }

    private static BoxDecorations.BackgroundLayer layer(String style) {
        TestBoxes.Box b = find(TestBoxes.layout("<div id=b style='width:100px;height:60px;" + style + "'></div>", 400, 300), "b");
        return BoxDecorations.layersView(b.style(), 1.0).getFirst();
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
