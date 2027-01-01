package io.github.bulixengine.core.l3_layout.table_layout;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.test_support.page_samples.TestItems;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestItem;
import io.github.bulixengine.test_support.page_samples.TestItems;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** BX-024: {@code empty-cells: hide}（CSS 2.2 §17.6.1.1）。空の分離枠線セルは背景も枠線も描かない。 */
public class EmptyCellsTest {

    private static final String CELLS = "<tr><td id=e style='height:20px;width:30px;background:red;border:2px solid blue'> </td>"
            + "<td id=f style='height:20px;width:30px;background:red;border:2px solid blue'>x</td></tr></table>";

    @Test
    public void emptyCellIsNotPaintedWhenHidden() {
        List<TestItem> items = render("<table style='empty-cells:hide'>" + CELLS);
        assertFalse(hasPart(items, "e"), "空のセルが描かれている");
        assertTrue(hasPart(items, "f"), "中身のあるセルが描かれていない");
    }

    @Test
    public void emptyCellIsPaintedByDefault() {
        assertTrue(hasPart(render("<table>" + CELLS), "e"));
    }

    @Test
    public void collapsedTableIgnoresEmptyCells() {
        assertTrue(hasPart(render("<table style='empty-cells:hide;border-collapse:collapse'>" + CELLS), "e"));
    }

    private static boolean hasPart(List<TestItem> items, String id) {
        for (TestItem i : items) if (i.id().equals(id + "_bg")) return true;
        return false;
    }

    private static List<TestItem> render(String html) {
        Document doc = DocumentLoader.parseDocument("<style>body{margin:0}</style>" + html, "", 400, 300);
        TestBoxes.Box root = TestBoxes.root(FrameRender.document(doc, 400, 300, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
        return TestItems.of(io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender.document(doc, 400, 300, java.util.Map.of(), new ScrollState(), FontResolver.FALLBACK, new io.github.bulixengine.core.l2_document.dom.InteractionState()));
    }
}
