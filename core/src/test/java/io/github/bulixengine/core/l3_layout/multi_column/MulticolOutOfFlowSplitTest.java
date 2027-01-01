package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ⑥: 段組の列をまたぐ流れの外の箱（{@code position: absolute}）を列で分ける（{@code OofSplit}。BX-309 ⑧ で上から組む断片化へ移した。CSS Fragmentation 3 §4・CSS Position 3 §3.5）。
 * <ul>
 *   <li>上端の入る列から、器（列）の並びの高さで順に切って後ろの列へ続ける。高さの確定した段組は最後の列の右へはみ出す列を足す（WPT
 *       out-of-flow-in-multicolumn-001・-003）。</li>
 *   <li>スパナーは器ではなく、箱は後ろの列の並びへ続く。高さ auto の段組は列を足さず、最後の器の下へはみ出す（WPT
 *       column-balancing-with-span-and-oof-001・out-of-flow-in-multicolumn-084）。</li>
 *   <li>釣り合わせる最後の列の並びは、そこから始まる流れの外の箱も列の数に収まる高さまで上げる（WPT -069・-070）。</li>
 *   <li>器の途中から始まる箱の最初の {@code break-inside: avoid} の中身が器の残りに収まらなければ、箱の始まりだけを置いて中身を次の器へ送る（-099）。</li>
 *   <li>段組の容器から包含ブロックまでの箱が重なりの文脈・切り抜きを持てば分けない（分けた断片に効果が掛からなくなる。制約）。</li>
 * </ul>
 */
class MulticolOutOfFlowSplitTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace} div{box-sizing:border-box}</style>";
    private static final String REL = "<div style='position:relative'>";

    private static void assertRect(TestBoxes.Box b, float x, float y, float w, float h) {
        assertEquals(x, b.x(), 0.01f, "x");
        assertEquals(y, b.y(), 0.01f, "y");
        assertEquals(w, b.w(), 0.01f, "w");
        assertEquals(h, b.h(), 0.01f, "h");
    }

    private static TestBoxes.Box layout(String body) {
        return TestBoxes.layout(CSS + body, 500, 300);
    }

    @Test
    void anAbsoluteBoxIsSplitAcrossTheColumns() {
        TestBoxes.Box root = layout("<div style='columns:3;column-fill:auto;column-gap:0;width:300px;height:100px'>" + REL
                + "<div id=a style='position:absolute;width:100px;height:250px'></div></div></div>");
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a");
        assertEquals(3, a.size());
        assertRect(a.get(0), 0, 0, 100, 100);
        assertRect(a.get(1), 100, 0, 100, 100);
        assertRect(a.get(2), 200, 0, 100, 50);
    }

    @Test
    void theChildrenOfASplitBoxFollowTheirPieces() {
        TestBoxes.Box root = layout("<div style='columns:2;column-gap:0;width:200px;height:100px'>" + REL
                + "<div id=a style='position:absolute;width:100px'><div id=c1 style='height:80px'></div><div id=c2 style='height:80px'></div></div></div></div>");
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a");
        assertEquals(2, a.size());
        assertRect(a.get(0), 0, 0, 100, 80);
        assertRect(a.get(1), 100, 0, 100, 80);
        assertRect(TestBoxes.find(root, "c1"), 0, 0, 100, 80);
        assertRect(TestBoxes.find(root, "c2"), 100, 0, 100, 80);
    }

    @Test
    void aMulticolWithADefiniteHeightAddsOverflowColumnsToTheRight() {
        // 釣り合わせても高さ 100 で頭を打ち、残りは 3・4 本目のはみ出す列へ
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px;height:100px'>" + REL
                + "<div id=a style='position:absolute;width:100px;height:350px'></div></div></div>");
        assertRect(TestBoxes.find(root, "m"), 0, 0, 200, 100);
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a");
        assertEquals(4, a.size());
        assertRect(a.get(2), 200, 0, 100, 100);
        assertRect(a.get(3), 300, 0, 100, 50);
    }

    @Test
    void balancingRaisesTheColumnsUntilTheAbsoluteBoxFits() {
        // 中身 100 だけなら列の高さ 50。上端 0 の高さ 300 の箱が 2 列に収まる 150 まで上げる
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'><div style='height:100px'></div>" + REL
                + "<div id=a style='position:absolute;top:-100px;width:100px;height:300px'></div></div></div>");
        assertRect(TestBoxes.find(root, "m"), 0, 0, 200, 150);
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a");
        assertEquals(2, a.size());
        assertRect(a.get(0), 0, 0, 100, 150);
        assertRect(a.get(1), 100, 0, 100, 150);
    }

    @Test
    void aBoxSkipsASpannerAndOverflowsTheLastColumnOfAnAutoHeightMulticol() {
        // 列の高さ 50 の 2 つの並び（間にスパナー 20）。前の並びから始まる箱は釣り合わせに数えず、最後の器の下へはみ出す
        TestBoxes.Box root = layout("<div id=m style='columns:2;column-gap:0;width:200px'>" + REL
                + "<div id=a style='position:absolute;width:100px;height:300px'></div><div style='height:100px'></div></div>"
                + "<div id=s style='column-span:all;height:20px'></div><div style='height:100px'></div></div>");
        assertRect(TestBoxes.find(root, "m"), 0, 0, 200, 120);
        assertRect(TestBoxes.find(root, "s"), 0, 50, 200, 20);
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a");
        assertEquals(4, a.size());
        assertRect(a.get(0), 0, 0, 100, 50);
        assertRect(a.get(1), 100, 0, 100, 50);
        assertRect(a.get(2), 0, 70, 100, 50);
        assertRect(a.get(3), 100, 70, 100, 150);
    }

    @Test
    void anAvoidedFirstChildThatDoesNotFitPushesTheContentToTheNextColumn() {
        // a は列の 60 から: 上の枠線 10 だけを 1 列目に置き（下端まで 40）、分けない b（60）と後ろの 30 は 2 列目の上端から
        TestBoxes.Box root = layout("<div style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'><div style='height:60px'></div>" + REL
                + "<div id=a style='position:absolute;width:100px;border-top:10px solid'><div id=b style='height:60px;break-inside:avoid'></div>"
                + "<div style='height:30px'></div></div></div></div>");
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a");
        assertEquals(2, a.size());
        assertRect(a.get(0), 0, 60, 100, 40);
        assertRect(a.get(1), 100, 0, 100, 90);
        assertRect(TestBoxes.find(root, "b"), 100, 0, 100, 60);
    }

    @Test
    void anAncestorWithAStackingContextKeepsTheBoxWhole() {
        // 包含ブロックが opacity を持つ: 分けた断片に効果が掛からなくなるので分けない（上端の入る列にはみ出して描く）
        TestBoxes.Box root = layout("<div style='columns:3;column-fill:auto;column-gap:0;width:300px;height:100px'>"
                + "<div style='position:relative;opacity:0.5'><div id=a style='position:absolute;width:100px;height:250px'></div></div></div>");
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a");
        assertEquals(1, a.size());
        assertRect(a.get(0), 0, 0, 100, 250);
    }
}
