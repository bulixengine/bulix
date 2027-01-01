package io.github.bulixengine.core.l3_layout.multi_column;

import io.github.bulixengine.core.l5_host.document_loading.Document;
import io.github.bulixengine.core.l5_host.document_loading.DocumentLoader;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.live_view.frame_pipeline.FrameRender;
import io.github.bulixengine.core.l5_host.live_view.scroll_state.ScrollState;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 段組（multicol。BX-024。BX-185 で新経路に作り直した）。期待値は Edge 156 ヘッドレスの {@code getBoundingClientRect} と {@code Range} の実測。
 * 文字の幅に依存しないよう、行は {@code line-height: 20px} と {@code <br>} で作り、位置は列の x と行の順で見る。
 * ブラウザは行を持たない空のブロックも途中で分けるが、このエンジンは分けないので、そこが割り切れる高さで比べる。
 */
public class MulticolTest {
    private static final int VIEWPORT_W = 400;
    private static final int VIEWPORT_H = 300;
    private static final String CSS = "<style>body{margin:0;font:16px/20px monospace} .b{height:20px} p{margin:0}</style>";

    @Test
    public void testBalancedColumnsFillTopToBottom() {
        TestBoxes.Box root = layout("<div id=m style='columns:3;column-gap:0;width:300px'>" + blocks("a", "b", "c", "d", "e", "f") + "</div>");
        assertRect(root, "a", 0, 0, 100, 20);
        assertRect(root, "b", 0, 20, 100, 20);
        assertRect(root, "c", 100, 0, 100, 20);
        assertRect(root, "d", 100, 20, 100, 20);
        assertRect(root, "e", 200, 0, 100, 20);
        assertRect(root, "f", 200, 20, 100, 20);
        assertEquals(40, find(root, "m").h(), 0.01f);
    }

    @Test
    public void testDefaultGapIsOneEm() {
        TestBoxes.Box root = layout("<div id=m style='column-count:3;width:300px'>" + blocks("a", "b", "c") + "</div>");
        assertRect(root, "a", 0, 0, 89.33f, 20);
        assertRect(root, "b", 105.33f, 0, 89.33f, 20);
        assertRect(root, "c", 210.67f, 0, 89.33f, 20);
    }

    @Test
    public void testColumnWidthDecidesTheCount() {
        TestBoxes.Box root = layout("<div id=m style='column-width:100px;column-gap:0;width:350px'>" + blocks("a", "b", "c") + "</div>");
        assertRect(root, "a", 0, 0, 116.67f, 20);
        assertRect(root, "b", 116.67f, 0, 116.67f, 20);
        assertRect(root, "c", 233.33f, 0, 116.67f, 20);
    }

    @Test
    public void testColumnCountIsCappedByColumnWidth() {
        // 幅 250 に 100px の列は 2 本しか入らない（count: 5 でも 2 列）
        TestBoxes.Box root = layout("<div id=m style='columns:5 100px;column-gap:0;width:250px'>" + blocks("a", "b") + "</div>");
        assertRect(root, "a", 0, 0, 125, 20);
        assertRect(root, "b", 125, 0, 125, 20);
    }

