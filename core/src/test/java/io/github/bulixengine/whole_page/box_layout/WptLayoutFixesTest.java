package io.github.bulixengine.whole_page.box_layout;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** WPT の参照比較（BX-106）で直したレイアウトの不具合の回帰テスト。 */
class WptLayoutFixesTest {
    private static final int W = 800, H = 600;

    private static TestBoxes.Box layout(String html) {
        Document doc = DocumentLoader.parseDocument("<style>body{margin:0}</style>" + html, "", W, H);
        return TestBoxes.root(FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
    }

    private static TestBoxes.Box find(TestBoxes.Box box, String id) {
        if (box.node != null && id.equals(box.node.getAttribute("id"))) return box;
        for (TestBoxes.Box c : box.paintChildren()) {
            TestBoxes.Box h = find(c, id);
            if (h != null) return h;
        }
        return null;
    }

    @Test
    void tableIsNeverNarrowerThanItsContent() {
        TestBoxes.Box r = layout("<div id=t style='display:table;width:10px;max-width:10px;min-width:5px'><div style='width:100px;height:10px'></div></div>"
                + "<div style='display:flex;width:100px'><div id=f style='display:table;width:10px;max-width:10px'><div style='width:100px;height:10px'></div></div></div>"
                + "<div style='display:flex;flex-direction:column;height:0'><div id=c style='display:table;min-height:0;width:10px'><div style='height:50px'></div></div></div>");
        assertEquals(100, find(r, "t").w(), 0.01f);
        assertEquals(100, find(r, "f").w(), 0.01f);
        assertEquals(50, find(r, "c").h(), 0.01f);
    }

    @Test
    void alignmentIsUnsafeByDefaultAndSafeFallsBackToStart() {
        TestBoxes.Box r = layout("<div style='display:flex;justify-content:center;width:100px'><div id=a style='flex:none;width:140px;height:5px'></div></div>"
                + "<div style='display:flex;justify-content:safe center;width:100px'><div id=b style='flex:none;width:140px;height:5px'></div></div>");
        assertEquals(-20, find(r, "a").x(), 0.01f);
        assertEquals(0, find(r, "b").x(), 0.01f);
    }

    @Test
    void emptyClearingBoxGetsClearance() {
        TestBoxes.Box r = layout("<style>#d::after{content:'';clear:both;display:block}</style>"
                + "<div id=d><span style='float:left;width:50px;height:30px'></span></div>");
        assertEquals(30, find(r, "d").h(), 0.01f);
    }

    /**
     * 文書の先頭の BOM は符号化の印で文字でない（Encoding §6 "decode"。字句解析が除く）。文書の途中の U+FEFF は幅 0 の字（ZWNBSP）として
     * 中身に残る（BX-345 ⑰。以前は箱の木がどこの U+FEFF も除いていたので、先頭でない BOM の試験も通っていた）。
     */
    @Test
    void leadingByteOrderMarkIsNotText() {
        Document doc = DocumentLoader.parseDocument("\uFEFF<style>body{margin:0}</style><div id=a style='height:5px'></div>", "", W, H);
        TestBoxes.Box r = TestBoxes.root(FrameRender.document(doc, W, H, Map.of(), new ScrollState(), FontResolver.FALLBACK, null).scene());
        assertEquals(0, find(r, "a").y(), 0.01f);
    }

    @Test
    void absoluteBoxUsesGridAreaAsContainingBlock() {
        TestBoxes.Box r = layout("<div style='position:relative;display:grid;grid-template-columns:50px 50px;grid-template-rows:50px 50px;width:100px'>"
                + "<div id=a style='position:absolute;grid-area:2/2/3/3;left:0;top:0;width:10px;height:10px'></div>"
                + "<div id=b style='position:absolute;grid-area:2/2/3/3;align-self:center;justify-self:end;width:10px;height:10px'></div></div>");
        assertEquals(50, find(r, "a").x(), 0.01f);
        assertEquals(50, find(r, "a").y(), 0.01f);
        assertEquals(90, find(r, "b").x(), 0.01f);
        assertEquals(70, find(r, "b").y(), 0.01f);
    }

    @Test
    void rtlGridPlacesColumnsFromTheRight() {
        TestBoxes.Box r = layout("<div style='display:grid;direction:rtl;grid-template-columns:50px 50px;width:200px'><div id=a style='height:5px'></div></div>");
        assertEquals(150, find(r, "a").x(), 0.01f);
    }

    @Test
    void nestedAbsoluteBoxResolvesHeightFromInsets() {
        TestBoxes.Box r = layout("<div style='position:relative;width:200px;height:200px'><div><div id=a style='position:absolute;top:0;bottom:100px;left:0;right:100px'></div></div></div>");
        assertEquals(100, find(r, "a").w(), 0.01f);
        assertEquals(100, find(r, "a").h(), 0.01f);
    }

    @Test
    void percentageGapsResolveAgainstTheContainer() {
        TestBoxes.Box r = layout("<div id=g style='display:grid;width:200px;height:220px;gap:10% 10%;grid-template-columns:50px 50px;grid-template-rows:30px 30px'>"
                + "<div></div><div></div><div></div><div></div></div>");
        var items = TestBoxes.elementBoxes(find(r, "g"));
        assertEquals(20, items.get(1).x() - items.get(0).x() - 50, 0.01f, "列の間 = 幅 200px の 10%");
        assertEquals(22, items.get(2).y() - items.get(0).y() - 30, 0.01f, "行の間 = 高さ 220px の 10%");
    }

    @Test
    void logicalPropertiesMapToPhysicalSides() {
        TestBoxes.Box r = layout("<div id=a style='inline-size:120px;block-size:30px;margin-inline-end:20px'></div>"
                + "<div style='direction:rtl'><div id=b style='height:1px;margin-inline-end:20px'></div></div>");
        assertEquals(120, find(r, "a").w(), 0.01f);
        assertEquals(30, find(r, "a").h(), 0.01f);
        assertEquals(20, find(r, "a").mR(), 0.01f);
        assertEquals(20, find(r, "b").mL(), 0.01f);
        assertEquals(0, find(r, "b").mR(), 0.01f);
    }

    @Test
    void justifySpreadsWrappedLinesButNotTheLastOne() {
        TestBoxes.Box r = layout("<div style='width:100px;text-align:justify'><span id=s>aa bb cc dd ee ff gg hh ii</span></div>");
        var frags = find(r, "s").paintChildren().get(0).runs();
        // 1 行目の最後の語は右端に揃う。最終行は開始端から
        float firstLineY = frags.get(0).y();
        var lastOfFirst = frags.stream().filter(f -> f.y() == firstLineY).reduce((a, b) -> b).orElseThrow();
        assertTrue(lastOfFirst.x() > 50, "1 行目の最後の語 '" + lastOfFirst.text().strip() + "' が右へ寄る");
        var last = frags.get(frags.size() - 1);
        assertEquals(frags.stream().filter(f -> f.y() == last.y()).findFirst().orElseThrow().x(), 0, 0.01f);
    }

    @Test
    void bidiControlsAreInvisibleAndZeroWidth() {
        TestBoxes.Box a = layout("<span id=s>ab⁦c⁩d</span>");
        TestBoxes.Box b = layout("<span id=s>abcd</span>");
        assertEquals(find(b, "s").w(), find(a, "s").w(), 0.01f);
    }

    @Test
    void tableHeightExcludesCaption() {
        TestBoxes.Box r = layout("<div id=t style='display:table;height:80px;width:100px'><div style='display:table-caption;height:20px'></div>"
                + "<div style='display:table-cell'>x</div></div>");
        assertEquals(100, find(r, "t").h(), 0.01f);
    }

    @Test
    void percentBasisInIndefiniteColumnUsesContentSize() {
        TestBoxes.Box r = layout("<div style='display:flex;flex-direction:column'><div id=i style='flex:0 0 0%;height:500px'><div style='height:100px'></div></div></div>");
        assertEquals(100, find(r, "i").h(), 0.01f);
    }

    @Test
    void preWrapViaCssKeepsSpacesAndTabStops() {
        TestBoxes.Box r = layout("<div style='white-space:pre;font-family:monospace;tab-size:4'><span id=s>\tX</span></div>"
                + "<div style='white-space:pre-wrap'><span id=p>a   b</span></div>");
        var tab = find(r, "s").paintChildren().get(0).runs();
        var x = tab.get(tab.size() - 1);
        assertEquals("X", x.text());
        assertTrue(x.x() > 0, "tab が次の tab 位置まで進む");
        String text = runsText(find(r, "p").paintChildren().get(0));
        assertEquals("a   b", text, "white-space: pre-wrap を CSS で指定しても空白が畳まれない");
    }

    @Test
    void breakSpacesKeepsSpacesAtTheStartOfTheNextLine() {
        TestBoxes.Box r = layout("<div style='white-space:break-spaces;width:60px;font-family:monospace'><span id=s>aaaa    b</span></div>");
        var frags = find(r, "s").paintChildren().get(0).runs();
        var b = frags.get(frags.size() - 1);
        assertEquals("b", b.text().strip());
        // 行の頭の保たれた空白は幅を取る: 語の前に空白があるか（空白を同じ断片に持つ形）、語が右へずれている（空白を別に持つ形）
        assertTrue(b.text().startsWith(" ") || b.x() > 0, "折り返した行の頭の空白が幅を取る: '" + b.text() + "' x=" + b.x());
    }

    @Test
    void matchParentUsesTheParentsDirection() {
        TestBoxes.Box r = layout("<div style='direction:rtl;text-align:start;width:200px'><div style='direction:ltr;text-align:match-parent'><span id=s>x</span></div></div>");
        assertTrue(find(r, "s").paintChildren().get(0).runs().get(0).x() > 150, "親の start（rtl）は右");
    }

    @Test
    void explicitZeroWidthWrapsAtEveryOpportunity() {
        TestBoxes.Box r = layout("<div style='width:0'><span id=s>aa bb</span></div>");
        var frags = find(r, "s").paintChildren().get(0).runs();
        assertNotEquals(frags.get(0).y(), frags.get(frags.size() - 1).y(), 0.01f);
    }

    @Test
    void rtlFlexRowStartsAtTheRight() {
        TestBoxes.Box r = layout("<div style='display:flex;direction:rtl;width:200px'><div id=a style='width:50px;height:5px'></div><div id=b style='width:50px;height:5px'></div></div>");
        assertEquals(150, find(r, "a").x(), 0.01f);
        assertEquals(100, find(r, "b").x(), 0.01f);
    }

    @Test
    void collapsedFlexItemTakesNoSpace() {
        TestBoxes.Box r = layout("<div style='display:flex;gap:10px'><div style='width:50px;height:5px'></div>"
                + "<div style='width:50px;height:5px;visibility:collapse'></div><div id=c style='width:50px;height:5px'></div></div>");
        assertEquals(60, find(r, "c").x(), 0.01f);
    }

    @Test
    void shrinkToFitBoxesHonourMinAndMaxWidth() {
        TestBoxes.Box r = layout("<div id=a style='float:left;min-width:200px'>x</div>"
                + "<div id=b style='float:left;clear:both;max-width:60px'>aaa bbb ccc ddd eee</div>");
        assertEquals(200, find(r, "a").w(), 0.01f);
        assertEquals(60, find(r, "b").w(), 0.01f);
        assertTrue(find(r, "b").h() > 30, "max-width の幅で折り返す");
    }

    @Test
    void spaceAtARunBoundaryCountsTowardsShrinkToFitWidth() {
        TestBoxes.Box a = layout("<div id=a style='float:left'>aa <span>bb</span></div>");
        TestBoxes.Box b = layout("<div id=a style='float:left'>aa bb</div>");
        assertEquals(find(b, "a").w(), find(a, "a").w(), 0.5f);
        assertEquals(find(a, "a").h(), find(b, "a").h(), 0.01f);
    }

    @Test
    void wrapOpportunityBelongsToTheSpacesWhiteSpace() {
        TestBoxes.Box r = layout("<div id=d style='white-space:nowrap;width:30px'><span style='white-space:normal'><span style='white-space:nowrap'>aaaa</span> </span>bbbb</div>");
        assertTrue(find(r, "d").h() > 30, "normal の空白の後で、nowrap の文字でも折り返せる");
    }

    @Test
    void textWrapBalanceEvensOutLines() {
        TestBoxes.Box r = layout("<div style='width:100px;text-wrap:balance'><span id=s>aaa bbb ccc ddd eee</span></div>");
        var frags = find(r, "s").paintChildren().get(0).runs();
        float firstY = frags.get(0).y(), lastY = frags.get(frags.size() - 1).y();
        long firstLine = frags.stream().filter(f -> f.y() == firstY).count();
        long lastLine = frags.stream().filter(f -> f.y() == lastY).count();
        assertTrue(Math.abs(firstLine - lastLine) <= 1, "行の語の数が揃う: " + firstLine + " / " + lastLine);
    }

    @Test
    void textNodesDoNotMatchElementSelectors() {
        TestBoxes.Box r = layout("<style>.c > * { width: 20px; height: 15px; float: left }</style>"
                + "<div class=c id=c style='width:40px'>\n  <div></div><div></div>\n  <div></div><div></div>\n</div>");
        assertEquals(30, find(r, "c").paintChildren().stream().filter(k -> k.node.nodeType == io.github.bulixengine.core.l2_document.dom.dom_types.NodeType.ELEMENT)
                .mapToDouble(k -> k.y() + k.h()).max().orElse(0), 0.01f);
    }

    @Test
    void newlineBetweenInlineElementsIsASpace() {
        TestBoxes.Box a = layout("<div><span id=x>a</span>\n<span id=y>b</span></div>");
        TestBoxes.Box b = layout("<div><span id=x>a</span> <span id=y>b</span></div>");
        assertEquals(find(b, "y").x(), find(a, "y").x(), 0.01f);
    }

    @Test
    void leadingSpaceOfAWrappedRunDoesNotStartTheLine() {
        TestBoxes.Box r = layout("<div style='width:60px'>aaaa <span>bbbbbbbb</span> cccc</div>");
        var f = lastRunContaining(r, "cccc");
        assertEquals("cccc", f.text().strip());
        assertFalse(f.text().startsWith(" "), "折り返した行の頭に空白が残らない: '" + f.text() + "'");
        assertEquals(0, f.x(), 0.01f);
    }

    /** 文字の箱の文字（行に置いた語をつないだもの）。 */
    private static String runsText(TestBoxes.Box box) {
        StringBuilder sb = new StringBuilder();
        for (var run : box.runs()) if (run.text() != null) sb.append(run.text());
        return sb.toString();
    }

    /** {@code word} を含む最後の行の断片（文書順）。 */
    private static io.github.bulixengine.core.l4_paint.scene_building.draw_ops.SceneRun lastRunContaining(TestBoxes.Box box, String word) {
        io.github.bulixengine.core.l4_paint.scene_building.draw_ops.SceneRun hit = null;
        for (var run : box.runs()) if (run.text() != null && run.text().contains(word)) hit = run;
        for (TestBoxes.Box c : box.paintChildren()) {
            var h = lastRunContaining(c, word);
            if (h != null) hit = h;
        }
        return hit;
    }
}
