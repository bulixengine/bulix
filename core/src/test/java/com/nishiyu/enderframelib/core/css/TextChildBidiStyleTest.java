package com.nishiyu.enderframelib.core.css;

import com.nishiyu.enderframelib.core.css.model.PropertyKeywords.UnicodeBidi;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

/** M8-6: 文字の節のスタイルが親の {@code unicode-bidi} を持つ（描画の並べ替えが読む）。normal なら共有の初期値。 */
class TextChildBidiStyleTest {

    @Test
    void textChildOfANormalParentKeepsTheSharedDefaultRare() {
        Style t = Style.forTextChild(Style.DEFAULT);
        assertSame(Style.DEFAULT, t);
    }

    @Test
    void textChildCarriesTheParentsBidiOverride() {
        Style parent = Style.ofMap(java.util.Map.of("unicode-bidi", "bidi-override", "direction", "rtl"));
        Style t = Style.forTextChild(parent);
        assertEquals(UnicodeBidi.BIDI_OVERRIDE, t.rare.unicodeBidi);
    }

    @Test
    void previousTextStyleIsNotReusedWhenTheParentBidiChanges() {
        Style over = Style.ofMap(java.util.Map.of("unicode-bidi", "bidi-override"));
        Style plain = Style.ofMap(java.util.Map.of("color", "red"));
        Style t = Style.forTextChild(over);
        Style again = Style.forTextChild(plain, t);
        assertNotSame(t, again);
        assertSame(RareStyle.DEFAULT, again.rare);
    }
}
