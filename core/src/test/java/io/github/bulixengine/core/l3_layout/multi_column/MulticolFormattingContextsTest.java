package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ③: 段組の列で flex・grid・表の容器を分ける（窓の方式のまま。項目・行・セルは組んだ位置で原子になり、同じ高さに並ぶものは上端の順に
 * 詰める平行の流れ）。合わせて、区切った箱の断片が列の下端まで伸びること（CSS Fragmentation 3 §4.4。送った分だけ高さ auto の箱が伸びる）、
 * {@code break-inside: avoid} が好みであること（丸ごと収まらなければ分ける）、{@code overflow: clip} の箱を分けること、終わった箱から
 * はみ出す中身がその列の下端まで続くことを確かめる。期待は Chrome と Firefox がどちらも合格する WPT css-break の各テストの絵から。
 */
class MulticolFormattingContextsTest {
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
    void aColumnFlexContainerIsSplitAcrossColumns() {
        // 高さ 400 の column flex（項目 50 と 350）を高さ 100 の 4 列へ（WPT css-break single-line-column-flex-fragmentation-001）
        TestBoxes.Box root = layout("<div style='columns:4;column-fill:auto;column-gap:0;height:100px;width:100px'>"
                + "<div id=f style='display:flex;flex-direction:column;height:400px;width:25px'>"
                + "<div id=a style='height:50px'></div><div id=b style='height:350px'></div></div></div>");
        List<TestBoxes.Box> f = TestBoxes.findAll(root, "f");
        assertEquals(4, f.size(), "容器は列ごとの断片");
        for (int i = 0; i < 4; i++) assertRect(f.get(i), 25 * i, 0, 25, 100);
        List<TestBoxes.Box> b = TestBoxes.findAll(root, "b");
        assertEquals(4, b.size());
        assertRect(b.get(0), 0, 50, 25, 50);
        assertRect(b.get(3), 75, 0, 25, 100);
    }

    @Test
    void itemsOfARowFlexLineAreSplitAtTheSameColumnBoundary() {
        // 行の flex の 2 つの項目（250）は平行の流れ: 同じ列の境で切れて、同じ列に並ぶ（WPT multi-line-row-flex-fragmentation-001）
        TestBoxes.Box root = layout("<div style='columns:3;column-fill:auto;column-gap:0;height:100px;width:150px'>"
                + "<div style='display:flex;width:50px'><div id=a style='height:250px;width:25px'></div><div id=b style='height:250px;width:25px'></div>"
                + "</div></div>");
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a"), b = TestBoxes.findAll(root, "b");
        assertEquals(3, a.size());
        assertEquals(3, b.size());
        for (int i = 0; i < 3; i++) {
            assertEquals(50 * i, a.get(i).x(), 0.01f);
            assertEquals(50 * i + 25, b.get(i).x(), 0.01f);
            assertEquals(a.get(i).h(), b.get(i).h(), 0.01f, "同じ高さで切れる " + i);
        }
        assertEquals(50, a.get(2).h(), 0.01f);
    }

    @Test
    void aMonolithicItemPushesItsWholeGridRow() {
        // 2 行の grid: 2 行目の分けない項目（contain: size の 80）は 1 列目の残り（60）に収まらないので、同じ行の項目ごと次の列へ
        TestBoxes.Box root = layout("<div style='columns:2;column-fill:auto;column-gap:0;height:100px;width:200px'>"
                + "<div style='display:grid;grid-template-columns:50px 50px'><div id=r1 style='height:40px'></div><div style='height:40px'></div>"
                + "<div id=r2a style='contain:size;height:80px'></div><div id=r2b>x</div></div></div>");
        assertRect(TestBoxes.find(root, "r1"), 0, 0, 50, 40);
        assertRect(TestBoxes.find(root, "r2a"), 100, 0, 50, 80);
        List<TestBoxes.Box> r2b = TestBoxes.findAll(root, "r2b");
        assertEquals(1, r2b.size(), "行の中の分けられる項目も一緒に送る");
        assertEquals(100 + 50, r2b.get(0).x(), 0.01f);
        assertEquals(0, r2b.get(0).y(), 0.01f);
    }

    @Test
    void tableRowsAreBalancedAcrossColumns() {
        // 4 行の表（各 1 行の字 20・border-spacing 0・セルのパディング 0）は 2 列に 2 行ずつ。表は列ごとの断片
        TestBoxes.Box root = layout("<style>td{padding:0}</style><div id=m style='columns:2;column-gap:0;width:200px'><table id=t style='border-spacing:0'>"
                + "<tr><td id=c1>a</td></tr><tr><td id=c2>b</td></tr><tr><td id=c3>c</td></tr><tr><td id=c4>d</td></tr></table></div>");
        assertEquals(40, TestBoxes.find(root, "m").h(), 0.01f);
        assertEquals(2, TestBoxes.findAll(root, "t").size());
        assertEquals(0, TestBoxes.find(root, "c2").x(), 0.01f);
        assertEquals(20, TestBoxes.find(root, "c2").y(), 0.01f);
        assertEquals(100, TestBoxes.find(root, "c3").x(), 0.01f);
        assertEquals(0, TestBoxes.find(root, "c3").y(), 0.01f);
        assertEquals(100, TestBoxes.find(root, "c4").x(), 0.01f);
        assertEquals(20, TestBoxes.find(root, "c4").y(), 0.01f);
    }

