package io.github.bulixengine.whole_page.incremental_vs_full;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * BX-286（計画書 §1.16 の外れ 7）: リストの結び付けは前に写した行（{@code NodeBinding#row}）を持ち越し、
 * 鍵の同じ行の DOM を作り直さない。持ち越して進めた DOM が、最後のリストだけで最初から組んだ DOM と同じであることを確かめる。
 */
class CarriedListBindingOracleTest {

    private static final String HTML = "<html><body><ul id=\"l\" data-for=\"it in rows\"><template>"
            + "<li data-key=\"{{it.k}}\">{{it.label}}</li></template></ul></body></html>";

    private static View surface() {
        return BulixEngine.html(HTML).size(120, 80).clearColor(0xFFFFFFFF).build();
    }

    private static List<Map<String, String>> rows(String... kv) {
        List<Map<String, String>> out = new ArrayList<>();
        for (String s : kv) out.add(Map.of("k", s, "label", "item " + s));
        return out;
    }

    private static String fresh(List<Map<String, String>> last) {
        try (View s = surface()) {
            s.state().setList("rows", last);
            s.frame(0, true);
            return s.window().getDocument().getElementById("l").getInnerHTML();
        }
    }

    @Test
    void carriedListsMatchTheListBuiltFromScratch() {
        List<List<Map<String, String>>> steps = List.of(rows("a", "b"), rows("a", "b"), rows("x"), rows("a", "c", "b"), rows(),
                rows("b", "a"));
        try (View s = surface()) {
            long t = 0;
            for (List<Map<String, String>> step : steps) {
                s.state().setList("rows", step);
                s.frame(t += 16, t == 16);
                assertEquals(fresh(step), s.window().getDocument().getElementById("l").getInnerHTML(), "リスト " + step);
            }
        }
    }

    @Test
    void anEqualListKeepsTheRenderedNodes() {
        try (View s = surface()) {
            s.state().setList("rows", rows("a", "b"));
            s.frame(0, true);
            var first = s.window().getDocument().getElementById("l").getFirstChild();
            s.state().setList("rows", rows("a", "b")); // 値の等しい別の実体
            s.frame(16, false);
            assertSame(first, s.window().getDocument().getElementById("l").getFirstChild(), "値が等しければ DOM を作り直さない");
        }
    }
}
