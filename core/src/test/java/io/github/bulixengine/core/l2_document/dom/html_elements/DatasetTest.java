package io.github.bulixengine.core.l2_document.dom.html_elements;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * {@code element.dataset}（HTML §3.2.6.6 の {@code DOMStringMap}）: キーは {@code data-} を外してハイフンの次の小文字を大文字にした名前、
 * 読み書きと削除は属性へそのまま通る（写しではなく、属性の今の値の見え方）。
 */
class DatasetTest {
    private static final String PAGE = "<html><body><div id=\"a\" data-go=\"lab\" data-max-value=\"9\" data-x-1=\"one\" title=\"t\"></div></body></html>";

    @Test
    void keysDropThePrefixAndCamelCaseTheRest() {
        try (StandaloneHost view = new StandaloneHost(PAGE, 100, 100)) {
            Element a = view.document().getElementById("a");
            Map<String, String> ds = a.getDataset();
            assertEquals("lab", ds.get("go"));
            assertEquals("9", ds.get("maxValue"));
            assertEquals("one", ds.get("x-1"), "ハイフンの次が小文字でなければそのまま");
            assertNull(ds.get("data-go"));
            assertNull(ds.get("title"));
            assertEquals(List.of("go", "maxValue", "x-1"), List.copyOf(ds.keySet()));
        }
    }

    @Test
    void writesAndRemovesGoThroughTheAttributes() {
        try (StandaloneHost view = new StandaloneHost(PAGE, 100, 100)) {
            Document doc = view.document();
            Element a = doc.getElementById("a");
            Map<String, String> ds = a.getDataset();
            assertEquals("lab", ds.put("go", "pixels"));
            assertEquals("pixels", a.getAttribute("data-go"));
            ds.put("accentColor", "pink");
            assertEquals("pink", a.getAttribute("data-accent-color"));
            assertEquals(1, doc.querySelectorAll("[data-accent-color=pink]").getLength(), "セレクタからも見える");
            a.setAttribute("data-late", "1");
            assertEquals("1", ds.get("late"), "後から足した属性も見える（写しではない）");
            assertEquals("9", ds.remove("maxValue"));
            assertFalse(a.hasAttribute("data-max-value"));
            assertTrue(ds.containsKey("late"));
            assertThrows(IllegalArgumentException.class, () -> ds.put("bad-name", "x"), "ハイフンの次が小文字の名前は SyntaxError");
        }
    }
}
