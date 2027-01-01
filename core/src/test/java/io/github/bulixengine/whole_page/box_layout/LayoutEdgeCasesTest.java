package io.github.bulixengine.whole_page.box_layout;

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
 * BX-024 の小さな項目。期待値は Edge 156 ヘッドレスの実測。
 */
public class LayoutEdgeCasesTest {

    private static final int VIEWPORT_W = 400;
    private static final int VIEWPORT_H = 300;

    @Test
    public void testIntrinsicKeywordsAsHeightBehaveAsAuto() {
        // block-size の min-content / max-content / fit-content は auto と同じ（CSS Sizing 3 §5.1）
        for (String keyword : new String[]{"min-content", "max-content", "fit-content", "fit-content(100px)"}) {
            TestBoxes.Box root = layout("<div id=a style='height:" + keyword + ";width:100px'><div style='height:30px'></div></div>");
            assertEquals(30, find(root, "a").h(), 0.01f, keyword);
        }
    }

    @Test
    public void testColumnFlexAutoMinHeightUsesContentWhenSpecifiedHeightIsLarger() {
        // 指定 200px より内容 30px が低いので、自動の最小寸法は 30px（Flexbox §4.5）。加重縮小は 200:20 で配る
        TestBoxes.Box root = layout("<div style='display:flex;flex-direction:column;height:100px;width:100px'>"
                + "<div id=a style='height:200px'><div style='height:30px'></div></div>"
                + "<div id=b style='height:20px'></div></div>");
        assertEquals(100f * 200 / 220, find(root, "a").h(), 0.05f);
        assertEquals(100f * 20 / 220, find(root, "b").h(), 0.05f);
    }

    @Test
    public void testColumnFlexAutoMinHeightStopsAtContent() {
        // 縮小の結果が内容の高さ 80px を下回るなら 80px で止まる
        TestBoxes.Box root = layout("<div style='display:flex;flex-direction:column;height:100px;width:100px'>"
                + "<div id=a style='height:200px'><div style='height:80px'></div></div>"
                + "<div id=b style='height:20px'></div></div>");
        assertEquals(90.91f, find(root, "a").h(), 0.05f);
        TestBoxes.Box tight = layout("<div style='display:flex;flex-direction:column;height:60px;width:100px'>"
                + "<div id=a style='height:200px'><div style='height:80px'></div></div></div>");
        assertEquals(80, find(tight, "a").h(), 0.01f);
    }

    @Test
    public void testCollapsedRowTakesNoSpace() {
        TestBoxes.Box root = layout("<table id=t style='border-spacing:0;border-collapse:separate'>"
                + "<tr id=r1><td id=a style='padding:0;height:20px;width:30px'></td></tr>"
                + "<tr id=r2 style='visibility:collapse'><td id=b style='padding:0;height:40px;width:30px'></td></tr>"
                + "<tr id=r3><td id=c style='padding:0;height:20px;width:30px'></td></tr></table>");
        assertEquals(40, find(root, "t").h(), 0.01f);
        assertEquals(20, find(root, "c").y() - find(root, "a").y(), 0.01f);
        assertEquals(0, find(root, "r2").h(), 0.01f);
    }

    @Test
    public void testCollapsedColumnTakesNoWidth() {
        TestBoxes.Box root = layout("<table id=t style='border-spacing:0'>"
                + "<col><col style='visibility:collapse'><col>"
                + "<tr><td id=a style='padding:0;height:10px;width:30px'></td>"
                + "<td id=b style='padding:0;height:10px;width:50px'></td>"
                + "<td id=c style='padding:0;height:10px;width:20px'></td></tr></table>");
        assertEquals(50, find(root, "t").w(), 0.01f);
        assertEquals(30, find(root, "c").x() - find(root, "a").x(), 0.01f);
    }

    @Test
    public void testHiddenBorderWinsOverWiderNeighbor() {
        String cells = "<td id=a style='padding:0;width:30px;height:10px;border:4px solid'></td>"
                + "<td id=b style='padding:0;width:30px;height:10px;border:2px %s'></td>";
        TestBoxes.Box plain = layout("<table style='border-collapse:collapse'><tr>" + cells.formatted("solid") + "</tr></table>");
        assertEquals(2, find(plain, "a").bR(), 0.01f);
        TestBoxes.Box hidden = layout("<table style='border-collapse:collapse'><tr>" + cells.formatted("hidden") + "</tr></table>");
        assertEquals(0, find(hidden, "a").bR(), 0.01f);
        assertEquals(0, find(hidden, "b").bL(), 0.01f);
    }

    private static TestBoxes.Box layout(String html) {
        Document doc = DocumentLoader.parseDocument("<style>body{margin:0}</style>" + html, "", VIEWPORT_W, VIEWPORT_H);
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