    @Test
    void anAutoHeightBoxBrokenByPushedContentFillsTheColumn() {
        // 高さ auto の項目の 2 行目（分けない 100）は 1 列目の残り（50）に収まらず次の列へ: 項目の 1 つ目の断片は列の下端まで伸びる
        // （送った分だけ伸びる。WPT single-line-column-flex-fragmentation-007）
        TestBoxes.Box root = layout("<div style='columns:2;column-gap:0;width:100px;height:100px'><div style='display:flex;flex-direction:column'>"
                + "<div id=i style='line-height:0'><div style='display:inline-block;width:50px;height:50px'></div>"
                + "<div style='display:inline-block;width:50px;height:100px'></div></div></div></div>");
        List<TestBoxes.Box> i = TestBoxes.findAll(root, "i");
        assertEquals(2, i.size());
        assertRect(i.get(0), 0, 0, 50, 100);
        assertRect(i.get(1), 50, 0, 50, 100);
    }

    @Test
    void aBoxWithASpecifiedHeightDoesNotGrowWhenContentIsPushed() {
        // 60 の位置の高さ 30 の箱: 分けない 2 つ目の子（50）は列の残りに収まらず次の列へ送られるが、箱の 1 つ目の断片は指定した高さ（30）を超えて
        // 列の下端（40）までは伸びない。高さ auto なら列の下端まで伸びる
        String kids = "<div style='contain:size;height:10px'></div><div style='contain:size;height:50px'></div>";
        TestBoxes.Box fixed = layout("<div style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'>"
                + "<div style='height:60px'></div><div id=d style='height:30px'>" + kids + "</div></div>");
        List<TestBoxes.Box> d = TestBoxes.findAll(fixed, "d");
        assertEquals(2, d.size());
        assertRect(d.get(0), 0, 60, 100, 30);
        TestBoxes.Box auto = layout("<div style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'>"
                + "<div style='height:60px'></div><div id=d>" + kids + "</div></div>");
        assertRect(TestBoxes.findAll(auto, "d").get(0), 0, 60, 100, 40);
    }

    @Test
    void emptySpaceAboveTheFirstFlexItemIsSplitAcrossColumns() {
        // align-content: flex-end で項目が下端にある高さ 200 の flex: 上の空きも列で切れ、容器の背景は 2 列に 100 ずつ
        // （WPT multi-line-row-flex-fragmentation-036）
        TestBoxes.Box root = layout("<div style='columns:2;column-gap:0;width:100px;height:100px'><div id=f style='display:flex;flex-wrap:wrap;"
                + "height:200px;align-content:flex-end;background:green'><div style='width:50px'></div><div style='width:50px'></div></div></div>");
        List<TestBoxes.Box> f = TestBoxes.findAll(root, "f");
        assertEquals(2, f.size());
        assertRect(f.get(0), 0, 0, 50, 100);
        assertRect(f.get(1), 50, 0, 50, 100);
    }

    @Test
    void balancedColumnsAreNoShorterThanTheTallestUnbreakableContent() {
        // 3 列: 分けない 100 の後ろに中身の無い 120 の箱。釣り合わせる高さは分けない最も高い中身（100）より低くしない: 列の最初にはみ出して置ける
        // 中身を収まったと数えると、列の高さが 73 に下がって後ろの箱を 73 と 47 に切ってしまう（WPT multi-line-row-flex-fragmentation-008）
        TestBoxes.Box root = layout("<div id=m style='columns:3;column-gap:0;width:150px'><div id=c style='contain:size;height:100px'></div>"
                + "<div id=b style='height:120px'></div></div>");
        assertEquals(100, TestBoxes.find(root, "m").h(), 0.01f);
        List<TestBoxes.Box> b = TestBoxes.findAll(root, "b");
        assertEquals(2, b.size());
        assertRect(b.get(0), 50, 0, 50, 100);
        assertRect(b.get(1), 100, 0, 50, 20);
    }

