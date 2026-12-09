package com.nishiyu.enderframelib.core.paint;

import com.nishiyu.enderframelib.common.TestItem;
import com.nishiyu.enderframelib.common.TestItems;
import com.nishiyu.enderframelib.core.paint.model.ElementType;
import com.nishiyu.enderframelib.core.paint.model.TextProps;
import com.nishiyu.enderframelib.core.text.model.FontStyle;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/**
 * M9-3 ② の前倒し: 文字の指定（太さ・斜体・字間・飾り・影・縁取り）は項目の属性の文字列の辞書ではなく、型付きの {@link TextProps} で運ぶ。
 * 辞書にこれらの鍵が戻らないこと（文字列の往復の再登場）と、値が算出スタイルと一致することを見る。
 */
class TextPropsTypedTest {

    private static final Set<String> RETIRED_KEYS = Set.of("font-weight", "font-style", "letter-spacing", "font-features",
            "font-stretch", "text-decoration", "text-shadow", "text-stroke");

    private static List<TestItem> texts(String style) {
        String html = "<html><body style='margin:0'><p id='p' style='" + style + "'>Hello world</p></body></html>";
        return TestItems.displayList(html, 300, 120).stream().filter(i -> i.type() == ElementType.TEXT).toList();
    }

    @Test
    void declaredTextStyleArrivesAsTypedFields() {
        List<TestItem> items = texts("font:italic 700 20px sans-serif;letter-spacing:2px;text-decoration:underline line-through;"
                + "-webkit-text-stroke:3px #00f;color:#f00");
        assertFalse(items.isEmpty());
        for (TestItem t : items) {
            TextProps p = t.textProps();
            assertNotNull(p, t.text());
            assertEquals(700, p.weight());
            assertTrue(p.bold() && p.italic());
            assertEquals(2f, p.letterSpacing());
            assertTrue(p.underline() && p.lineThrough());
            assertEquals(3f, p.strokeWidth());
            assertEquals(0xFF0000FF, p.strokeArgb());
        }
    }

    @Test
    void currentColorStrokeUsesTheResolvedTextColor() {
        for (TestItem t : texts("font:20px sans-serif;color:#0a0;-webkit-text-stroke:2px currentcolor")) {
            assertEquals(2f, t.textProps().strokeWidth());
            assertEquals(0xFF00AA00, t.textProps().strokeArgb());
        }
    }

    @Test
    void plainTextCarriesNoTextWord() {
        for (TestItem t : texts("font:16px sans-serif")) {
            assertTrue(t.textProps() == null || t.textProps().isDefault(), "既定の指定は語を持たない: " + t.textProps());
            assertFalse(t.textProps() != null && t.textProps().hasStroke());
        }
    }

    @Test
    void typedFieldsReplaceTheStringDictionary() {
        String html = "<html><body style='margin:0'><p style='font:italic bold 18px sans-serif;letter-spacing:1px;"
                + "text-decoration:underline;text-shadow:1px 1px 2px #000;-webkit-text-stroke:1px #f00'>Hi <b>there</b></p>"
                + "<input value='x' style='font-weight:700'><textarea style='font-style:italic'>t</textarea></body></html>";
        for (TestItem t : TestItems.displayList(html, 300, 160)) {
            if (t.events() == null) continue;
            for (String key : t.events().keySet()) {
                assertFalse(RETIRED_KEYS.contains(key), "文字の指定の鍵が属性の辞書へ戻った: " + key + " @ " + t.id());
            }
        }
    }

    @Test
    void controlsReadTheirFontFromTheTypedField() {
        String html = "<html><body style='margin:0'><input value='abc' style='font-weight:700;font-style:italic'></body></html>";
        List<TestItem> items = TestItems.displayList(html, 200, 60);
        assertTrue(items.stream().anyMatch(i -> i.textProps() != null && i.textProps().bold() && i.textProps().italic()),
                "入力欄の項目に太さと斜体が載る");
    }

    @Test
    void fontStyleIsBuiltFromTheTypedFieldsAndDefaultsMatchTheInitialStyle() {
        FontStyle f = TextProps.font(600, true, 1.5f, "kern=0", 75f).fontStyle(12f);
        assertEquals(600, f.weight());
        assertTrue(f.bold() && f.italic());
        assertEquals(1.5f, f.letterSpacingPx());
        assertEquals(75f, f.stretch());
        assertFalse(f.kerning());
        FontStyle d = TextProps.DEFAULT.fontStyle(16f);
        assertEquals(400, d.weight());
        assertFalse(d.bold() || d.italic());
        assertTrue(d.kerning());
        assertEquals(FontStyle.NORMAL_STRETCH, d.stretch());
    }

    @Test
    void decorationBitsReadTheComputedValue() {
        assertEquals(0, TextProps.decorationBits(false, false));
        assertEquals(TextProps.UNDERLINE, TextProps.decorationBits(true, false));
        assertEquals(TextProps.LINE_THROUGH, TextProps.decorationBits(false, true));
        assertEquals(TextProps.UNDERLINE | TextProps.LINE_THROUGH, TextProps.decorationBits(true, true));
    }

    @Test
    void withRunAndWithFeaturesKeepTheFontFields() {
        TextProps base = TextProps.font(500, true, 1f, null, 100f);
        TextProps run = base.withRun(TextProps.UNDERLINE, true, 2f, 0xFFABCDEF);
        assertEquals(500, run.weight());
        assertTrue(run.shadow() && run.underline());
        assertSame(run, run.withRun(TextProps.UNDERLINE, true, 2f, 0xFFABCDEF), "同じ値なら同じ写し");
        assertEquals("vert", run.withFeatures("vert").features());
        assertSame(run, run.withFeatures(null));
        assertTrue(TextProps.DEFAULT.isDefault());
        assertFalse(base.isDefault());
    }
}