    @Test
    public void testColumnFillAutoFillsToTheHeight() {
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:60px;width:200px'>"
                + blocks("a", "b", "c", "d", "e") + "</div>");
        assertRect(root, "c", 0, 40, 100, 20);
        assertRect(root, "d", 100, 0, 100, 20);
        assertRect(root, "e", 100, 20, 100, 20);
        assertEquals(60, find(root, "m").h(), 0.01f);
    }

    @Test
    public void testColumnSpanAllBreaksTheColumns() {
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;width:200px'>" + blocks("a", "b")
                + "<div id=s style='column-span:all;height:30px'></div>" + blocks("c", "d") + "</div>");
        assertRect(root, "a", 0, 0, 100, 20);
        assertRect(root, "b", 100, 0, 100, 20);
        assertRect(root, "s", 0, 20, 200, 30);
        assertRect(root, "c", 0, 50, 100, 20);
        assertRect(root, "d", 100, 50, 100, 20);
        assertEquals(70, find(root, "m").h(), 0.01f);
    }

    @Test
    public void testOwnInlineContentBreaksBetweenLines() {
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;width:200px'><span id=t>l1<br>l2<br>l3<br>l4<br>l5<br>l6<br>l7</span></div>");
        List<float[]> lines = lineOrigins(root, "t");
        assertEquals(7, lines.size());
        // 4 行 + 3 行。2 列目は 1 列目の先頭と同じ高さから始まる
        for (int i = 0; i < 4; i++) assertEquals(0, lines.get(i)[0], 0.01f, "line " + i);
        for (int i = 4; i < 7; i++) assertEquals(100, lines.get(i)[0], 0.01f, "line " + i);
        assertEquals(lines.get(0)[1], lines.get(4)[1], 0.01f);
        assertEquals(lines.get(0)[1] + 60, lines.get(3)[1], 0.01f);
        assertEquals(80, find(root, "m").h(), 0.01f);
    }

    @Test
    public void testBlockChildrenGoToSeparateColumns() {
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;width:200px'>"
                + "<p id=p1>a1<br>a2<br>a3<br>a4</p><p id=p2>b1<br>b2<br>b3<br>b4</p></div>");
        assertEquals(80, find(root, "m").h(), 0.01f);
        for (float[] o : lineOrigins(root, "p2")) assertEquals(100, o[0], 0.01f);
        for (float[] o : lineOrigins(root, "p1")) assertEquals(0, o[0], 0.01f);
    }

    @Test
    public void testParagraphIsSplitAcrossColumns() {
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:10px;width:210px'>"
                + "<p id=p1>a1<br>a2<br>a3<br>a4<br>a5</p></div>");
        List<float[]> lines = lineOrigins(root, "p1");
        assertEquals(5, lines.size());
        for (int i = 0; i < 3; i++) assertEquals(0, lines.get(i)[0], 0.01f);
        for (int i = 3; i < 5; i++) assertEquals(110, lines.get(i)[0], 0.01f);
        assertEquals(lines.get(0)[1], lines.get(3)[1], 0.01f);
        assertEquals(60, find(root, "m").h(), 0.01f);
    }

    @Test
    public void testContainerContentBoxIsTheOrigin() {
        // 段組の前後にブロックがあっても、列はコンテナの内容ボックスから
        TestBoxes.Box root = layout("<div style='height:7px'></div><div id=m style='columns:2;column-gap:0;width:200px;padding:5px'>"
                + blocks("a", "b") + "</div><div id=after style='height:10px'></div>");
        assertRect(root, "a", 0, 0, 100, 20);
        assertRect(root, "b", 100, 0, 100, 20);
        assertEquals(7 + 5 + 20 + 5, find(root, "after").y(), 0.01f);
    }

    @Test
    public void testColumnRuleSitsInTheMiddleOfTheGap() {
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:10px;column-rule:2px solid red;width:210px'>"
                + blocks("a", "b") + "</div>");
        TestBoxes.Box m = find(root, "m");
        assertNotNull(m.columnRules());
        assertEquals(1, m.columnRules().length);
        float[] rule = m.columnRules()[0];
        assertEquals(m.x() + 104, rule[0], 0.01f);
        assertEquals(2, rule[2], 0.01f);
        assertEquals(20, rule[3], 0.01f);
    }

    @Test
    public void testNoRuleWithoutStyle() {
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:10px;column-rule-width:2px;width:210px'>" + blocks("a", "b") + "</div>");
        assertNull(find(root, "m").columnRules());
    }

    @Test
    public void testPlainBlockHasNoColumns() {
        TestBoxes.Box root = layout("<div id=m style='width:300px'>" + blocks("a", "b") + "</div>");
        assertRect(root, "b", 0, 20, 300, 20);
    }

    @Test
    public void testDecoratedBlockIsNotSplit() {
        // 背景を持つブロックは 1 つの単位。2 つ目は次の列へ
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;width:200px'>"
                + "<div id=x style='background:#ccc'><div class=b></div><div class=b></div></div>"
                + "<div id=y style='background:#ccc'><div class=b></div><div class=b></div></div></div>");
        assertRect(root, "x", 0, 0, 100, 40);
        assertRect(root, "y", 100, 0, 100, 40);
        assertTrue(find(root, "m").h() >= 40 - 0.01f);
    }

    // ==========================================

    // ---- 断片化の制御（BX-309。CSS Fragmentation 3）----

    private static String blocksWith(String attr, String... ids) {
        StringBuilder sb = new StringBuilder();
        for (String id : ids) sb.append("<div id=").append(id).append(" class=b").append(id.equals("b") ? attr : "").append("></div>");
        return sb.toString();
    }

    @Test
    public void testBreakBeforeColumnForcesANewColumn() {
        // 均等に分けると a・b | c だが、b の前の強制の区切りで a | b・c になる
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'>"
                + blocksWith(" style='break-before:column'", "a", "b", "c") + "</div>");
        assertRect(root, "a", 0, 0, 100, 20);
        assertRect(root, "b", 100, 0, 100, 20);
        assertRect(root, "c", 100, 20, 100, 20);
        assertEquals(40, find(root, "m").h(), 0.01f);
    }

    @Test
    public void testBreakAfterForcesANewColumn() {
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'>"
                + "<div id=a class=b style='break-after:column'></div>" + blocks("b", "c") + "</div>");
        assertRect(root, "a", 0, 0, 100, 20);
        assertRect(root, "b", 100, 0, 100, 20);
        assertRect(root, "c", 100, 20, 100, 20);
    }

    @Test
    public void testPageAndAlwaysBreaksAlsoBreakColumns() {
        // ページの区切りは内側の段組の列の区切りでもある（CSS Fragmentation 3 §3.1）
        for (String v : new String[]{"always", "all", "page", "left", "right", "recto", "verso"}) {
            TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'>"
                    + blocksWith(" style='break-before:" + v + "'", "a", "b", "c") + "</div>");
            assertRect(root, "b", 100, 0, 100, 20);
            assertRect(root, "a", 0, 0, 100, 20);
        }
    }

    @Test
    public void testAvoidValuesDoNotForceBreaks() {
        for (String v : new String[]{"auto", "avoid", "avoid-column", "avoid-page", "region"}) {
            TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:40px;width:200px'>"
                    + blocksWith(" style='break-before:" + v + "'", "a", "b", "c") + "</div>");
            assertRect(root, "b", 0, 20, 100, 20); // 自然な a・b | c のまま
            assertRect(root, "c", 100, 0, 100, 20);
        }
    }

    @Test
    public void testForcedBreakOnAFirstChildPropagatesToTheParent() {
        // 入れ子の最初の子の break-before は、親の前の区切りになる
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'>" + blocks("a")
                + "<div id=w><div id=b class=b style='break-before:column'></div></div></div>");
        assertRect(root, "a", 0, 0, 100, 20);
        assertRect(root, "b", 100, 0, 100, 20);
    }

    @Test
    public void testBreakBeforeAvoidMovesTheBreakEarlier() {
        // 高さ 60 の列に a・b・c|d・e が自然だが、d の前の区切りを避けるので a・b | c・d・e
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:60px;width:200px'>"
                + "<div id=a class=b></div><div id=b class=b></div><div id=c class=b></div>"
                + "<div id=d class=b style='break-before:avoid'></div><div id=e class=b></div></div>");
        assertRect(root, "b", 0, 20, 100, 20);
        assertRect(root, "c", 100, 0, 100, 20);
        assertRect(root, "d", 100, 20, 100, 20);
        assertRect(root, "e", 100, 40, 100, 20);
    }

    @Test
    public void testBreakAfterAvoidMovesTheBreakEarlier() {
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:60px;width:200px'>"
                + "<div id=a class=b></div><div id=b class=b></div><div id=c class=b style='break-after:avoid'></div>"
                + "<div id=d class=b></div><div id=e class=b></div></div>");
        assertRect(root, "b", 0, 20, 100, 20);
        assertRect(root, "c", 100, 0, 100, 20);
    }

    @Test
    public void testAvoidIsGivenUpWhenNothingElseCanBreak() {
        // どの区切りも避けたい列は、避けずに今の位置で区切る
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:40px;width:200px'>"
                + "<div id=a class=b></div><div id=b class=b style='break-before:avoid'></div><div id=c class=b style='break-before:avoid'></div></div>");
        assertRect(root, "b", 0, 20, 100, 20);
        assertRect(root, "c", 100, 0, 100, 20);
    }

    @Test
    public void testForcedBreakBeatsAvoid() {
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'>" + blocks("a")
                + "<div id=b class=b style='break-before:column;break-after:avoid'></div><div id=c class=b style='break-before:avoid'></div></div>");
        assertRect(root, "b", 100, 0, 100, 20);
    }

    @Test
    public void testBreakInsideAvoidColumnKeepsTheBoxWhole() {
        // 3 行の p は高さ 60 の列で a の後ろに割れるが、break-inside: avoid-column なら次の列へ丸ごと移る
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:60px;width:200px'>"
                + "<div id=a class=b></div><p id=p style='break-inside:avoid-column'>x1<br>x2<br>x3</p></div>");
        for (float[] o : lineOrigins(root, "p")) assertEquals(100, o[0], 0.01f);
    }

    @Test
    public void testBreakInsideAvoidIsDroppedWhenTheBoxDoesNotFitAWholeColumn() {
        // BX-309 ③: 避けるのは好み。3 行の p（60）は高さ 40 の列に丸ごと収まらないので、次の列へ送った後でそこで割れる（CSS Fragmentation 3 §3.2）
        TestBoxes.Box root = layout("<div id=m style='column-count:3;column-gap:0;column-fill:auto;height:40px;width:300px'>"
                + "<div id=a class=b></div><p id=p style='break-inside:avoid-column'>x1<br>x2<br>x3</p></div>");
        List<float[]> lines = lineOrigins(root, "p");
        assertEquals(100, lines.get(0)[0], 0.01f, "丸ごと送る");
        assertEquals(100, lines.get(1)[0], 0.01f);
        assertEquals(200, lines.get(2)[0], 0.01f, "収まらない分は次の列へ");
    }

    @Test
    public void testBreakInsideAvoidPageDoesNotKeepTheBoxWholeInColumns() {
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:60px;width:200px'>"
                + "<p id=p style='break-inside:avoid-page'>x1<br>x2<br>x3<br>x4</p></div>");
        List<float[]> lines = lineOrigins(root, "p");
        assertEquals(0, lines.get(0)[0], 0.01f);
        assertEquals(100, lines.get(3)[0], 0.01f);
    }

    @Test
    public void testOrphansKeepLinesAtTheTopOfAColumn() {
        // 1 行目で列が切れる位置は orphans: 2（既定）に反するので、段落ごと次の列へ
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:60px;width:200px'>"
                + "<div id=a class=b></div><p id=p>x1<br>x2<br>x3</p></div>");
        for (float[] o : lineOrigins(root, "p")) assertEquals(100, o[0], 0.01f);
    }

    @Test
    public void testOrphansOneAllowsASingleLineAtTheBottom() {
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:40px;width:200px'>"
                + "<div id=a class=b></div><p id=p style='orphans:1'>x1<br>x2<br>x3</p></div>");
        List<float[]> lines = lineOrigins(root, "p");
        assertEquals(0, lines.get(0)[0], 0.01f);
        assertEquals(100, lines.get(1)[0], 0.01f);
    }

    @Test
    public void testWidowsPullLinesToTheNextColumn() {
        // 5 行は 3 | 2 に割れるが、widows: 3 なら 2 | 3
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:60px;width:200px'>"
                + "<p id=p style='widows:3'>x1<br>x2<br>x3<br>x4<br>x5</p></div>");
        List<float[]> lines = lineOrigins(root, "p");
        assertEquals(5, lines.size());
        for (int i = 0; i < 2; i++) assertEquals(0, lines.get(i)[0], 0.01f);
        for (int i = 2; i < 5; i++) assertEquals(100, lines.get(i)[0], 0.01f);
    }

    @Test
    public void testWidowsAreInheritedFromTheContainer() {
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:60px;width:200px;widows:3'>"
                + "<p id=p>x1<br>x2<br>x3<br>x4<br>x5</p></div>");
        List<float[]> lines = lineOrigins(root, "p");
        assertEquals(0, lines.get(1)[0], 0.01f);
        assertEquals(100, lines.get(2)[0], 0.01f);
    }

    @Test
    public void testOrphansAndWidowsNeverCreateEmptyColumnsOrLoop() {
        // どちらも満たせない（3 行に orphans: 3・widows: 3）。列の高さ 40 でも落ちず、行は全て置かれる
        TestBoxes.Box root = layout("<div id=m style='column-count:2;column-gap:0;column-fill:auto;height:40px;width:200px'>"
                + "<p id=p style='orphans:3;widows:3'>x1<br>x2<br>x3</p></div>");
        assertEquals(3, lineOrigins(root, "p").size());
    }

    @Test
    public void testForcedBreaksDoNotChangeTheColumnCountContract() {
        // 強制の区切りが列の数より多くても、足りない分は右へはみ出す列になる（落ちない）
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'>"
                + "<div id=a class=b></div><div id=b class=b style='break-before:column'></div><div id=c class=b style='break-before:column'></div></div>");
        assertRect(root, "a", 0, 0, 100, 20);
        assertRect(root, "b", 100, 0, 100, 20);
        assertRect(root, "c", 200, 0, 100, 20);
    }

    @Test
    public void testForcedBreakAtTheStartOfAColumnMakesNoEmptyColumn() {
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'>"
                + "<div id=a class=b style='break-before:column'></div><div id=b class=b></div></div>");
        assertRect(root, "a", 0, 0, 100, 20);
    }

    private static String blocks(String... ids) {
        StringBuilder sb = new StringBuilder();
        for (String id : ids) sb.append("<div id=").append(id).append(" class=b></div>");
        return sb.toString();
    }

    /** {@code m}（段組コンテナ）の内容ボックスの左上を原点とした位置と大きさで比べる。 */
    private static void assertRect(TestBoxes.Box root, String id, float x, float y, float w, float h) {
        TestBoxes.Box b = find(root, id);
        assertNotNull(b, id);
        TestBoxes.Box m = find(root, "m");
        float ox = m.x() + m.bL() + m.pL(), oy = m.y() + m.bT() + m.pT();
        assertEquals(x, b.x() - ox, 0.02f, id + ".x");
        assertEquals(y, b.y() - oy, 0.02f, id + ".y");
        assertEquals(w, b.w(), 0.02f, id + ".w");
        assertEquals(h, b.h(), 0.02f, id + ".h");
    }

    /** 要素の下のテキスト断片（行ごと）の左上。{@code m} の内容ボックスが原点。列ごとに切り出した断片を全て文書順に辿る。 */
    private static List<float[]> lineOrigins(TestBoxes.Box root, String id) {
        List<float[]> out = new ArrayList<>();
        TestBoxes.Box m = find(root, "m");
        for (TestBoxes.Box box : TestBoxes.findAll(root, id)) collectFragments(box, m.x() + m.bL() + m.pL(), m.y() + m.bT() + m.pT(), out);
        return out;
    }

    private static void collectFragments(TestBoxes.Box box, float ox, float oy, List<float[]> out) {
        float bx = box.runsX(), by = box.runsY();
        for (var f : box.runs()) {
            if (f.isText() && !f.text().isBlank()) out.add(new float[]{f.x() + bx - ox, f.y() + by - oy});
        }
        for (TestBoxes.Box child : TestBoxes.elements(box)) collectFragments(child, ox, oy, out);
    }

    private static TestBoxes.Box layout(String html) {
        Document doc = DocumentLoader.parseDocument(CSS + html, "", VIEWPORT_W, VIEWPORT_H);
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
