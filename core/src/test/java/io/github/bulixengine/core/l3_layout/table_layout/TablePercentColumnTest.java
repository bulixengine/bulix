package io.github.bulixengine.core.l3_layout.table_layout;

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
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 表の列幅の {@code %}（BX-024）。セルと列要素の {@code width: N%} が、表の幅に対する割合の列になること。
 * 枠線と border-spacing は 0 にして、割合の計算だけを見る。
 */
public class TablePercentColumnTest {

    private static final int VIEWPORT_W = 400;
    private static final int VIEWPORT_H = 200;

    private static final String TABLE = "display: table; border-spacing: 0; ";
    private static final String CELL = "display: table-cell; padding: 0; ";

    @Test
    public void testPercentColumnsTakeShareOfDefiniteTableWidth() {
        TestBoxes.Box root = layout("""
                <div id="t" style="%swidth: 300px;"><div style="display: table-row;">
                  <div id="a" style="%swidth: 25%%; height: 10px;"></div>
                  <div id="b" style="%swidth: 75%%; height: 10px;"></div>
                </div></div>
                """.formatted(TABLE, CELL, CELL));
        assertEquals(75, find(root, "a").w(), 0.01f);
        assertEquals(225, find(root, "b").w(), 0.01f);
        assertEquals(75, find(root, "b").x() - find(root, "a").x(), 0.01f);
    }

    @Test
    public void testAutoColumnTakesTheRemainder() {
        TestBoxes.Box root = layout("""
                <div id="t" style="%swidth: 300px;"><div style="display: table-row;">
                  <div id="a" style="%swidth: 40%%; height: 10px;"></div>
                  <div id="b" style="%sheight: 10px;"></div>
                </div></div>
                """.formatted(TABLE, CELL, CELL));
        assertEquals(120, find(root, "a").w(), 0.01f);
        assertEquals(180, find(root, "b").w(), 0.01f);
    }

    @Test
    public void testPercentColumnNeverShrinksBelowItsMinContent() {
        TestBoxes.Box root = layout("""
                <div id="t" style="%swidth: 200px;"><div style="display: table-row;">
                  <div id="a" style="%swidth: 10%%; height: 10px;"><div style="width: 60px; height: 5px;"></div></div>
                  <div id="b" style="%sheight: 10px;"></div>
                </div></div>
                """.formatted(TABLE, CELL, CELL));
        // 10% は 20px だが、中身の 60px が最小幅
        assertEquals(60, find(root, "a").w(), 0.01f);
        assertEquals(140, find(root, "b").w(), 0.01f);
    }

    @Test
    public void testColumnElementPercent() {
        TestBoxes.Box root = layout("""
                <table id="t" style="width: 200px; border: 0; border-spacing: 0;">
                  <col style="width: 30%"><col>
                  <tr><td id="a" style="padding: 0; height: 10px;"></td><td id="b" style="padding: 0; height: 10px;"></td></tr>
                </table>
                """);
        assertEquals(60, find(root, "a").w(), 0.01f);
        assertEquals(140, find(root, "b").w(), 0.01f);
    }

    @Test
    public void testPercentSumOverHundredIsScaledDown() {
        TestBoxes.Box root = layout("""
                <div id="t" style="%swidth: 300px;"><div style="display: table-row;">
                  <div id="a" style="%swidth: 60%%; height: 10px;"></div>
                  <div id="b" style="%swidth: 60%%; height: 10px;"></div>
                </div></div>
                """.formatted(TABLE, CELL, CELL));
        assertEquals(150, find(root, "a").w(), 0.01f);
        assertEquals(150, find(root, "b").w(), 0.01f);
    }

    @Test
    public void testAutoWidthTableGrowsToFitPercentColumnContent() {
        // 割合の列 (50%) の max-content が 100px なので、表は 200px 以上に広がる
        TestBoxes.Box root = layout("""
                <div id="t" style="%s"><div style="display: table-row;">
                  <div id="a" style="%swidth: 50%%; height: 10px;"><div style="width: 100px; height: 5px;"></div></div>
                  <div id="b" style="%sheight: 10px;"><div style="width: 20px; height: 5px;"></div></div>
                </div></div>
                """.formatted(TABLE, CELL, CELL));
        assertTrue(find(root, "t").w() >= 200 - 0.01f, "w=" + find(root, "t").w());
        assertEquals(find(root, "t").w() / 2, find(root, "a").w(), 0.01f);
    }

    @Test
    public void testFixedLayoutResolvesPercentAgainstTableWidth() {
        TestBoxes.Box root = layout("""
                <div id="t" style="%swidth: 200px; table-layout: fixed;"><div style="display: table-row;">
                  <div id="a" style="%swidth: 25%%; height: 10px;"></div>
                  <div id="b" style="%sheight: 10px;"></div>
                </div></div>
                """.formatted(TABLE, CELL, CELL));
        assertEquals(50, find(root, "a").w(), 0.01f);
        assertEquals(150, find(root, "b").w(), 0.01f);
    }

    @Test
    public void testCollapsedTableClientBoxKeepsFullSize() {
        TestBoxes.Box root = layout("""
                <div id="t" style="display: table; border-collapse: collapse;"><div style="display: table-row;">
                  <div id="a" style="display: table-cell; width: 40px; height: 20px; border: 4px solid #000;"></div>
                </div></div>
                """);
        TestBoxes.Box t = find(root, "t");
        assertTrue(t.isCollapsedTable());
        assertTrue(t.scrollWidth() <= t.w(), "scrollWidth=" + t.scrollWidth() + " w=" + t.w());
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
