package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ①: 入れ子の段組（外側の段組の列の中の段組の容器）は、外側の列の残りの高さと列の高さ（断片化の器。{@code Fragmentainer}）で列の並びに
 * 分かれ、並びごとに外側の列へ続く（CSS Multicol 1 §8.1・CSS Fragmentation 3）。最後の並びだけを釣り合わせ（§7）、外側の列の先頭でない並びは
 * 収まらない分けない箱を次の外側の列へ送る（WPT multicol-nested-013）。
 */
class MulticolNestedTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace} div{box-sizing:border-box}</style>";

    /** 分けない（{@code break-inside: avoid}）高さ {@code h} の箱を {@code n} 個。 */
    private static String blocks(String prefix, int n, int h) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) {
            sb.append("<div id=").append(prefix).append(i).append(" style='break-inside:avoid;height:").append(h).append("px'></div>");
        }
        return sb.toString();
    }

    private static void assertRect(TestBoxes.Box b, float x, float y, float w, float h) {
        assertEquals(x, b.x(), 0.01f, "x");
        assertEquals(y, b.y(), 0.01f, "y");
        assertEquals(w, b.w(), 0.01f, "w");
        assertEquals(h, b.h(), 0.01f, "h");
    }

    @Test
    void aNestedMulticolContinuesIntoTheNextOuterColumnAndPushesWhatDoesNotFit() {
        // 外側: 高さ 100・2 列（幅 100）。a（50）の下の残り 50 に内側の最初の並び（b）、収まらない分けない c（100）は次の外側の列の並びへ
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'>"
                + "<div id=a style='height:50px'></div><div id=n style='columns:2;column-fill:auto;column-gap:0'>"
                + "<div id=b style='height:50px'></div><div id=c style='height:100px;break-inside:avoid'></div></div></div>", 400, 300);
        List<TestBoxes.Box> n = TestBoxes.findAll(root, "n");
        assertEquals(2, n.size(), "内側の段組は外側の列ごとの断片");
        assertRect(n.get(0), 0, 50, 100, 50);
        assertRect(n.get(1), 100, 0, 100, 100);
        assertTrue(n.get(0).columnSlice() && n.get(1).columnSlice());
        assertRect(TestBoxes.find(root, "b"), 0, 50, 50, 50);
        assertRect(TestBoxes.find(root, "c"), 100, 0, 50, 100);
        assertEquals(100, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void onlyTheRowWhereTheContentEndsIsBalancedAndTheSpecifiedHeightContinuesAsEmptyRows() {
        // 外側: 高さ 100・4 列（幅 200）。内側: 高さ 300・2 列（幅 100）・既定の balance。17 個の 20px の箱は、最初の並びに 5 と 5（順に詰める）、
        // 中身の終わる並びに 4 と 3（釣り合わせる）。残りの指定した高さは 3 つ目の外側の列の空の断片（WPT multicol-breaking-001）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:4;column-fill:auto;column-gap:0;width:800px;height:100px'>"
                + "<div id=n style='columns:2;column-gap:0;height:300px'>" + blocks("b", 17, 20) + "</div></div>", 900, 300);
        List<TestBoxes.Box> n = TestBoxes.findAll(root, "n");
        assertEquals(3, n.size());
        for (int i = 0; i < 3; i++) assertRect(n.get(i), 200 * i, 0, 200, 100);
        for (int i = 0; i < 17; i++) {
            TestBoxes.Box b = TestBoxes.find(root, "b" + i);
            float x, y;
            if (i < 10) {
                x = i < 5 ? 0 : 100;
                y = (i % 5) * 20;
            } else {
                x = i < 14 ? 200 : 300;
                y = (i < 14 ? i - 10 : i - 14) * 20;
            }
            assertRect(b, x, y, 100, 20);
        }
    }

    @Test
    void anAutoHeightOuterMulticolBalancesAcrossTheRowsOfTheNestedOne() {
        // 外側は高さ auto（釣り合わせる）。内側の 8 つの 20px の箱は 2 列で 80 の高さだが、外側の列の高さ 40 で 2 つの並び（2 と 2 ずつ）に分かれる
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:400px'>"
                + "<div id=n style='columns:2;column-gap:0'>" + blocks("b", 8, 20) + "</div></div>", 500, 300);
        assertEquals(40, TestBoxes.find(root, "m").h(), 0.01f);
        List<TestBoxes.Box> n = TestBoxes.findAll(root, "n");
        assertEquals(2, n.size());
        assertRect(n.get(0), 0, 0, 200, 40);
        assertRect(n.get(1), 200, 0, 200, 40);
        float[][] at = {{0, 0}, {0, 20}, {100, 0}, {100, 20}, {200, 0}, {200, 20}, {300, 0}, {300, 20}};
        for (int i = 0; i < 8; i++) assertRect(TestBoxes.find(root, "b" + i), at[i][0], at[i][1], 100, 20);
    }

    @Test
    void theEdgesOfTheNestedMulticolStayOnItsFirstAndLastFragments() {
        // 内側に上下の枠線 5: 最初の断片が上の辺、最後の断片が下の辺を持つ。中身の続く後ろの兄弟 z は最後の並びの下へ
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'>"
                + "<div id=n style='columns:2;column-gap:0;border:5px solid #000;border-width:5px 0'>" + blocks("b", 12, 20) + "</div>"
                + "<div id=z style='height:10px'></div></div>", 400, 300);
        List<TestBoxes.Box> n = TestBoxes.findAll(root, "n");
        assertEquals(2, n.size());
        assertEquals(5, n.get(0).bT(), 0.01f);
        assertEquals(0, n.get(0).bB(), 0.01f);
        assertEquals(0, n.get(1).bT(), 0.01f);
        assertEquals(5, n.get(1).bB(), 0.01f);
        // 最初の並び: 中身の高さ 95 に 4 つずつ（80）で、並びは外側の列の残り全体（上の辺 5 + 95）
        assertRect(n.get(0), 0, 0, 100, 100);
        assertRect(TestBoxes.find(root, "b0"), 0, 5, 50, 20);
        assertRect(TestBoxes.find(root, "b4"), 50, 5, 50, 20);
        // 最後の並び: 残り 4 つを 2 と 2 に釣り合わせ（40）、下の辺 5 を足して 45。z はその下
        assertRect(n.get(1), 100, 0, 100, 45);
        assertRect(TestBoxes.find(root, "b8"), 100, 0, 50, 20);
        assertRect(TestBoxes.find(root, "b10"), 150, 0, 50, 20);
        assertRect(TestBoxes.find(root, "z"), 100, 45, 100, 10);
    }

    @Test
    void eachRowDrawsItsOwnColumnRules() {
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'>"
                + "<div id=n style='columns:2;column-gap:10px;column-rule:2px solid #000'>" + blocks("b", 14, 20) + "</div></div>", 400, 300);
        List<TestBoxes.Box> n = TestBoxes.findAll(root, "n");
        assertEquals(2, n.size());
        float[][] r0 = n.get(0).columnRules(), r1 = n.get(1).columnRules();
        assertNotNull(r0);
        assertNotNull(r1);
        assertEquals(1, r0.length);
        assertEquals(1, r1.length);
        assertEquals(0, r0[0][1], 0.01f, "最初の並びの線は断片の上端から");
        assertEquals(100, r0[0][3], 0.01f, "中身の続く並びは外側の列の残り全体");
        assertEquals(0, r1[0][1], 0.01f, "続きの並びの線も断片の上端から");
        assertEquals(40, r1[0][3], 0.01f, "最後の並びは釣り合わせた高さ");
    }

    @Test
    void aNestedMulticolThatFitsIsNotSplit() {
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-fill:auto;column-gap:0;width:200px;height:100px'>"
                + "<div id=n style='columns:2;column-gap:0'>" + blocks("b", 4, 20) + "</div></div>", 400, 300);
        List<TestBoxes.Box> n = TestBoxes.findAll(root, "n");
        assertEquals(1, n.size());
        assertRect(n.get(0), 0, 0, 100, 40);
        assertNull(n.get(0).columnRules());
    }

    @Test
    void aMulticolNestedTwiceSplitsAtEachLevel() {
        // 外側の列の高さ 40 → 中の段組の並びは 40 → その中の段組も 40 で並びに分かれる。8 つの 20px の箱は、外側の 2 つの列にまたがる
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-fill:auto;column-gap:0;width:400px;height:40px'>"
                + "<div id=n style='columns:1;column-gap:0'><div id=k style='columns:2;column-gap:0'>" + blocks("b", 8, 20) + "</div></div></div>",
                500, 300);
        float[][] at = {{0, 0}, {0, 20}, {100, 0}, {100, 20}, {200, 0}, {200, 20}, {300, 0}, {300, 20}};
        for (int i = 0; i < 8; i++) assertRect(TestBoxes.find(root, "b" + i), at[i][0], at[i][1], 100, 20);
        assertEquals(2, TestBoxes.findAll(root, "n").size());
        assertEquals(2, TestBoxes.findAll(root, "k").size());
    }

    @Test
    void anAncestorWhoseLastChildIsCutAtTheColumnBottomContinuesInTheNextColumn() {
        // 回帰: 最後の子（中身の無い高さ 30 の箱）が列の下端で切れる祖先 w を、最初の列に丸ごと置き、次の列にも続きを置いていた（二重に描く）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:0;width:200px'><div id=a style='height:20px'></div>"
                + "<div id=w><div id=e style='height:30px'></div></div></div>", 400, 300);
        List<TestBoxes.Box> w = TestBoxes.findAll(root, "w"), e = TestBoxes.findAll(root, "e");
        assertEquals(2, w.size());
        assertRect(w.get(0), 0, 20, 100, 5);
        assertRect(w.get(1), 100, 0, 100, 25);
        assertEquals(2, e.size());
        assertRect(e.get(0), 0, 20, 100, 5);
        assertRect(e.get(1), 100, 0, 100, 25);
    }
}
