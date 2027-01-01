package io.github.bulixengine.core.l4_paint.box_painting.border_and_background;

import static io.github.bulixengine.test_support.page_samples.TestBoxes.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.BorderImageEdges;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * BX-323B ②: {@code border-image-slice}・{@code border-image-width}・{@code border-image-outset} は宣言を読むときに 4 辺まで型にし
 * （{@link BorderImageEdges}）、描画は辺の px を解くだけ。以前は描画が算出値を空白で区切って語の末尾で長さを読み直し、{@code calc()} は 3 語に
 * 割れて枠の太さに戻り、{@code rem} は 16px 固定、{@code border-image-outset} は読まなかった。画像 81×81・枠 18px の箱で確かめる。
 */
class BorderImageEdgesTest {
    private static final float[] BORDER = {18, 18, 18, 18};

    private static List<BorderImage.Cell> cells(String style, float w, float h) {
        ComputedStyle s = find(TestBoxes.layout("<html style='font-size:20px'><div id=b style='border:18px solid;"
                + "border-image-source:url(d.png);border-image-slice:27;" + style + "'></div>", 400, 300), "b").style();
        return BorderImage.cells(s, 81, 81, 0, 0, w, h, BORDER);
    }

    @Test
    void edgesExpandOneToFourValuesAndKeepTheirKinds() {
        BorderImageEdges e = BorderImageEdges.parse("10% 2 AUTO 3px");
        assertEquals(BorderImageEdges.Kind.PERCENT, e.edge(0).kind());
        assertEquals(BorderImageEdges.Kind.NUMBER, e.edge(1).kind());
        assertEquals(BorderImageEdges.Kind.AUTO, e.edge(2).kind());
        assertEquals(BorderImageEdges.Kind.LENGTH, e.edge(3).kind());
        BorderImageEdges two = BorderImageEdges.parse("1 calc(5px + 10%)");
        assertEquals(two.edge(1), two.edge(3), "2 値の右は左にも");
        assertEquals(15f, two.edge(1).resolve(18, 100, 0), 1e-4f, "calc() は 1 つの値");
        BorderImageEdges fill = BorderImageEdges.parse("FILL 27");
        assertTrue(fill.fill(), "fill は前にも書ける（大文字も）");
        assertEquals(27f, fill.edge(2).resolve(1, 81, 0), 1e-4f);
        assertSame(BorderImageEdges.WIDTH, BorderImageEdges.or(BorderImageEdges.parse("1 bogus"), BorderImageEdges.WIDTH), "読めない値は既定値");
    }

    /** 幅の {@code calc()} は 1 つの値（以前は空白で 3 語に割れて枠の太さ 18px に戻った）、{@code rem} は根の字の大きさ。 */
    @Test
    void widthsResolveCalcAndRootEm() {
        BorderImage.Cell tl = cells("border-image-width:calc(10% + 2px) 1rem", 180, 140).getFirst();
        assertEquals(16f, tl.dh(), 1e-3f, "上は 140 の 10% + 2px");
        assertEquals(20f, tl.dw(), 1e-3f, "左は 1rem = 根の字の大きさ 20px");
    }

    /** {@code border-image-outset} は枠の画像の領域を枠線ボックスの外へ広げる（数は枠線の太さの倍数）。以前は読まなかった。 */
    @Test
    void outsetGrowsTheBorderImageArea() {
        List<BorderImage.Cell> plain = cells("", 180, 144);
        assertEquals(0f, plain.getFirst().dx(), 1e-4f);
        List<BorderImage.Cell> c = cells("border-image-outset:1 5px", 180, 144);
        BorderImage.Cell tl = c.getFirst();
        assertEquals(-5f, tl.dx(), 1e-4f, "左右は 5px");
        assertEquals(-18f, tl.dy(), 1e-4f, "上下は枠の太さ 1 つ分");
        BorderImage.Cell br = c.getLast();
        assertEquals(185f, br.dx() + br.dw(), 1e-4f);
        assertEquals(162f, br.dy() + br.dh(), 1e-4f);
        assertFalse(c.stream().anyMatch(x -> x.sw() == 27 && x.sh() == 27 && x.sx() == 27 && x.sy() == 27), "fill の無い中央は描かない");
    }
}
