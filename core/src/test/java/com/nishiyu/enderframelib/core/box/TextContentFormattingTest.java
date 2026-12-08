package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.text.font.OutlineFontFace;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** M8-6: 双方向の書式文字を箱の木の構築で消さず（行レベルの Bidi の入力）、描画の側で除く。 */
class TextContentFormattingTest {

    @Test
    void bidiFormattingCharactersSurviveBoxTreeConstruction() {
        String s = "a‎b‏c‪d‫e‬f‭g‮h⁦i⁧j⁨k⁩l";
        assertSame(s, TextContent.stripIgnorable(s));
    }

    @Test
    void invisibleNonBidiCharactersAreStillDropped() {
        assertEquals("ab", TextContent.stripIgnorable("a​b"));
        assertEquals("ab", TextContent.stripIgnorable("﻿a⁠b"));
        assertEquals("a‎b", TextContent.stripIgnorable("a‌‎b‍"));
    }

    @Test
    void formattingCharactersHaveNoAdvance() {
        for (int cp : new int[]{0x200E, 0x200F, 0x061C, 0x202A, 0x202B, 0x202C, 0x202D, 0x202E, 0x2066, 0x2067, 0x2068, 0x2069}) {
            assertTrue(OutlineFontFace.isZeroWidth(cp), Integer.toHexString(cp));
        }
        assertFalse(OutlineFontFace.isZeroWidth('a'));
    }
}
