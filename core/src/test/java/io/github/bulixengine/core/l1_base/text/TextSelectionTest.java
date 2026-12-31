package io.github.bulixengine.core.l1_base.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l4_paint.*;
import io.github.bulixengine.core.l1_base.text.*;
import io.github.bulixengine.core.l1_base.text.text_types.*;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.Viewport;
import io.github.bulixengine.core.l3_layout.scroll_and_viewport.LayoutMetrics;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l2_document.css.keyword_types.TextAlign;
import io.github.bulixengine.core.l2_document.css.keyword_types.BorderStyle;

public class TextSelectionTest {

    @Test
    @DisplayName("空の選択モデルの検証")
    void testEmptySelection() {
        TextSelection sel = new TextSelection();
        assertTrue(sel.isEmpty());
        assertEquals("", sel.selectedText());
    }

    @Test
    @DisplayName("ドラッグによるテキスト選択と逆方向選択の検証")
    void testSelectionWithinNode() {
        TextSelection sel = new TextSelection();
        String text = "Hello World, Bulix!";

        // 順方向 (6 -> 11: "World")
        sel.startSelection("txt1", 6);
        sel.updateWithinNode("txt1", 11, text);
        assertFalse(sel.isEmpty());
        assertEquals("World", sel.selectedText());
        assertEquals(6, sel.startOffset());
        assertEquals(11, sel.endOffset());

        // 逆方向 (11 -> 6: "World")
        sel.startSelection("txt1", 11);
        sel.updateWithinNode("txt1", 6, text);
        assertFalse(sel.isEmpty());
        assertEquals("World", sel.selectedText());
        assertEquals(6, sel.startOffset());
        assertEquals(11, sel.endOffset());
    }

    @Test
    @DisplayName("全選択（selectAll）の検証")
    void testSelectAll() {
        TextSelection sel = new TextSelection();
        String text = "Quick brown fox";

        sel.selectAll("txt1", text);
        assertFalse(sel.isEmpty());
        assertEquals("Quick brown fox", sel.selectedText());
        assertEquals(0, sel.startOffset());
        assertEquals(text.length(), sel.endOffset());
    }

    @Test
    @DisplayName("クリア操作（clear）の検証")
    void testClear() {
        TextSelection sel = new TextSelection("txt1", 0, "txt1", 5, "Hello");
        assertFalse(sel.isEmpty());

        sel.clear();
        assertTrue(sel.isEmpty());
        assertEquals("", sel.selectedText());
    }
}
