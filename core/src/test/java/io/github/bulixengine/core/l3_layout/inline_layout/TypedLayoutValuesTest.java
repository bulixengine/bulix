package io.github.bulixengine.core.l3_layout.inline_layout;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.github.bulixengine.core.l1_base.text.text_types.FallbackFontFace;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

/**
 * BX-330 ④（§1.5 ⑧）: レイアウトは {@code border-spacing}・{@code tab-size}・{@code text-wrap} を文字列から読み直さず、群の型付きの値
 * （{@code BorderSpacing}・{@code TabSize}・{@code TextWrap}）を読む。読み直しの写しは空白で切るので式が割れていた。
 */
class TypedLayoutValuesTest {
    private static final float EPS = 0.02f;

    private static LayoutFragment root(String body) {
        return new SpikeView("<html><head><style>body{margin:0;font-size:16px}</style></head><body>" + body + "</body></html>", 800, 600)
                .frame();
    }

    private static float[] at(String body, String id) {
        float[] b = SpikeView.find(root(body), id);
        assertNotNull(b, id);
        return b;
    }

    /** {@code border-spacing: calc(2px + 3px) 4px} は横 5・縦 4（以前は空白で切って {@code calc(2px} と {@code +} を読み、両方 0）。 */
    @Test
    void borderSpacingKeepsACalcWithSpaces() {
        String row = "<tr><td id=a style='width:30px;height:10px;padding:0'></td><td id=b style='width:30px;height:10px;padding:0'></td></tr>";
        String table = "<table style='border-spacing:calc(2px + 3px) 4px'>" + row + "</table>";
        assertArrayEquals(new float[]{5, 4, 30, 10}, at(table, "a"), EPS);
        assertArrayEquals(new float[]{40, 4, 30, 10}, at(table, "b"), EPS);
    }

    /** {@code tab-size: calc(2 * 2)} は空白 4 つ分（以前は長さとして読み、数の式は 0 になった）。 */
    @Test
    void tabSizeTakesANumericCalc() {
        LayoutFragment f = InlineTextTest.frag(root("<div id=t style=\"white-space:pre;tab-size:calc(2 * 2)\">a\tb</div>"), "t");
        assertNotNull(f);
        var font = f.lines[0].pieces()[0].text().style.facts.fontStyle;
        float space = FallbackFontFace.INSTANCE.advance(" ", font);
        assertEquals(InlineFlow.tabStop(FallbackFontFace.INSTANCE.advance("a", font), 4 * space, space), f.lines[0].pieces()[1].x(), EPS);
    }
}
