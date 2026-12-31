package io.github.bulixengine.core.l2_document.css.computed_style;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyIds;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.property_grammar.ShorthandExpansion;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.LengthUnits;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * カスケード・算出の作業表（BX-240B で {@code Map} をやめ、型付きの値 {@link SpecifiedValue} の配列にした）が、名前の表と同じ読み書きの
 * 答えを返し、ショートハンドを書いたときはロングハンドへ展開して書くこと。
 */
class StyleTableTest {
    /** ロングハンドと {@code --*}・未登録の名前（展開するショートハンドは別の項目で見る）。 */
    private static List<String> names() {
        List<String> n = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) {
            if (!ShorthandExpansion.expands(PropertyIds.of(p.name()))) n.add(p.name());
        }
        n.add("--a");
        n.add("--b");
        n.add("--c");
        n.add("made-up-prop");
        return n;
    }

    @Test
    void readsAndWritesLikeANameTableUnderRandomOperations() {
        List<String> names = names();
        Random rnd = new Random(20261114);
        for (int round = 0; round < 300; round++) {
            StyleTable t = new StyleTable();
            Map<String, String> model = new HashMap<>();
            for (int i = 0; i < 200; i++) {
                String k = names.get(rnd.nextInt(names.size()));
                switch (rnd.nextInt(4)) {
                    case 0, 1 -> {
                        model.put(k, "v" + i);
                        t.put(k, "v" + i);
                    }
                    case 2 -> {
                        model.remove(k);
                        t.remove(k);
                    }
                    default -> {
                        assertEquals(model.get(k), t.get(k));
                        assertEquals(model.containsKey(k), t.containsKey(k));
                    }
                }
                assertEquals(model.size(), t.size());
            }
            assertEquals(model, t.toMap());
        }
    }

    @Test
    void nullValueMeansNoDeclaration() {
        StyleTable t = new StyleTable();
        t.put("color", "red");
        t.put("color", null);
        t.put("--v", "1");
        t.put("--v", null);
        assertTrue(t.isEmpty());
        assertFalse(t.containsKey("color"));
    }

    @Test
    void copyIsIndependent() {
        StyleTable a = new StyleTable();
        a.put("color", "red");
        a.put("--v", "1");
        StyleTable b = a.copy();
        b.put("color", "blue");
        b.put("--v", "2");
        b.put("width", "3px");
        assertEquals("red", a.get("color"));
        assertEquals("1", a.get("--v"));
        assertNull(a.get("width"));
        assertEquals(2, a.size());
        assertEquals(3, b.size());
        StyleTable c = StyleTable.fromMap(new LinkedHashMap<>(Map.of("color", "x")));
        assertEquals("x", c.get("color"));
    }

    @Test
    void putIfAbsentOnlyFillsAnEmptySlot() {
        StyleTable t = new StyleTable();
        int color = PropertyIds.of("color");
        t.putIfAbsent(color, SpecifiedValue.of(color, "red"));
        t.putIfAbsent(color, SpecifiedValue.of(color, "blue"));
        t.putIfAbsent(PropertyIds.of("width"), null);
        assertEquals("red", t.get("color"));
        assertEquals(1, t.size());
        t.remove("color");
        t.putIfAbsent(color, SpecifiedValue.of(color, "blue"));
        assertEquals("blue", t.get("color"));
        assertEquals(1, t.size());
    }

    @Test
    void writingAShorthandByNameWritesItsLonghandsInDeclarationOrder() {
        StyleTable t = new StyleTable();
        t.put("border-top-color", "blue");
        t.put("border", "1px solid red");
        assertEquals("red", t.get("border-top-color"), "後に書いたショートハンドが前のロングハンドを上書きする");
        assertEquals("1px", t.get("border-left-width"));
        assertNull(t.get("border"), "展開したショートハンドそのものは表に残さない");
        t.put("border-left-width", "9px");
        assertEquals("9px", t.get("border-left-width"));
        t.put("margin", "1px 2px 3px 4px 5px");
        assertNull(t.get("margin-top"), "解けないショートハンドは何も書かない");
        t.put("margin", "var(--m)");
        assertEquals("var(--m)", t.get("margin"), "var() を含むショートハンドは置き換えるまで展開しない");
        assertTrue(t.pendingShorthand);
    }

    @Test
    void computedStyleFromTableEqualsOneFromAPlainMap() {
        Map<String, String> plain = new LinkedHashMap<>();
        plain.put("color", "red");
        plain.put("font-size", "20px");
        plain.put("--v", "1");
        plain.put("made-up-prop", "m");
        ComputedStyle viaMap = new ComputedStyle(plain, 20f, 16f);
        ComputedStyle viaTable = ComputedStyle.ofOwned(StyleTable.fromMap(plain), 16f, 16f, LengthUnits.normalLineHeight(16f), null, false, null, null);
        assertTrue(ComputedStyle.sameDeclarations(viaMap, viaTable));
        assertEquals(viaMap.fontSizePx(), viaTable.fontSizePx());
        assertEquals("1", viaTable.customProperties().get("--v"));
        assertEquals(viaMap.asMap(), viaTable.asMap());
    }
}
