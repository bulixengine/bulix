package io.github.bulixengine.core.l2_document.css.computed_style;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.CascadeState;
import io.github.bulixengine.core.l2_document.css.property_grammar.PropertyRegistry;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.ViewportUnits;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/**
 * 再スタイルの熱い経路の最適化（ビューポート依存の判定を値ごとに覚える／{@code --*} の表を書き込み時にだけ写す）が、
 * 素朴な実装と同じ答えを返すこと。
 */
class StyleTableHotPathTest {

    private static final String[] VALUES = {
            "10px", "red", "10vw", "5vh", "2vmin", "3VMAX", "100dvh", "1svw", "7lvh", "4cqw", "4cqi", "8cqmax",
            "var(--x)", "VAR(--y, 1px)", "env(safe-area-inset-top)", "calc(100% - 20px)", "calc(100vh - 2px)",
            "10vwx", "10v", "vw", "1 2 3", "rgb(1,2,3)", "10em", "50%", "auto", "inherit", "1cq", "9vi", "9vb",
    };

    private static boolean naive(StyleTable raw) {
        for (Map.Entry<String, String> e : raw.toMap().entrySet()) { // --* は使った宣言の側で数える（BX-369）
            if (!e.getKey().startsWith("--") && ViewportUnits.inValue(e.getValue())) return true;
        }
        return false;
    }

    @Test
    void knownValuesAreClassifiedAsBefore() {
        for (String v : new String[]{"10vw", "5vh", "2vmin", "3VMAX", "100dvh", "4cqw", "var(--x)", "env(x)",
                "calc(100vh - 2px)", "9vi", "9vb"}) {
            assertTrue(ViewportUnits.inValue(v), v);
        }
        for (String v : new String[]{"10px", "red", "10vwx", "10v", "vw", "calc(100% - 20px)", "50%", "1cq"}) {
            assertFalse(ViewportUnits.inValue(v), v);
        }
    }

    @Test
    void tableAnswerEqualsTheMapScanUnderRandomContents() {
        List<String> names = new ArrayList<>();
        for (PropertyRegistry.Property p : PropertyRegistry.all()) names.add(p.name());
        names.add("--a");
        names.add("--b");
        Random rnd = new Random(20261110);
        for (int round = 0; round < 2000; round++) {
            StyleTable t = new StyleTable();
            int n = rnd.nextInt(8);
            for (int i = 0; i < n; i++) {
                t.put(names.get(rnd.nextInt(names.size())), VALUES[rnd.nextInt(VALUES.length)]);
            }
            if (rnd.nextInt(4) == 0) t.remove(names.get(rnd.nextInt(names.size())));
            assertEquals(naive(t), t.anyValueDependsOnViewport(), "round " + round + " " + t);
            // 書き換えたあとも古い答えを返さない
            t.put(names.get(rnd.nextInt(names.size())), VALUES[rnd.nextInt(VALUES.length)]);
            assertEquals(naive(t), t.anyValueDependsOnViewport(), "after write " + round);
        }
    }

    @Test
    void copiesShareExtrasButNeverSeeEachOthersWrites() {
        Random rnd = new Random(7);
        for (int round = 0; round < 300; round++) {
            StyleTable base = new StyleTable();
            Map<String, String> baseModel = new HashMap<>();
            for (int i = 0; i < 4; i++) {
                base.put("--k" + i, "v" + i);
                baseModel.put("--k" + i, "v" + i);
            }
            List<StyleTable> tables = new ArrayList<>(List.of(base));
            List<Map<String, String>> models = new ArrayList<>(List.of(baseModel));
            for (int step = 0; step < 60; step++) {
                int i = rnd.nextInt(tables.size());
                StyleTable t = tables.get(i);
                Map<String, String> m = models.get(i);
                String k = "--k" + rnd.nextInt(6);
                switch (rnd.nextInt(5)) {
                    case 0 -> {
                        tables.add(t.copy());
                        models.add(new HashMap<>(m));
                    }
                    case 1 -> {
                        m.put(k, "w" + step);
                        t.put(k, "w" + step);
                    }
                    case 2, 3 -> {
                        m.remove(k);
                        t.remove(k);
                    }
                    default -> {
                        if (rnd.nextInt(8) == 0) {
                            t.clear();
                            m.clear();
                        }
                    }
                }
                for (int j = 0; j < tables.size(); j++) {
                    assertEquals(models.get(j), tables.get(j).toMap(), "round " + round + " step " + step + " table " + j);
                    assertEquals(models.get(j).size(), tables.get(j).size());
                }
            }
        }
    }

    @Test
    void onlyIndexedValuesCountTowardTheViewportFlag() {
        StyleTable parentSrc = new StyleTable();
        parentSrc.put("--plain", "12px");
        parentSrc.put("--vp", "5vw");
        parentSrc.put("color", "red");
        parentSrc.put("width", "10vw");
        ComputedStyle parentWithVpCustom = new ComputedStyle(parentSrc.toMap(), 16f, 16f);

        StyleTable childA = CascadeState.start(parentWithVpCustom.typed(), null);
        assertFalse(childA.isEmpty(), "親の --* を共有して始まる");
        assertNull(childA.get("color"), "継承するロングハンドは表に写さない（群を組むときに親から型付きで写す。BX-240A）");
        assertFalse(childA.anyValueDependsOnViewport(), "親の --vp を継いだだけでは数えない");
        childA.put("--vp", "8vw");
        assertFalse(childA.anyValueDependsOnViewport(), "書き換えても、使っていなければ数えない");
        childA.put("margin-left", "2vh");
        assertTrue(childA.anyValueDependsOnViewport());
        childA.put("margin-left", "4px");
        assertFalse(childA.anyValueDependsOnViewport());
        childA.put("padding-top", "3vmin");
        assertTrue(childA.anyValueDependsOnViewport());
        childA.remove("padding-top");
        assertFalse(childA.anyValueDependsOnViewport());
        childA.put("height", "5vh");
        childA.clear();
        assertFalse(childA.anyValueDependsOnViewport());

        StyleTable parentNoVp = new StyleTable();
        parentNoVp.put("--a", "10px");
        parentNoVp.put("color", "blue");
        ComputedStyle computedNoVp = new ComputedStyle(parentNoVp.toMap(), 16f, 16f);
        StyleTable childB = CascadeState.start(computedNoVp.typed(), null);
        assertFalse(childB.isEmpty());
        assertFalse(childB.anyValueDependsOnViewport());
        StyleTable copied = StyleTable.fromMap(computedNoVp.asMap());
        assertFalse(copied.anyValueDependsOnViewport());
        copied.put("--b", "10dvh");
        assertFalse(copied.anyValueDependsOnViewport());
        copied.put("top", "10dvh");
        assertTrue(copied.anyValueDependsOnViewport());
    }
}
