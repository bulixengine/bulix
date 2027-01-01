package io.github.bulixengine.core.l5_host.engine_context;

import io.github.bulixengine.core.l5_host.engine_context.EngineContext;
import io.github.bulixengine.core.l2_document.css.property_values.color.ColorParser;
import io.github.bulixengine.core.l2_document.dom.BindingHooks;
import io.github.bulixengine.core.l4_paint.box_painting.image_placement.ItemFonts;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l4_paint.paint_item.ElementType;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.CanvasRenderingContext2D;
import io.github.bulixengine.core.l1_base.raster.canvas_2d.ColorSyntax;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;
import io.github.bulixengine.test_support.page_samples.TestItem;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** 7 層の逆方向参照を解消するために入れた継ぎ目（SPI・移設）が、元の挙動のまま繋がっていることを固定する。 */
class LayerInversionSeamsTest {

    @Test
    void colorSyntaxIsDiscoveredAndMatchesColorParser() {
        ColorSyntax s = ColorSyntax.get();
        for (String c : new String[] {"red", "#ff000080", "rgb(1, 2, 3)", "hsl(120 50% 50%)", "oklch(0.7 0.1 150)"}) {
            assertTrue(s.isColor(c), c);
            assertEquals(ColorParser.parseColor(c), s.parseColor(c), c);
        }
        assertFalse(s.isColor("not-a-color"));
        assertFalse(s.isColor(null));
    }

    @Test
    void canvasStillParsesCssColorsThroughTheSeam() {
        CanvasRenderingContext2D c = new CanvasRenderingContext2D(4, 4);
        c.fillStyle("#00ff00");
        c.fillRect(0, 0, 4, 4);
        byte[] px = c.getImageData(1, 1, 1, 1).data();
        assertEquals(0, px[0] & 0xFF);
        assertEquals(255, px[1] & 0xFF);
        assertEquals(0, px[2] & 0xFF);
        assertEquals(255, px[3] & 0xFF);
    }

    @Test
    void bindingsReadTranslationThroughHooksOfTheCurrentContext() throws Exception {
        EngineContext ctx = new EngineContext();
        ctx.updateHost(h -> h.document(d -> d.withI18nResolver(k -> "T:" + k)));
        // 文脈の外（global）は既定のまま、中だけ差し替わる
        assertNull(BindingHooks.current().i18nResolver());
        assertEquals("T:a.b", EngineContext.callWith(ctx, () -> BindingHooks.current().i18nResolver().apply("a.b")));
        assertSame(ctx.host().document(), EngineContext.callWith(ctx, () -> BindingHooks.current()));
    }

    @Test
    void nothingIsTranslatedWithoutAnInstalledSource() {
        assertNull(BindingHooks.NONE.i18nResolver());
        assertNull(BindingHooks.NONE.i18nFormatter());
    }

    @Test
    void displayItemFontStyleReadsTypedTextProps() {
        TestItem el = TestItem.builder("id", ElementType.TEXT).base("n").bounds(0, 0, 10, 10).text("t")
                .textProps(io.github.bulixengine.core.l4_paint.paint_item.TextProps.font(700, true, 1.5f, "kern=0,liga=0", 100f))
                .anim(null).fit(null).build();
        FontStyle f = ItemFonts.fontStyleFor(el, 12f);
        assertEquals(700, f.weight());
        assertTrue(f.bold());
        assertTrue(f.italic());
        assertEquals(1.5f, f.letterSpacingPx());
        assertFalse(f.kerning(), "kern=0 は詰めない");
        assertEquals("kern=0,liga=0", f.features(), "成形の機能は描く項目の型付きの指定から読む（BX-308 ③）");
        FontStyle d = ItemFonts.fontStyleFor(TestItem.builder("i2", ElementType.TEXT).base("n").bounds(0, 0, 1, 1).text("t")
                .anim(null).fit(null).build(), 10f);
        assertEquals(400, d.weight());
        assertFalse(d.bold());
        assertTrue(d.kerning());
    }
}
