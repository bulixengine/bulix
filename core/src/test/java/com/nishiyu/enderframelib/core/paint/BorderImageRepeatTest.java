package com.nishiyu.enderframelib.core.paint;

import static com.nishiyu.enderframelib.common.TestBoxes.find;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.nishiyu.enderframelib.common.TestBoxes;
import com.nishiyu.enderframelib.core.css.BorderImageRepeat;
import com.nishiyu.enderframelib.core.css.ComputedStyle;
import com.nishiyu.enderframelib.core.paint.BoxDecorations.Rect;
import org.junit.jupiter.api.Test;

import java.util.List;

/**
 * M9-3B: {@code border-image-repeat}（CSS Backgrounds 3 §6.5）を宣言の解析で型にして、辺と中央の区画を並べる。以前は読まずに全ての区画を
 * 伸ばしたので、辺の画像は 1 枚に引き伸ばされた（WPT の css3-border-image-repeat-repeat）。画像 81×81・切り出し 27・枠 18px の箱
 * （内側 144 × 108）で、辺のタイルは 18 × 18。
 */
class BorderImageRepeatTest {
    private static final float[] BORDER = {18, 18, 18, 18};

    private static List<BorderImage.Cell> cells(String repeat, float innerW) {
        ComputedStyle s = find(TestBoxes.layout("<div id=b style='border:18px solid;border-image-source:url(d.png);border-image-slice:27;"
                + "border-image-repeat:" + repeat + "'></div>", 400, 300), "b").style();
        return BorderImage.cells(s, 81, 81, 0, 0, innerW + 36, 144, BORDER, 400, 300);
    }

    /** 上の辺（左上の角の次の区画）。 */
    private static BorderImage.Cell top(List<BorderImage.Cell> cells) {
        return cells.get(1);
    }

    @Test
    void repeatCentresATileAndCutsTheHalvesAtBothEnds() {
        BorderImage.Cell t = top(cells("repeat", 144));
        assertEquals(9, t.nx(), "144 / 18 = 8 枚を中央に揃えると、両端に半分ずつはみ出して 9 枚");
        assertEquals(1, t.ny());
        assertEquals(9f, t.dx(), 1e-4f);
        assertEquals(162f, t.dw(), 1e-4f);
        assertEquals(new Rect(18, 0, 144, 18), t.clip(), "区画からはみ出す半分は区画で切る");
        assertEquals(27, t.sw(), "切り出しは中央の 27 画素");
    }

    @Test
    void roundStretchesTilesToAWholeNumber() {
        BorderImage.Cell t = top(cells("round", 150));
        assertEquals(8, t.nx(), "150 / 18 = 8.33 → 8 枚");
        assertEquals(18f, t.dx(), 1e-4f);
        assertEquals(150f, t.dw(), 1e-4f);
        assertNull(t.clip(), "はみ出さない");
    }

    @Test
    void spaceDistributesTheRemainderAroundTheTiles() {
        List<BorderImage.Cell> c = cells("space", 150);
        // 上の辺は 8 枚を 1 枚ずつ（隙間 = (150 − 144) / 9）
        float gap = 6f / 9f;
        for (int i = 0; i < 8; i++) {
            BorderImage.Cell t = c.get(1 + i);
            assertEquals(18 + gap + i * (18 + gap), t.dx(), 1e-3f, "タイル " + i);
            assertEquals(18f, t.dw(), 1e-4f);
            assertEquals(1, t.nx());
        }
    }

    @Test
    void stretchIsTheDefaultAndTheSecondKeywordIsVertical() {
        BorderImage.Cell t = top(cells("stretch", 144));
        assertEquals(1, t.nx());
        assertEquals(144f, t.dw(), 1e-4f);
        BorderImageRepeat r = BorderImageRepeat.parse("Round SPACE");
        assertEquals(BorderImageRepeat.Mode.ROUND, r.x());
        assertEquals(BorderImageRepeat.Mode.SPACE, r.y());
        assertEquals(BorderImageRepeat.Mode.STRETCH, BorderImageRepeat.parse("repeat bogus").x(), "読めない値は既定値");
        List<BorderImage.Cell> c = cells("stretch repeat", 144);
        BorderImage.Cell left = c.get(3);
        assertEquals(1, left.nx());
        assertEquals(7, left.ny(), "左の辺は縦に並べる（108 / 18 = 6 枚分を中央に揃え、両端に半分ずつはみ出して 7 枚）");
        assertEquals(9f, left.dy(), 1e-4f);
        assertEquals(new Rect(0, 18, 18, 108), left.clip());
    }
}