    @Test
    void anEmptyBoxThatAvoidsBreaksInsideIsPushedWholeOnlyWhenItFits() {
        // 4 列・高さ 100: 250 の break-inside: avoid の箱は丸ごと収まる列が無いので分け、次の 100 の箱は 3 列目の残り（50）でなく 4 列目へ丸ごと
        // （WPT single-line-column-flex-fragmentation-015）
        TestBoxes.Box root = layout("<div style='columns:4;column-fill:auto;column-gap:0;height:100px;width:100px'>"
                + "<div style='display:flex;flex-direction:column;width:25px'><div id=a style='height:250px;break-inside:avoid'></div>"
                + "<div id=b style='height:100px;break-inside:avoid'></div></div></div>");
        assertEquals(3, TestBoxes.findAll(root, "a").size());
        List<TestBoxes.Box> b = TestBoxes.findAll(root, "b");
        assertEquals(1, b.size());
        assertRect(b.get(0), 75, 0, 25, 100);
    }

    @Test
    void anAvoidBoxWithPaddingIsPushedWholeToTheNextColumn() {
        // 枠のパディングと 2 行を持つ break-inside: avoid の箱: 中の区切りを避ける印を、箱の前の区切りへ移さない（箱ごと 2 列目へ。
        // WPT multicol-overflow-clip-auto-sized の参照）
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'><div>a</div>"
                + "<div id=b style='break-inside:avoid;padding:2px'>b<br>c</div></div>");
        List<TestBoxes.Box> b = TestBoxes.findAll(root, "b");
        assertEquals(1, b.size(), "分けない");
        assertRect(b.get(0), 100, 0, 100, 44);
        assertEquals(44, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void aSpannerInsideAFlexGridOrTableDoesNotSpan() {
        // flex・grid・表の中は別の整形コンテキスト: column-span: all は効かず、容器と一緒に列に入る（WPT multicol-span-all-004）
        for (String open : new String[]{"<div style='display:flex'><div>", "<div style='display:grid'><div>", "<table><tr><td>"}) {
            String close = open.startsWith("<table") ? "</td></tr></table>" : "</div></div>";
            TestBoxes.Box root = layout("<div style='columns:2;column-gap:0;width:200px'><p>a</p>" + open
                    + "<div id=s style='column-span:all;height:10px'></div>" + close + "</div>");
            TestBoxes.Box s = TestBoxes.find(root, "s");
            assertTrue(s.w() <= 100.01f, open + " の中のスパナーは列の幅（全幅 200 でない）");
        }
    }

    @Test
    void anOverflowClipBoxIsSplitButAScrollContainerIsNot() {
        // overflow: clip はスクロールコンテナでないので分ける（WPT css-break overflow-clip-002）。overflow: hidden は分けない
        String lines = "a<br>b<br>c<br>d";
        TestBoxes.Box clip = layout("<div style='columns:2;column-gap:0;width:200px'><div id=d style='overflow:clip'>" + lines + "</div></div>");
        assertEquals(2, TestBoxes.findAll(clip, "d").size());
        TestBoxes.Box hidden = layout("<div style='columns:2;column-gap:0;width:200px'><div id=d style='overflow:hidden'>" + lines + "</div></div>");
        assertEquals(1, TestBoxes.findAll(hidden, "d").size());
        assertFalse(TestBoxes.find(hidden, "d").columnSlice());
    }

    @Test
    void aChildOverflowingItsBoxIsCountedAlikeWhenCollectingAndSlicing() {
        // 高さ 60 の箱の中の高さ 30 の子の 4 行（80）が子と箱をはみ出す: 集める側は箱の中身の下端を 80 と数えて余りの原子を足さず、切り出す側が
        // 子の箱の下端（30）で数えて余りの原子を足すと、原子の通し番号がずれて後ろの原子を取り違える（列の外の番号で落ちる）
        TestBoxes.Box root = layout("<div style='columns:2;column-fill:auto;column-gap:0;width:200px;height:60px'><div><div id=d style='height:60px'>"
                + "<div style='height:30px'>a<br>b<br>c<br>d</div></div><p id=x>x</p></div></div>");
        assertEquals(1, TestBoxes.findAll(root, "x").size());
        assertEquals(100, TestBoxes.find(root, "x").x(), 0.01f, "箱の後ろの段落は 2 列目");
    }

    @Test
    void contentOverflowingAFinishedBoxStaysInItsColumnUpToTheColumnBottom() {
        // 高さ 50 の箱からはみ出す 100 の子は、箱の後ろの区切り（50）でなく列の下端（100）まで 1 列目に続く。後ろの分けない grid は 2 列目
        // （WPT css-break grid-container-fragmentation-003）
        TestBoxes.Box root = layout("<div style='columns:2;column-gap:0;width:100px;height:100px'><div style='height:50px'>"
                + "<div id=c style='height:100px'></div></div><div id=g style='display:grid;height:100px;break-inside:avoid'></div></div>");
        List<TestBoxes.Box> c = TestBoxes.findAll(root, "c");
        assertEquals(1, c.size());
        assertRect(c.get(0), 0, 0, 50, 100);
        assertRect(TestBoxes.find(root, "g"), 50, 0, 50, 100);
    }
}
