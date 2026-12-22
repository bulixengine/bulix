package io.github.bulixengine.core.text;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;
import io.github.bulixengine.common.document.Document;
import io.github.bulixengine.core.paint.*;
import io.github.bulixengine.core.text.*;
import io.github.bulixengine.core.text.model.*;
import io.github.bulixengine.common.view.ScrollState;
import io.github.bulixengine.core.layout.model.Viewport;
import io.github.bulixengine.core.layout.model.LayoutMetrics;
import io.github.bulixengine.core.css.model.Overflow;
import io.github.bulixengine.core.css.model.TextAlign;
import io.github.bulixengine.core.css.model.BorderStyle;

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
