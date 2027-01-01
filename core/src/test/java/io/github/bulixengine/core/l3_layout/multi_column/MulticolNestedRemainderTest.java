package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ⑤: 入れ子の段組の残り。外側の段組の列（断片化の器）の中の段組の容器で、
 * <ul>
 *   <li>スパナーは器の切れ目で分かれる（丸ごと次の器へ送らない）。スパナーの箱が終わった後ろへはみ出す中身は後ろの器へ続き、後ろの中身は箱の
 *       下から続く（WPT spanner-fragmentation-000〜008）。</li>
 *   <li>スパナーの前の列の並びは {@code column-fill: auto} でも釣り合わせる（WPT multicol-nested-017）。</li>
 *   <li>高さ auto の {@code column-fill: auto} の段組は、次の列へ進めば器の残りを使い切る。最初の列に収まればその高さ（WPT multicol-nested-020・
 *       -027）。</li>
 *   <li>{@code min-height} の余りも後ろの器へ続く。</li>
 *   <li>高さを指定した段組の最後の列の並びの線は内容ボックスの下端まで引く（WPT multicol-rule-nested-balancing-001・multicol-rule-004）。</li>
 * </ul>
 */
class MulticolNestedRemainderTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace} div{box-sizing:border-box}</style>";
    /** 外側: 幅 100・高さ 100 の列が {@code n} 本。 */
    private static String outer(int n) {
        return "<div id=o style='columns:" + n + ";column-fill:auto;column-gap:0;width:" + 100 * n + "px;height:100px'>";
    }

    private static void assertRect(TestBoxes.Box b, float x, float y, float w, float h) {
        assertEquals(x, b.x(), 0.01f, "x");
        assertEquals(y, b.y(), 0.01f, "y");
        assertEquals(w, b.w(), 0.01f, "w");
        assertEquals(h, b.h(), 0.01f, "h");
    }

    @Test
    void aSpannerInANestedMulticolIsSplitAtTheOuterColumnBoundary() {
        // 内側: a（40）を 2 列に釣り合わせて 20・s1（60）で 80・s2（60）は外側の列の残り 20 と次の列の 40 に分かれ、s3 はその下
        TestBoxes.Box root = TestBoxes.layout(CSS + outer(2) + "<div id=n style='columns:2;column-gap:0'>"
                + "<div id=a style='height:40px'></div><div id=s1 style='column-span:all;height:60px'></div>"
                + "<div id=s2 style='column-span:all;height:60px'></div><div id=s3 style='column-span:all;height:60px'></div></div></div>", 400, 300);
        assertEquals(2, TestBoxes.findAll(root, "n").size());
        assertRect(TestBoxes.find(root, "s1"), 0, 20, 100, 60);
        List<TestBoxes.Box> s2 = TestBoxes.findAll(root, "s2");
        assertEquals(2, s2.size(), "s2 は器の切れ目で 2 つの断片");
        assertRect(s2.get(0), 0, 80, 100, 20);
        assertRect(s2.get(1), 100, 0, 100, 40);
        assertRect(TestBoxes.find(root, "s3"), 100, 40, 100, 60);
    }

    @Test
    void contentOverflowingAFinishedSpannerContinuesInLaterOuterColumns() {
        // s1 は高さ 10 で、中の c（370〜400）は 4 つ目の器の 70 へ。s2 は 10 から 100 の高さで 90 と 10 に分かれ、中の e（340〜360）は 4 つ目の器の
        // 50 へ。s3（240）は 2 つ目の器の 10 から 90・100・50
        TestBoxes.Box root = TestBoxes.layout(CSS + outer(4) + "<div id=n style='columns:2;column-gap:0'>"
                + "<div id=s1 style='column-span:all;height:10px'><div style='height:370px'></div><div id=c style='height:30px'></div></div>"
                + "<div id=s2 style='column-span:all;height:100px'><div style='height:340px'></div><div id=e style='height:20px'></div></div>"
                + "<div id=s3 style='column-span:all;height:240px'></div></div></div>", 500, 300);
        assertEquals(4, TestBoxes.findAll(root, "n").size());
        assertRect(TestBoxes.find(root, "c"), 300, 70, 100, 30);
        assertRect(TestBoxes.find(root, "e"), 300, 50, 100, 20);
        List<TestBoxes.Box> s2 = TestBoxes.findAll(root, "s2");
        assertRect(s2.get(0), 0, 10, 100, 90);
        assertRect(s2.get(1), 100, 0, 100, 10);
        List<TestBoxes.Box> s3 = TestBoxes.findAll(root, "s3");
        assertEquals(3, s3.size());
        assertRect(s3.get(0), 100, 10, 100, 90);
        assertRect(s3.get(1), 200, 0, 100, 100);
        assertRect(s3.get(2), 300, 0, 100, 50);
    }

    @Test
    void aNegativeMarginAfterASpannerThatFillsTheOuterColumnKeepsTheNextSpannerInIt() {
        // s1（100）が器を使い切っても、下の余白 -30 で s2 は 70 から。器の残り 30 と次の器の 100 に分かれる
        TestBoxes.Box root = TestBoxes.layout(CSS + outer(2) + "<div id=n style='columns:2;column-gap:0'>"
                + "<div id=s1 style='column-span:all;height:100px;margin-bottom:-30px'></div>"
                + "<div id=s2 style='column-span:all;height:130px'></div></div></div>", 400, 300);
        List<TestBoxes.Box> s2 = TestBoxes.findAll(root, "s2");
        assertEquals(2, s2.size());
        assertRect(s2.get(0), 0, 70, 100, 30);
        assertRect(s2.get(1), 100, 0, 100, 100);
    }

    @Test
    void aSpannerThatCannotBeSplitIsStillPushedWhole() {
        // スクロールコンテナのスパナーは分けない: 器の先頭でなければ丸ごと次の器へ
        TestBoxes.Box root = TestBoxes.layout(CSS + outer(2) + "<div id=n style='columns:2;column-gap:0'>"
                + "<div id=a style='height:100px'></div><div id=s style='column-span:all;height:60px;overflow:hidden'>x</div></div></div>",
                400, 300);
        List<TestBoxes.Box> s = TestBoxes.findAll(root, "s");
        assertEquals(1, s.size());
        assertRect(s.get(0), 100, 0, 100, 60);
    }

    @Test
    void theColumnRowBeforeASpannerIsBalancedEvenWithColumnFillAuto() {
        // 内側は column-fill: auto でも、スパナーの前の a（40）は 2 列に 20 ずつ。スパナーはその下の 20
        TestBoxes.Box root = TestBoxes.layout(CSS + outer(2) + "<div id=n style='columns:2;column-gap:0;column-fill:auto'>"
                + "<div id=a style='height:40px'></div><div id=s style='column-span:all;height:20px'></div>"
                + "<div id=z style='height:150px;break-inside:avoid'></div></div></div>", 400, 300);
        List<TestBoxes.Box> a = TestBoxes.findAll(root, "a");
        assertEquals(2, a.size());
        assertRect(a.get(0), 0, 0, 50, 20);
        assertRect(a.get(1), 50, 0, 50, 20);
        assertRect(TestBoxes.find(root, "s"), 0, 20, 100, 20);
    }

    @Test
    void anAutoHeightColumnFillAutoMulticolThatMovesToItsSecondColumnUsesTheRestOfTheOuterColumn() {
        // 外側の列の残り 90 に、内側の 2 つの 50 の分けない箱を順に詰める: 2 つ目は内側の 2 つ目の列へ進むので、内側の段組は残り 90 を使い切り、
        // 後ろの z は次の外側の列の上端から（全体を 1 回組んだ形〔釣り合わせて 50〕のまま置くと、z は 100 から始まった）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=o style='columns:2;column-fill:auto;column-gap:0;width:200px;height:140px'>"
                + "<div id=a style='height:50px'></div><div id=n style='columns:2;column-gap:0;column-fill:auto'>"
                + "<div id=b style='height:50px;break-inside:avoid'></div><div id=c style='height:50px;break-inside:avoid'></div></div>"
                + "<div id=z style='height:100px'></div></div>", 400, 300);
        assertRect(TestBoxes.find(root, "n"), 0, 50, 100, 90);
        assertRect(TestBoxes.find(root, "b"), 0, 50, 50, 50);
        assertRect(TestBoxes.find(root, "c"), 50, 50, 50, 50);
        assertRect(TestBoxes.find(root, "z"), 100, 0, 100, 100);
    }

    @Test
    void anAutoHeightColumnFillAutoMulticolThatFitsItsFirstColumnKeepsItsHeight() {
        // 中身が内側の最初の列に収まれば、その高さ（min-height 75）のまま。後ろの z は同じ外側の列の 75 から（WPT multicol-nested-027）
        TestBoxes.Box root = TestBoxes.layout(CSS + outer(2) + "<div id=n style='columns:2;column-gap:0;column-fill:auto;min-height:75px'>"
                + "<div id=b style='height:50px'></div></div><div id=z style='height:25px'></div></div>", 400, 300);
        assertRect(TestBoxes.find(root, "n"), 0, 0, 100, 75);
        assertRect(TestBoxes.find(root, "b"), 0, 0, 50, 50);
        assertRect(TestBoxes.find(root, "z"), 0, 75, 100, 25);
    }

    @Test
    void theMinHeightRemainderContinuesIntoLaterOuterColumns() {
        // a（50）の下の内側の段組（min-height 230）は、器の残り 50・次の器 100・その次の 80 に分かれ、z はその下
        TestBoxes.Box root = TestBoxes.layout(CSS + outer(4) + "<div id=a style='height:50px'></div>"
                + "<div id=n style='columns:2;column-gap:0;min-height:230px'><div id=b style='height:60px'></div></div>"
                + "<div id=z style='height:10px'></div></div>", 500, 300);
        List<TestBoxes.Box> n = TestBoxes.findAll(root, "n");
        assertEquals(3, n.size());
        assertRect(n.get(0), 0, 50, 100, 50);
        assertRect(n.get(1), 100, 0, 100, 100);
        assertRect(n.get(2), 200, 0, 100, 80);
        assertRect(TestBoxes.find(root, "z"), 200, 80, 100, 10);
    }

    @Test
    void theColumnRuleOfAFixedHeightMulticolReachesItsContentBoxEnd() {
        // 高さ 200 の段組の中身（2 列に釣り合わせて 50）でも、列の間の線は内容ボックスの下端（200）まで
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-gap:10px;column-rule:2px solid #000;width:210px;height:200px'>"
                + "<div style='height:100px'></div></div>", 400, 300);
        float[][] r = TestBoxes.find(root, "m").columnRules();
        assertNotNull(r);
        assertEquals(1, r.length);
        assertEquals(0, r[0][1], 0.01f);
        assertEquals(200, r[0][3], 0.01f);
    }
}
