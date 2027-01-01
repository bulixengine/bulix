package io.github.bulixengine.core.l4_paint.box_painting.border_and_background;

import static io.github.bulixengine.test_support.page_samples.TestBoxes.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.core.l2_document.css.property_values.image_and_gradient.BorderImageRepeat;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l4_paint.paint_item.gradient_paint.Tiling;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * BX-323B: {@code border-image-repeat}（CSS Backgrounds 3 §6.5）を宣言の解析で型にして、辺と中央の区画を並べる。以前は読まずに全ての区画を
 * 伸ばしたので、辺の画像は 1 枚に引き伸ばされた（WPT の css3-border-image-repeat-repeat）。画像 81×81・切り出し 27・枠 18px の箱
 * （内側 144 × 108）で、辺のタイルは 18 × 18。区画は区画の箱の 1 項目で、タイルの並びは敷き詰めの格子（{@link Tiling}。BX-323B ②）。
 */
class BorderImageRepeatTest {
    private static final float[] BORDER = {18, 18, 18, 18};

    private static List<BorderImage.Cell> cells(String repeat, float innerW) {
        ComputedStyle s = find(TestBoxes.layout("<div id=b style='border:18px solid;border-image-source:url(d.png);border-image-slice:27;"
                + "border-image-repeat:" + repeat + "'></div>", 400, 300), "b").style();
        return BorderImage.cells(s, 81, 81, 0, 0, innerW + 36, 144, BORDER);
    }

    /** 上の辺（左上の角の次の区画）。 */
    private static BorderImage.Cell top(List<BorderImage.Cell> cells) {
        return cells.get(1);
    }

    @Test
    void repeatCentresATileAndCutsTheHalvesAtBothEnds() {
        BorderImage.Cell t = top(cells("repeat", 144));
        assertEquals(new Tiling(9f, 0f, 18f, 0f, 18f, 18f), t.tiling(),
                "144 / 18 = 8 枚を中央に揃えると、両端に半分ずつはみ出す（最初のタイルは x = 9。縦には並べない）");
        assertEquals(18f, t.dx(), 1e-4f, "項目は区画の箱（はみ出す半分は箱の外で切れる）");
        assertEquals(144f, t.dw(), 1e-4f);
        assertEquals(27, t.sw(), "切り出しは中央の 27 画素");
    }

    @Test
    void roundStretchesTilesToAWholeNumber() {
        BorderImage.Cell t = top(cells("round", 150));
        assertEquals(150f / 8f, t.tiling().stepX(), 1e-4f, "150 / 18 = 8.33 → 8 枚に伸ばす");
        assertEquals(150f / 8f, t.tiling().w(), 1e-4f, "隙間なし");
        assertEquals(18f, t.tiling().x(), 1e-4f);
        assertEquals(150f, t.dw(), 1e-4f);
    }

    @Test
    void spaceDistributesTheRemainderAroundTheTiles() {
        List<BorderImage.Cell> c = cells("space", 150);
        // 上の辺は 8 枚を隙間を挟んで並べた 1 項目（隙間 = (150 − 144) / 9）。以前は 1 枚ずつの項目で 400 枚で打ち切った
        float gap = 6f / 9f;
        BorderImage.Cell t = top(c);
        assertEquals(18 + gap, t.tiling().x(), 1e-3f, "最初のタイル");
        assertEquals(18 + gap, t.tiling().stepX(), 1e-3f, "間隔はタイルと隙間");
        assertEquals(18f, t.tiling().w(), 1e-4f);
        assertEquals(18f, t.dx(), 1e-4f);
        assertEquals(150f, t.dw(), 1e-4f);
        assertEquals(8, c.size(), "角と辺の 8 区画が 1 項目ずつ（中央は fill のときだけ）");
    }

    @Test
    void stretchIsTheDefaultAndTheSecondKeywordIsVertical() {
        BorderImage.Cell t = top(cells("stretch", 144));
        assertNull(t.tiling(), "区画いっぱいに 1 枚");
        assertEquals(144f, t.dw(), 1e-4f);
        BorderImageRepeat r = BorderImageRepeat.parse("Round SPACE");
        assertEquals(BorderImageRepeat.Mode.ROUND, r.x());
        assertEquals(BorderImageRepeat.Mode.SPACE, r.y());
        assertEquals(BorderImageRepeat.Mode.STRETCH, BorderImageRepeat.parse("repeat bogus").x(), "読めない値は既定値");
        List<BorderImage.Cell> c = cells("stretch repeat", 144);
        BorderImage.Cell left = c.get(3);
        assertEquals(new Tiling(0f, 9f, 0f, 18f, 18f, 18f), left.tiling(),
                "左の辺は縦に並べる（108 / 18 = 6 枚分を中央に揃え、両端に半分ずつはみ出す。最初のタイルは y = 9）");
        assertEquals(18f, left.dy(), 1e-4f);
        assertEquals(108f, left.dh(), 1e-4f);
    }
}
