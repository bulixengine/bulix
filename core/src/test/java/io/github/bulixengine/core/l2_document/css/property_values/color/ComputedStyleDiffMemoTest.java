package io.github.bulixengine.core.l2_document.css.property_values.color;

import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.Test;

/** BX-085: {@link ComputedStyle#diff} の (旧, 新) 組メモが、素朴な全枠走査と同じ結果を返し、同じ組では走査を繰り返さない。 */
class ComputedStyleDiffMemoTest {

    private static final String[][] CHOICES = {
            {"color", "red", "blue", "#112233"},
            {"background-color", "white", "black", "#eee"},
            {"font-size", "12px", "14px", "20px"},
            {"margin-top", "0", "4px", "calc(50% - 5px)"},
            {"display", "block", "inline", "flex"},
            {"opacity", "1", "0.5", "0"},
            {"width", "10px", "50%", "auto"},
    };

    private static ComputedStyle random(Random r) {
        Map<String, String> m = new LinkedHashMap<>();
        for (String[] c : CHOICES) {
            int k = r.nextInt(4);
            if (k > 0) m.put(c[0], c[k]);
        }
        if (r.nextInt(5) == 0) m.put("--x", String.valueOf(r.nextInt(3)));
        return new ComputedStyle(m);
    }

    private static List<String> viaDiff(ComputedStyle a, ComputedStyle b) {
        List<String> out = new ArrayList<>();
        ComputedStyle.diff(a, b, (name, paintOnly, inherited) -> out.add(name + ":" + paintOnly + ":" + inherited));
        return out;
    }

    /** メモを使わない参照実装（プロパティ名の集合の差で求める）。 */
    private static List<String> names(ComputedStyle a, ComputedStyle b) {
        List<String> out = new ArrayList<>();
        ComputedStyle.diff(a, b, (name, p, i) -> out.add(name));
        return out;
    }

    @Test
    void memoizedDiffMatchesReferenceOnRandomPairs() {
        Random r = new Random(42);
        List<ComputedStyle> pool = new ArrayList<>();
        for (int i = 0; i < 40; i++) pool.add(random(r));
        for (int i = 0; i < 3000; i++) {
            ComputedStyle a = pool.get(r.nextInt(pool.size())), b = pool.get(r.nextInt(pool.size()));
            List<String> got = names(a, b);
            // 参照: 各プロパティを Map ビューで直接比べる
            List<String> expected = new ArrayList<>();
            Map<String, String> pa = a.asMap(), pb = b.asMap();
            for (String k : new java.util.TreeSet<>(union(pa.keySet(), pb.keySet()))) {
                if (!java.util.Objects.equals(pa.get(k), pb.get(k))) expected.add(k);
            }
            assertEquals(new java.util.TreeSet<>(expected), new java.util.TreeSet<>(got), "pair #" + i);
            if (a == b) assertTrue(got.isEmpty());
            // 2 回目（メモ命中）も同じ
            assertEquals(viaDiff(a, b), viaDiff(a, b));
        }
    }

    private static java.util.Set<String> union(java.util.Set<String> x, java.util.Set<String> y) {
        java.util.Set<String> s = new java.util.HashSet<>(x);
        s.addAll(y);
        return s;
    }

    @Test
    void samePairReturnsConsistentDiffAndEmptySelfDiff() {
        ComputedStyle a = new ComputedStyle(Map.of("color", "red", "display", "block"));
        ComputedStyle b = new ComputedStyle(Map.of("color", "blue", "display", "block"));
        List<String> first = viaDiff(a, b);
        for (int i = 0; i < 50; i++) assertEquals(first, viaDiff(a, b));
        assertEquals(1, first.size());
        assertTrue(first.get(0).startsWith("color:"));
        assertTrue(viaDiff(a, a).isEmpty());
    }

    @Test
    void differentPairsSharingASlotDoNotMixResults() {
        Random r = new Random(7);
        List<ComputedStyle> pool = new ArrayList<>();
        for (int i = 0; i < 600; i++) pool.add(random(r)); // 256 枠を十分に超える数の組で衝突させる
        List<List<String>> first = new ArrayList<>();
        for (int i = 0; i + 1 < pool.size(); i++) first.add(viaDiff(pool.get(i), pool.get(i + 1)));
        for (int i = 0; i + 1 < pool.size(); i++) assertEquals(first.get(i), viaDiff(pool.get(i), pool.get(i + 1)), "pair " + i);
    }

    @Test
    void derivedMarkerMatchesInheritedMapCopies() {
        Map<String, String> ownerDecl = new LinkedHashMap<>();
        ownerDecl.put("display", "flex");
        ownerDecl.put("width", "120px");
        ownerDecl.put("margin-left", "8px");
        ownerDecl.put("color", "crimson");
        ownerDecl.put("font-size", "20px");
        ownerDecl.put("text-transform", "uppercase");
        ownerDecl.put("--accent", "#09f");
        ComputedStyle owner = new ComputedStyle(ownerDecl, 20f, 16f);

        ComputedStyle defaultMarker = owner.derivedMarker(null);
        assertSame(defaultMarker, owner.derivedMarker(null));
        assertEquals("inline-block", defaultMarker.get("display"));
        assertEquals("preserve", defaultMarker.get("white-space-collapse"));
        assertEquals("nowrap", defaultMarker.get("text-wrap-mode"));
        assertEquals("none", defaultMarker.get("text-transform"));
        assertEquals(0xFFDC143C, ColorParser.parseColor(defaultMarker.get("color")));
        assertNull(defaultMarker.get("width"));

        ComputedStyle declared = new ComputedStyle(
                Map.of("color", "teal", "content", "'*'", "display", "block", "white-space-collapse", "collapse"), 18f, 16f);
        ComputedStyle marker = owner.derivedMarker(declared);
        assertSame(marker, owner.derivedMarker(declared));
        assertNull(marker.get("content"));
        assertEquals("inline-block", marker.get("display"));
        assertEquals("collapse", marker.get("white-space-collapse"), "作者の宣言は UA の値より強い（BX-345 ⑯。UA の値は宣言の側が無いときだけ足す）");
        assertEquals("none", marker.get("text-transform"));
        assertEquals(0xFF008080, ColorParser.parseColor(marker.get("color")));
        assertEquals(18f, marker.fontSizePx());
    }
}
