package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.text.font.OutlineFontFace;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BX-308: 双方向の書式文字を箱の木の構築で消さず（行レベルの Bidi の入力）、描画の側で除く。 */
class TextContentFormattingTest {

    @Test
    void bidiFormattingCharactersSurviveBoxTreeConstruction() {
        String s = "a\u200Eb\u200Fc\u202Ad\u202Be\u202Cf\u202Dg\u202Eh\u2066i\u2067j\u2068k\u2069l";
        assertEquals(s, TextContent.of(s, Style.DEFAULT));
    }

    /**
     * BX-345 ⑰: ゼロ幅の空白（UAX #14 の ZW）・単語結合子（WJ）・ZWNJ・ZWJ・BOM も箱の中身に残す。以前は除いたので、行分割が
     * ZW の後ろの機会・WJ の前後の禁止・ZWJ の結合を見られなかった。幅 0 で描かないのは書体と描画の側（{@link OutlineFontFace#isZeroWidth}）。
     */
    @Test
    void zeroWidthFormatCharactersSurviveBoxTreeConstruction() {
        for (String s : new String[]{"a\u200Bb", "\uFEFFa\u2060b", "a\u200C\u200Eb\u200D"}) {
            assertEquals(s, TextContent.of(s, Style.DEFAULT));
        }
        for (int cp : new int[]{0x200B, 0x200C, 0x200D, 0x2060, 0xFEFF}) {
            assertTrue(OutlineFontFace.isZeroWidth(cp), Integer.toHexString(cp));
        }
    }

    @Test
    void formattingCharactersHaveNoAdvance() {
        for (int cp : new int[]{0x200E, 0x200F, 0x061C, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066, 0x2067, 0x2068, 0x2069}) {
            assertTrue(OutlineFontFace.isZeroWidth(cp), Integer.toHexString(cp));
        }
        assertFalse(OutlineFontFace.isZeroWidth('a'));
    }
}
