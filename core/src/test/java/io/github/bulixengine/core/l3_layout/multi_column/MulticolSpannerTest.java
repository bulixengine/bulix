package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309: 段組の容器と同じ整形コンテキストの子孫の {@code column-span: all}（スパナー）は、入れ子の箱の中にあっても全幅に置き、その前後を別々の
 * 列の並びにする（CSS Multicol 1 §6.1）。スパナーの祖先は前後の列の並びで別々の断片になる。箱の中身の下の余り（指定した高さ）は列の下端で
 * 切る。スパナーの後ろの最後の列の並びは、確定した高さの残りを列の高さにする（§7）。
 */
class MulticolSpannerTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace} p{margin:0} .b{height:20px}</style>";

    private static String block(String id) {
        return "<div id=" + id + " class=b></div>";
    }

    /** 1 行（20px）の段落。行は高さで切らない。 */
    private static String line(String id) {
        return "<p id=" + id + ">x</p>";
    }

    private static void assertRect(TestBoxes.Box b, float x, float y, float w, float h) {
        assertEquals(x, b.x(), 0.01f, "x");
        assertEquals(y, b.y(), 0.01f, "y");
        assertEquals(w, b.w(), 0.01f, "w");
        assertEquals(h, b.h(), 0.01f, "h");
    }

    @Test
    void aSpannerInsideANestedBlockSpansAllColumns() {
        // a | c の列の並び、全幅のスパナー、d | e の列の並び。w はスパナーの前と後ろで別々の断片
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'>" + block("a")
                + "<div id=w>" + block("c") + "<div id=s style='column-span:all;height:30px'></div>" + block("d") + "</div>" + block("e") + "</div>",
                400, 300);
        assertRect(TestBoxes.find(root, "a"), 0, 0, 100, 20);
        assertRect(TestBoxes.find(root, "c"), 100, 0, 100, 20);
        assertRect(TestBoxes.find(root, "s"), 0, 20, 200, 30);
        assertRect(TestBoxes.find(root, "d"), 0, 50, 100, 20);
        assertRect(TestBoxes.find(root, "e"), 100, 50, 100, 20);
        assertEquals(70, TestBoxes.find(root, "m").h(), 0.01f);
        List<TestBoxes.Box> w = TestBoxes.findAll(root, "w");
        assertEquals(2, w.size(), "スパナーの前と後ろの断片");
        assertRect(w.get(0), 100, 0, 100, 20);
        assertRect(w.get(1), 0, 50, 100, 20);
        assertTrue(w.get(0).columnSlice() && w.get(1).columnSlice());
    }

    @Test
    void theSpannersAncestorKeepsItsTopEdgeBeforeAndItsBottomEdgeAfter() {
        // w（枠線 2）: 上の辺 + 行 c1 + 行 c2 | スパナー 30 | 行 d1 + 行 d2 + 下の辺。前の並びは 22 と 20、後ろの並びは 20 と 22（辺は隣の行と離さない）。
        // 並びの中で次の列へ続く断片は列の下端（釣り合わせた高さ 22）まで伸びる（CSS Fragmentation 3 §4.4。BX-309 ③）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'><div id=w style='border:2px solid #000'>"
                + line("c1") + line("c2") + "<div id=s style='column-span:all;height:30px'></div>" + line("d1") + line("d2") + "</div></div>",
                400, 300);
        assertRect(TestBoxes.find(root, "s"), 0, 22, 200, 30);
        assertEquals(74, TestBoxes.find(root, "m").h(), 0.01f);
        List<TestBoxes.Box> w = TestBoxes.findAll(root, "w");
        assertEquals(4, w.size());
        assertEquals(2, w.get(0).bT(), 0.01f, "先頭の断片だけが上の辺");
        assertEquals(0, w.get(0).bB(), 0.01f);
        for (int i = 1; i < 3; i++) {
            assertEquals(0, w.get(i).bT(), 0.01f, "途中の断片 " + i);
            assertEquals(0, w.get(i).bB(), 0.01f, "途中の断片 " + i);
        }
        assertEquals(0, w.get(3).bT(), 0.01f);
        assertEquals(2, w.get(3).bB(), 0.01f, "最後の断片だけが下の辺");
        assertRect(w.get(0), 0, 0, 100, 22);
        assertRect(w.get(1), 100, 0, 100, 20);
        assertRect(w.get(2), 0, 52, 100, 22);
        assertRect(w.get(3), 100, 52, 100, 22);
        assertRect(TestBoxes.find(root, "d1"), 2, 52, 96, 20);
        assertRect(TestBoxes.find(root, "d2"), 102, 52, 96, 20);
    }

    @Test
    void aSpannerInsideAnIndependentFormattingContextOrAFixedContainingBlockStaysInItsColumn() {
        for (String wrapper : new String[]{"overflow:hidden", "display:flow-root", "transform:scale(1)", "contain:paint", "filter:contrast(100%)"}) {
            TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'>" + block("a")
                    + "<div style='" + wrapper + "'><div id=s style='column-span:all;height:30px'></div></div></div>", 400, 300);
            // スパナーにならない（列の幅のまま）。中身の無い箱なので、列の下端で切れて次の列へ続いてよい（flow-root は分けられる箱）
            for (TestBoxes.Box s : TestBoxes.findAll(root, "s")) assertEquals(100, s.w(), 0.01f, wrapper + ": 列の幅のまま");
        }
    }

    @Test
    void aSpecifiedHeightIsSplitAtTheColumnBottom() {
        // 行 1 つ + 指定した高さ 100: 2 列に 50 ずつ（行の下の余りを列の下端で切る）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'><div id=d style='height:100px'>x</div></div>",
                400, 300);
        List<TestBoxes.Box> d = TestBoxes.findAll(root, "d");
        assertEquals(2, d.size());
        assertRect(d.get(0), 0, 0, 100, 50);
        assertRect(d.get(1), 100, 0, 100, 50);
        assertEquals(50, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void anEmptyBorderedBoxIsSplitBetweenItsEdges() {
        // 中身の無い箱（上の枠線 5 + 高さ 90 + 下の枠線 5 = 100）も、辺の間の余りで分ける
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'>"
                + "<div id=d style='border:5px solid #000;height:90px'></div></div>", 400, 300);
        List<TestBoxes.Box> d = TestBoxes.findAll(root, "d");
        assertEquals(2, d.size());
        assertEquals(50, d.get(0).h(), 0.01f);
        assertEquals(5, d.get(0).bT(), 0.01f);
        assertEquals(0, d.get(0).bB(), 0.01f);
        assertEquals(50, d.get(1).h(), 0.01f);
        assertEquals(0, d.get(1).bT(), 0.01f);
        assertEquals(5, d.get(1).bB(), 0.01f);
    }

    @Test
    void percentageHeightsOfAChildAndASpannerResolveAgainstTheContainer() {
        // 高さ 200 の容器: 子の 50%（100）は 2 列に 50 ずつ、スパナーの 50% は 100、後ろの子も 50 ずつ（計 200）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px;height:200px'>"
                + "<div id=a style='height:50%'></div><div id=s style='column-span:all;height:50%'></div><div id=b style='height:50%'></div></div>",
                400, 300);
        assertRect(TestBoxes.find(root, "s"), 0, 50, 200, 100);
        List<TestBoxes.Box> b = TestBoxes.findAll(root, "b");
        assertEquals(2, b.size());
        assertRect(b.get(0), 0, 150, 100, 50);
        assertRect(b.get(1), 100, 150, 100, 50);
    }

    @Test
    void theLastRowAfterASpannerFillsTheRemainingHeight() {
        // column-fill: auto・高さ 100: スパナー 40 の後ろの残り 60 を列の高さにして順に埋める（釣り合わせない）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;column-fill:auto;width:200px;height:100px'>"
                + "<div id=s style='column-span:all;height:40px'></div><div id=d style='height:100px'></div></div>", 400, 300);
        List<TestBoxes.Box> d = TestBoxes.findAll(root, "d");
        assertEquals(2, d.size());
        assertRect(d.get(0), 0, 40, 100, 60);
        assertRect(d.get(1), 100, 40, 100, 40);
    }

    @Test
    void aBalancedLastRowIsCappedByTheRemainingHeight() {
        // balance・高さ 100: スパナー 70 の後ろの残り 30。子 120 は 2 列に収まらず、30 ずつ 4 列（はみ出す列へ）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px;height:100px'>"
                + "<div id=s style='column-span:all;height:70px'></div><div id=d style='height:120px'></div></div>", 400, 300);
        List<TestBoxes.Box> d = TestBoxes.findAll(root, "d");
        assertEquals(4, d.size());
        for (int i = 0; i < 4; i++) {
            assertEquals(100 * i, d.get(i).x(), 0.01f, "列 " + i);
            assertEquals(70, d.get(i).y(), 0.01f, "列 " + i);
            assertEquals(30, d.get(i).h(), 0.01f, "列 " + i);
        }
    }

    @Test
    void columnRulesAfterTheLastSpannerReachTheContentBottom() {
        // 高さ 200: スパナー 50 の後ろの並びの中身は 40（20 ずつ）でも、線は内容ボックスの下端（残り 150）まで伸びる
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;column-rule:2px solid #000;width:200px;height:200px'>"
                + "<div id=s style='column-span:all;height:50px'></div>" + block("a") + block("b") + "</div>", 400, 300);
        float[][] rules = TestBoxes.find(root, "m").columnRules();
        assertEquals(1, rules.length);
        assertEquals(50, rules[0][1], 0.01f, "線の上端はスパナーの下");
        assertEquals(150, rules[0][3], 0.01f, "線は内容ボックスの下端まで");
    }
}
