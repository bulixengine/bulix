package io.github.bulixengine.core.l4_paint.paint_item.item_content;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** ホストのテクスチャの参照の範囲と有効性（BX-323B ② で文字の形 {@code texture:…} と区切り直しを消した。参照はホストの口が値で返す）。 */
class TextureRefTest {

    @Test
    void regionIsMeasuredInTexturePixels() {
        TextureRef full = new TextureRef(7, 256, 256, 0.25f, 0.5f, 0.5f, 0.75f, true);
        assertEquals(64f, full.regionWidth(), 1e-4);
        assertEquals(64f, full.regionHeight(), 1e-4);
        assertEquals(32f, new TextureRef(42, 32, 16).regionWidth(), 1e-4);
    }

    @Test
    void rejectsInvalidReferences() {
        assertTrue(new TextureRef(5, 4, 4).isValid());
        assertFalse(new TextureRef(0, 4, 4).isValid(), "ハンドル 0 は無効");
        assertFalse(new TextureRef(5, 0, 4).isValid(), "大きさ 0 は無効");
        assertFalse(new TextureRef(5, 4, 4, 0.5f, 0f, 0.5f, 1f, false).isValid(), "空の範囲");
        assertFalse(new TextureRef(5, 4, 4, 0f, 0f, 2f, 1f, false).isValid(), "範囲が 1 を超える");
    }
}
