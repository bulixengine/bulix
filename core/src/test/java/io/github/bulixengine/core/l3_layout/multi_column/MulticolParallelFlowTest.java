package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ②（⑧ で上から組む断片化へ移した）: float の中身は外の流れと並ぶ平行の流れとして同じ区切りの線で切れ、流れの外の子（包含ブロックが置いた箱）・外側の {@code ::marker} を持つ箱も分けて、それらは上端の入る列の断片が持つ。
 * 段組の容器が置く流れの外の子孫の静的位置は、それが入る列へ写す。
 */
class MulticolParallelFlowTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace} p{margin:0}</style>";

    private static TestBoxes.Box layout(String html) {
        return TestBoxes.layout(CSS + html, 400, 400);
    }

    private static void assertRect(TestBoxes.Box b, float x, float y, float w, float h) {
        assertEquals(x, b.x(), 0.01f, "x");
        assertEquals(y, b.y(), 0.01f, "y");
        assertEquals(w, b.w(), 0.01f, "w");
        assertEquals(h, b.h(), 0.01f, "h");
    }

    @Test
    void aFloatWithLinesIsSplitAcrossColumnsBesideTheInFlowContent() {
        // float の 4 行（80）と横の段落 1 行: 2 列に 40 ずつ。段落は float の横の最初の列に残る
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'><div id=f style='float:left;width:50px'>"
                + "<p>a</p><p>b</p><p>c</p><p>d</p></div><p id=x>x</p></div>");
        List<TestBoxes.Box> f = TestBoxes.findAll(root, "f");
        assertEquals(2, f.size(), "float の列ごとの断片");
        assertRect(f.get(0), 0, 0, 50, 40);
        assertRect(f.get(1), 100, 0, 50, 40);
        assertTrue(f.get(0).columnSlice() && f.get(1).columnSlice());
        assertRect(TestBoxes.find(root, "x"), 0, 0, 100, 20);
        assertEquals(40, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void aFloatBeforeASpannerIsBalancedInTheRowAboveIt() {
        // 中身の無い float（180）は 2 列に 90 ずつ。子の中のスパナーはその下（90）。float はスパナーの後ろに高さを足さない（WPT
        // spanner-in-child-after-parallel-flow-001）
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:100px'><div id=f style='float:left;width:50px;height:180px'></div>"
                + "<div><div id=s style='column-span:all;height:10px'></div></div></div>");
        List<TestBoxes.Box> f = TestBoxes.findAll(root, "f");
        assertEquals(2, f.size());
        assertRect(f.get(0), 0, 0, 50, 90);
        assertRect(f.get(1), 50, 0, 50, 90);
        assertRect(TestBoxes.find(root, "s"), 0, 90, 100, 10);
        assertEquals(100, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void aFloatReachingBelowTheSpannerAddsNoSpaceAfterTheLastRow() {
        // 1 列: float（225）と 65 の箱の後ろのスパナーは 225 に置き、容器も 225（WPT float-with-line-after-spanner）
        TestBoxes.Box root = layout("<div id=m style='columns:1;width:225px'><div style='float:left;width:50px;height:225px'></div>"
                + "<div style='height:65px'></div><div id=s style='column-span:all'></div><div></div></div>");
        assertEquals(225, TestBoxes.find(root, "s").y(), 0.01f);
        assertEquals(225, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void aListItemWithAnOutsideMarkerIsSplitAndOnlyTheFirstFragmentHasTheMarker() {
        TestBoxes.Box root = layout("<ul id=m style='columns:2;column-gap:0;width:200px;margin:0;padding:0 0 0 40px'>"
                + "<li id=l>a<br>b<br>c<br>d</li></ul>");
        List<TestBoxes.Box> l = TestBoxes.findAll(root, "l");
        assertEquals(2, l.size(), "項目の列ごとの断片");
        assertRect(l.get(0), 40, 0, 100, 40);
        assertRect(l.get(1), 140, 0, 100, 40);
        assertEquals(1, markers(l.get(0)), "最初の断片がマーカーを持つ");
        assertEquals(0, markers(l.get(1)), "続きの断片はマーカーを持たない");
    }

    private static int markers(TestBoxes.Box b) {
        int n = 0;
        for (TestBoxes.Box c : b.paintChildren()) if (c.key.endsWith("_marker")) n++;
        return n;
    }

    @Test
    void anAbsoluteChildGoesToTheFragmentOfItsContainingBlockThatHoldsItsTop() {
        // 相対位置の箱（4 行 80）は 2 列に分かれる。top:50 の子は 2 つ目の断片（列の上端 40）の 10 に
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'><div id=r style='position:relative'>"
                + "<p>a</p><p>b</p><p>c</p><p>d</p><div id=a style='position:absolute;top:50px;left:10px;width:20px;height:10px'></div></div></div>");
        List<TestBoxes.Box> r = TestBoxes.findAll(root, "r");
        assertEquals(2, r.size(), "包含ブロックも分ける");
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a");
        assertEquals(1, a.size(), "流れの外の子は 1 つの断片だけが持つ");
        assertRect(a.get(0), 110, 10, 20, 10);
    }

    @Test
    void theStaticPositionOfAnAbsoluteDescendantMovesIntoItsColumn() {
        // 5 行を 3 と 2 に分ける。d と e の間の静的位置（組んだ中身の 80）は 2 つ目の列の 20
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px;position:relative'><p>a</p><p>b</p><p>c</p><p>d</p>"
                + "<div id=a style='position:absolute;width:20px;height:10px'></div><p>e</p></div>");
        assertRect(TestBoxes.find(root, "a"), 100, 20, 20, 10);
    }

    @Test
    void anAbsoluteBoxBeforeAPushedSiblingStaysInTheColumnBeforeTheBreak() {
        // 列の高さ 100: 30 の箱の後ろの 80 の避けたい箱は 2 列目へ送られる。その間の流れの外の箱の静的位置（組んだ中身の 30）は、区切りが
        // 次の流れの中の子の前にあるので 1 列目の 30 に残る（BX-309 ⑨。WPT css-break multi-line-row-flex-fragmentation-021）
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;column-fill:auto;width:200px;height:100px;position:relative'>"
                + "<div style='height:30px'></div><div id=a style='position:absolute;width:20px;height:70px'></div>"
                + "<div id=b style='height:80px;break-inside:avoid'></div></div>");
        assertRect(TestBoxes.find(root, "b"), 100, 0, 100, 80);
        assertRect(TestBoxes.find(root, "a"), 0, 30, 20, 70);
    }

    @Test
    void anAbsoluteBoxInsideAPushedSiblingMovesWithIt() {
        // 同じ位置でも、送られた箱の中の最初の流れの外の箱は箱と一緒に 2 列目の上端へ（区切りはその箱の前）
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;column-fill:auto;width:200px;height:100px;position:relative'>"
                + "<div style='height:30px'></div><div id=b style='height:80px;break-inside:avoid'>"
                + "<div id=a style='position:absolute;width:20px;height:10px'></div></div></div>");
        assertRect(TestBoxes.find(root, "b"), 100, 0, 100, 80);
        assertRect(TestBoxes.find(root, "a"), 100, 0, 20, 10);
    }

    @Test
    void aZeroHeightBoxSplitsTheContentOverflowingIt() {
        // 高さ 0 の箱の中の 90 と強制の区切りの後ろの 90: 2 列に分かれ、スパナーはその下（WPT spanner-in-child-after-parallel-flow-004）
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:100px'><div style='height:0'><div id=a style='height:90px'></div>"
                + "<div id=b style='break-before:column;height:90px'></div></div><div id=s style='column-span:all;height:10px'></div></div>");
        assertRect(TestBoxes.find(root, "a"), 0, 0, 50, 90);
        assertRect(TestBoxes.find(root, "b"), 50, 0, 50, 90);
        assertRect(TestBoxes.find(root, "s"), 0, 90, 100, 10);
        assertEquals(100, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void siblingsAfterAnOverflowingChildShareItsColumnWindows() {
        // 4 列・高さ 40 の箱の中の 140 と 60（はみ出す）、後ろの兄弟 100 と 60。列の窓は 50 ずつ（中身の上端の順に詰める）: 後ろの兄弟 100 は 40〜140
        // の位置から 1・2・3 列目にまたがる（WPT multicol-span-all-children-height-011）
        TestBoxes.Box root = layout("<div id=m style='columns:4;column-gap:0;width:100px'><div style='height:40px'><div style='height:140px'></div>"
                + "<div id=o style='height:60px'></div></div><div id=g style='height:100px'></div><div style='height:60px'></div>"
                + "<div id=s style='column-span:all;height:50px'></div></div>");
        List<TestBoxes.Box> g = TestBoxes.findAll(root, "g");
        assertEquals(3, g.size());
        assertRect(g.get(0), 0, 40, 25, 10);
        assertRect(g.get(1), 25, 0, 25, 50);
        assertRect(g.get(2), 50, 0, 25, 40);
        List<TestBoxes.Box> o = TestBoxes.findAll(root, "o");
        assertEquals(2, o.size());
        assertRect(o.get(0), 50, 40, 25, 10);
        assertRect(o.get(1), 75, 0, 25, 50);
        assertEquals(50, TestBoxes.find(root, "s").y(), 0.01f);
    }

    @Test
    void aSpecifiedHeightDoesNotCountTheSpannersInside() {
        // 高さ 450 の箱の中の 200・スパナー 50・200・スパナー 50・200: 箱の高さは列の断片だけで数え（100 ずつ 4 つで 400）、3 つ目の並びの最初の
        // 列に残りの 50（WPT multicol-span-all-children-height-004a）
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:400px'><div id=c style='height:450px'>"
                + "<div style='height:200px'></div><div style='column-span:all;height:50px'></div><div style='height:200px'></div>"
                + "<div style='column-span:all;height:50px'></div><div style='height:200px'></div></div></div>");
        List<TestBoxes.Box> c = TestBoxes.findAll(root, "c");
        assertEquals(6, c.size());
        for (int i = 0; i < 4; i++) assertEquals(100, c.get(i).h(), 0.01f, "断片 " + i);
        assertRect(c.get(4), 0, 300, 200, 50);
        assertEquals(0, c.get(5).h(), 0.01f, "最後の列は箱の下端の後ろ");
    }
}
