package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * {@code repeat(auto-fit)} の空のトラックの畳み（BX-024）。{@code auto-fill} は空のトラックを残し、
 * {@code auto-fit} は潰して残りのトラックが幅を分け合う。
 */
public class GridAutoFitTest {

    private static final int VIEWPORT_W = 400;
    private static final int VIEWPORT_H = 200;

    @Test
    public void testAutoFillKeepsEmptyTracks() {
        TestBoxes.Box root = layout(grid("auto-fill", "0"));
        assertEquals(50, find(root, "a").w(), 0.01f);
        assertEquals(50, find(root, "b").w(), 0.01f);
        assertEquals(50, find(root, "b").x() - find(root, "a").x(), 0.01f);
    }

    @Test
    public void testAutoFitCollapsesEmptyTracksSoItemsStretch() {
        TestBoxes.Box root = layout(grid("auto-fit", "0"));
        assertEquals(150, find(root, "a").w(), 0.01f);
        assertEquals(150, find(root, "b").w(), 0.01f);
        assertEquals(150, find(root, "b").x() - find(root, "a").x(), 0.01f);
    }

    @Test
    public void testAutoFitGapsCollapseWithTheTracks() {
        // 幅 300・gap 10 → 5 本入る（5*50 + 4*10 = 290）。2 つ入ると残りは潰れ、gap は 1 本だけ
        TestBoxes.Box root = layout(grid("auto-fit", "10px"));
        assertEquals(145, find(root, "a").w(), 0.01f);
        assertEquals(145, find(root, "b").w(), 0.01f);
        assertEquals(155, find(root, "b").x() - find(root, "a").x(), 0.01f);
    }

    @Test
    public void testAutoFitKeepsTracksThatItemsSpan() {
        TestBoxes.Box root = layout("""
                <div style="display: grid; width: 300px; grid-template-columns: repeat(auto-fit, minmax(50px, 1fr));">
                  <div id="a" style="grid-column: 1 / span 2; height: 10px;"></div>
                  <div id="b" style="grid-column: 4; height: 10px;"></div>
                </div>
                """);
        // 6 本のうち 1〜2 と 4 が使われ、3・5・6 が潰れて 3 本になる
        assertEquals(200, find(root, "a").w(), 0.01f);
        assertEquals(100, find(root, "b").w(), 0.01f);
        assertEquals(200, find(root, "b").x() - find(root, "a").x(), 0.01f);
    }

    private static String grid(String mode, String gap) {
        return """
                <div style="display: grid; width: 300px; gap: %s; grid-template-columns: repeat(%s, minmax(50px, 1fr));">
                  <div id="a" style="height: 10px;"></div>
                  <div id="b" style="height: 10px;"></div>
                </div>
                """.formatted(gap, mode);
    }

    private static TestBoxes.Box layout(String html) {
        Document doc = DocumentLoader.parseDocument("<style>body { margin: 0; }</style>" + html, "", VIEWPORT_W, VIEWPORT_H);
        return TestBoxes.root(FrameRender.document(doc, VIEWPORT_W, VIEWPORT_H, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
    }

    private static TestBoxes.Box find(TestBoxes.Box box, String id) {
        if (box.node != null && id.equals(box.node.getAttribute("id"))) return box;
        for (TestBoxes.Box child : TestBoxes.elements(box)) {
            TestBoxes.Box hit = find(child, id);
            if (hit != null) return hit;
        }
        return null;
    }
}
