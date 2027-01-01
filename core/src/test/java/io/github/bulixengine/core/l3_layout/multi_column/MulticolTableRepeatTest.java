package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ⑨: 段組の列で分けた表の見出しと脚注の繰り返し（{@code TableRepeat}。Chrome の LayoutNG と同じ条件: 最初の {@code thead} / {@code tfoot} が
 * {@code break-inside: avoid} で、高さが列の高さの 1/4 以下）。見出しは続く断片の頭に置いて中身を下げ、脚注は続く断片の中身の後ろに置く
 * （表の中は脚注の分だけ上で区切る）。WPT css-break table/repeated-section/*.tentative（Firefox は列で繰り返さないので段の分母の外）。
 */
class MulticolTableRepeatTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace}</style>";

    private static TestBoxes.Box layout(String html) {
        return TestBoxes.layout(CSS + html, 400, 400);
    }

    private static String table(String head, String foot, int bodyH) {
        return "<div style='columns:4;column-fill:auto;gap:0;width:100px;height:100px'><div id=t style='display:table'>"
                + (head == null ? "" : "<div id=h style='display:table-header-group;" + head + "'><div style='height:20px'></div></div>")
                + "<div id=b style='width:25px;height:" + bodyH + "px'></div>"
                + (foot == null ? "" : "<div id=f style='display:table-footer-group;" + foot + "'><div style='height:20px'></div></div>")
                + "</div></div>";
    }

    private static void assertPieces(List<TestBoxes.Box> boxes, float[] y, float[] h, String what) {
        assertEquals(y.length, boxes.size(), what + " の断片の数");
        for (int i = 0; i < y.length; i++) {
            assertEquals(i * 25, boxes.get(i).x(), 0.01f, what + " " + i + " x");
            assertEquals(y[i], boxes.get(i).y(), 0.01f, what + " " + i + " y");
            if (h != null) assertEquals(h[i], boxes.get(i).h(), 0.01f, what + " " + i + " h");
        }
    }

    @Test
    void theHeaderAndFooterAreRepeatedInEveryColumnAndTheBodyIsCutAboveTheFooter() {
        // 見出し 20・中身 240・脚注 20 を高さ 100 の 4 列へ: 列ごとに見出し・中身 60・脚注（WPT header-footer.tentative）
        TestBoxes.Box root = layout(table("break-inside:avoid", "break-inside:avoid", 240));
        assertPieces(TestBoxes.findAll(root, "h"), new float[]{0, 0, 0, 0}, null, "見出し");
        assertPieces(TestBoxes.findAll(root, "b"), new float[]{20, 20, 20, 20}, new float[]{60, 60, 60, 60}, "中身");
        assertPieces(TestBoxes.findAll(root, "f"), new float[]{80, 80, 80, 80}, null, "脚注");
    }

    @Test
    void aHeaderIsRepeatedAboveTheContinuedRows() {
        // 見出しだけ: 2 列目からも頭に見出しを置き、中身はその下から（WPT header.tentative）
        TestBoxes.Box root = layout(table("break-inside:avoid", null, 320));
        assertPieces(TestBoxes.findAll(root, "h"), new float[]{0, 0, 0, 0}, null, "見出し");
        assertPieces(TestBoxes.findAll(root, "b"), new float[]{20, 20, 20, 20}, new float[]{80, 80, 80, 80}, "中身");
    }

    @Test
    void aHeaderThatAllowsBreaksInsideIsNotRepeated() {
        // break-inside: auto の見出しは繰り返さない（中身は 2 列目の頭から）
        TestBoxes.Box root = layout(table(null, null, 320).replace("<div id=b", "<div id=h style='display:table-header-group'><div style='height:20px'></div></div><div id=b"));
        assertEquals(1, TestBoxes.findAll(root, "h").size(), "見出しは 1 つ");
        assertEquals(0, TestBoxes.findAll(root, "b").get(1).y(), 0.01f, "続く中身は列の頭から");
    }

    @Test
    void aHeaderTallerThanAQuarterOfTheColumnIsNotRepeated() {
        // 列の高さ 100 の 1/4 を超える見出し（30）は繰り返さない
        TestBoxes.Box root = layout(table("break-inside:avoid", null, 320).replace("<div style='height:20px'></div></div><div id=b",
                "<div style='height:30px'></div></div><div id=b"));
        assertEquals(1, TestBoxes.findAll(root, "h").size(), "見出しは 1 つ");
    }

    @Test
    void aTallMonolithicRowAfterTheHeaderIsNotPushedFromTheFirstColumn() {
        // 繰り返す見出しの直後で区切っても先へ進まない: 列より高い分けない行は 1 列目で見出しの後ろに置く（WPT
        // tall-monolithic-after-repeated-header.tentative）
        TestBoxes.Box root = layout("<div style='columns:2;column-fill:auto;gap:0;width:100px;height:100px'><div style='display:table;width:100%'>"
                + "<div id=h style='display:table-header-group;break-inside:avoid'><div style='height:20px'></div></div>"
                + "<div id=a style='contain:size;height:100px'></div><div id=c style='contain:size;height:100px'></div></div></div>");
        TestBoxes.Box a = TestBoxes.find(root, "a"), c = TestBoxes.find(root, "c");
        assertEquals(0, a.x(), 0.01f, "1 つ目の行は 1 列目");
        assertEquals(20, a.y(), 0.01f);
        assertEquals(50, c.x(), 0.01f, "2 つ目の行は 2 列目");
        assertEquals(20, c.y(), 0.01f, "見出しの下");
    }
}
