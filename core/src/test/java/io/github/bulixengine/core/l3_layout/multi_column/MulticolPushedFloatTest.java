package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ⑨: 段組の列をまたぐ分けない float は次の列の上端へ送り、横の行と後ろの中身は送った位置の float を避けて組み直す（CSS Fragmentation 3 §4.4・
 * CSS 2.2 §9.5.1。Chrome の LayoutNG と同じ）。float を持つ箱を列の器つきで組み直す（{@code FloatPush}・{@code FloatBreaks}）。
 */
class MulticolPushedFloatTest {
    private static final String CSS = "<style>html,body{margin:0;font:20px/20px monospace} p{margin:0}</style>";

    private static TestBoxes.Box layout(String html) {
        return TestBoxes.layout(CSS + html, 400, 400);
    }

    private static void assertAt(TestBoxes.Box b, float x, float y, String what) {
        assertEquals(x, b.x(), 0.01f, what + " x");
        assertEquals(y, b.y(), 0.01f, what + " y");
    }

    /** 列の高さ 100（5 行）。3 行目の中の float（高さ 70・分けない）は、3 行目の上端から 1 列目の残り 60 に入らない（位置は Chrome と同じ）。 */
    private static final String PARAGRAPH = "<div style='columns:2;column-gap:0;column-fill:auto;height:100px;width:200px'><div id=p>"
            + "<span id=l1>aaaa</span> <span id=l2>bbbb</span> <span id=l3>cccc</span>"
            + "<div id=f style='float:left;width:20px;height:70px;break-inside:avoid'></div> "
            + "<span id=l4>dddd</span> <span id=l5>eeee</span> <span id=l6>ffff</span> <span id=l7>gggg</span> <span id=l8>hhhh</span></div></div>";

    @Test
    void linesAfterAPushedFloatFillTheColumnAtFullWidthAndWrapAroundItInTheNextColumn() {
        // 送った float の横にあった行（l4・l5）は 1 列目の残りに float の無い幅で入り、2 列目は頭の float の横から続く
        TestBoxes.Box root = layout(PARAGRAPH);
        assertAt(TestBoxes.find(root, "f"), 100, 0, "float");
        assertAt(TestBoxes.find(root, "l4"), 0, 60, "l4");
        assertAt(TestBoxes.find(root, "l5"), 0, 80, "l5");
        assertAt(TestBoxes.find(root, "l6"), 120, 0, "l6");
        assertAt(TestBoxes.find(root, "l8"), 120, 40, "l8");
        List<TestBoxes.Box> p = TestBoxes.findAll(root, "p");
        assertEquals(2, p.size());
        assertEquals(100, p.get(0).h(), 0.01f, "1 列目を使い切る");
    }

    @Test
    void aFloatThatOnlyItselfCrossesTheColumnIsPushedAndTheBlockAfterItStaysInTheColumn() {
        // 箱（高さ 50）は列に収まり、中の float（最初の行の高さ 60）だけが列の下端をまたぐ。float を 2 列目へ送り、後ろの flow-root は
        // 1 列目の float の無い幅に入る（WPT css-break tall-float-pushed-to-next-fragmentainer-000）
        TestBoxes.Box root = layout("<div style='columns:2;column-gap:0;column-fill:auto;height:100px;width:200px'><div style='height:50px'></div>"
                + "<div><div id=f style='float:left;width:50px;line-height:60px'><br></div>"
                + "<div id=r style='display:flow-root;height:50px'></div></div></div>");
        assertAt(TestBoxes.find(root, "f"), 100, 0, "float");
        TestBoxes.Box r = TestBoxes.find(root, "r");
        assertAt(r, 0, 50, "flow-root");
        assertEquals(100, r.w(), 0.01f, "float の無い幅");
    }

    @Test
    void aFloatDirectlyInAFixedHeightMulticolIsPushedToTheNextColumn() {
        // 高さの確定した column-fill: auto の段組の直下の float も列の切れ目で送る（WPT css-break float-013）
        TestBoxes.Box root = layout("<div style='columns:2;column-gap:0;column-fill:auto;width:200px;height:200px'><div style='height:150px'></div>"
                + "<div id=f style='float:left;break-inside:avoid;width:100%;height:100px'></div></div>");
        assertAt(TestBoxes.find(root, "f"), 100, 0, "float");
    }

    @Test
    void aFloatAtTheTopOfABoxAtTheColumnStartIsNotPushed() {
        // 列の先頭の箱の内容ボックスの上端の float は、前に区切れる中身が無いので送らない（上の辺と最初の子の間は区切りの位置でない。
        // WPT css-break box-decoration-break-clone-013）
        TestBoxes.Box root = layout("<div style='columns:2;column-gap:0;column-fill:auto;width:200px;height:100px'>"
                + "<div style='display:flow-root;border-top:20px solid'><div id=f style='contain:size;float:left;width:100%;height:100px'></div></div></div>");
        assertAt(TestBoxes.find(root, "f"), 0, 20, "float");
    }
}
