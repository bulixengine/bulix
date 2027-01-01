package io.github.bulixengine.core.l3_layout.multi_column;

import static org.junit.jupiter.api.Assertions.assertEquals;

import io.github.bulixengine.test_support.page_samples.TestBoxes;
import io.github.bulixengine.test_support.page_samples.TestBoxes;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * BX-309 ④: スパナー（{@code column-span: all}）のまわりの余白。スパナーは独立した整形コンテキストの根で、その余白は列の中身の余白とも祖先の余白とも
 * 相殺せず、隣り合う（間に列の並びが無い）スパナーの余白どうしだけを相殺する（CSS Multicol 1 §6.1。Blink と同じ）。スパナーの前の列の中身の
 * 最後の余白は区切りで切り捨て（CSS Fragmentation 3 §5.2）、スパナーの後ろの列の中身の最初の余白は残る。指定した高さの箱は中のスパナーの高さを
 * 使わない（列の中身だけが高さを使う）。
 */
class MulticolSpannerMarginTest {
    private static final String CSS = "<style>html,body{margin:0;font:16px/20px monospace} p{margin:0}</style>";
    private static final String MC = "<div id=m style='columns:2;column-gap:0;width:200px'>";

    /** 1 行（20px）の段落。 */
    private static String line(String id) {
        return "<p id=" + id + ">x</p>";
    }

    private static String spanner(String id, String style) {
        return "<div id=" + id + " style='column-span:all;height:10px;" + style + "'></div>";
    }

    private static void assertAt(TestBoxes.Box b, float x, float y) {
        assertEquals(x, b.x(), 0.01f, "x");
        assertEquals(y, b.y(), 0.01f, "y");
    }

    @Test
    void adjacentSpannersCollapseTheirMarginsWithEachOtherOnly() {
        // 列の並び a | b（20）・s1 は上の余白 20 → 40・s1 と s2 の間は 20 と 30 の相殺で 30 → 80・s2 の下の余白 20 の後ろに列の並び c | d（110）
        TestBoxes.Box root = TestBoxes.layout(CSS + MC + line("a") + line("b") + spanner("s1", "margin:20px 0")
                + spanner("s2", "margin:30px 0 20px") + line("c") + line("d") + "</div>", 400, 300);
        assertAt(TestBoxes.find(root, "s1"), 0, 40);
        assertAt(TestBoxes.find(root, "s2"), 0, 80);
        assertAt(TestBoxes.find(root, "c"), 0, 110);
        assertAt(TestBoxes.find(root, "d"), 100, 110);
        assertEquals(130, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void spannerMarginsDoNotCollapseWithTheColumnContent() {
        // a の下の余白 30 はスパナーの前の区切りで切り捨て、スパナーの上の余白 10 を a の下から足す（30）。スパナーの下の余白 10 の後ろの列の並びは
        // 50 から始まり、c の上の余白 30 はその中に残る（80。相殺すれば 70）
        TestBoxes.Box root = TestBoxes.layout(CSS + MC + "<p id=a style='margin-bottom:30px'>x</p>" + spanner("s", "margin:10px 0")
                + "<p id=c style='margin-top:30px'>x</p></div>", 400, 300);
        assertAt(TestBoxes.find(root, "a"), 0, 0);
        assertAt(TestBoxes.find(root, "s"), 0, 30);
        assertAt(TestBoxes.find(root, "c"), 0, 80);
        assertEquals(100, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void spannersSeparatedByTheStartOfABoxKeepBothMargins() {
        // s2 は w の最初の子: s1 と s2 の間に w の始まり（中身の無い列の並び）があるので相殺しない（20 + 20）
        TestBoxes.Box root = TestBoxes.layout(CSS + MC + spanner("s1", "margin:20px 0") + "<div id=w>" + spanner("s2", "margin:20px 0")
                + "</div></div>", 400, 300);
        assertAt(TestBoxes.find(root, "s1"), 0, 20);
        assertAt(TestBoxes.find(root, "s2"), 0, 70);
        assertEquals(100, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void aSpannerAtTheStartOfAParentDoesNotLendItsMarginToTheParent() {
        // スパナーの上の余白は親 w の上の余白と相殺して外へ出ない: w の上の余白 30 は区切りの前で切り捨て、スパナーは自分の余白 10 の位置
        TestBoxes.Box root = TestBoxes.layout(CSS + MC + "<div id=w style='margin-top:30px'>" + spanner("s", "margin-top:10px") + line("c")
                + "</div></div>", 400, 300);
        assertAt(TestBoxes.find(root, "s"), 0, 10);
        assertAt(TestBoxes.find(root, "c"), 0, 20);
        assertEquals(40, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void aSpecifiedHeightDoesNotCountTheSpannersInside() {
        // 高さ 80 の w の最初の子がスパナー: w の 80 は全てスパナーの後ろの列の並びに入り、2 列に 40 ずつ（10 + 20 + 40 + 20 + 10 = 100。
        // WPT non-adjacent-spanners-000）
        TestBoxes.Box root = TestBoxes.layout(CSS + "<div id=m style='columns:2;column-fill:auto;column-gap:0;width:100px'>"
                + "<div id=w style='height:80px'>" + spanner("s1", "margin-bottom:20px") + "</div>" + spanner("s2", "margin-top:20px")
                + "</div>", 400, 300);
        assertAt(TestBoxes.find(root, "s1"), 0, 0);
        assertAt(TestBoxes.find(root, "s2"), 0, 90);
        assertEquals(100, TestBoxes.find(root, "m").h(), 0.01f);
        List<TestBoxes.Box> w = TestBoxes.findAll(root, "w");
        float sum = 0;
        for (TestBoxes.Box b : w) if (b.y() >= 30 - 0.01f) sum += b.h();
        assertEquals(80, sum, 0.01f, "スパナーの後ろの断片の高さの和");
    }

    @Test
    void aNegativeSpannerMarginPullsItUpOverTheColumns() {
        // 列の並び 40（a・b・c・d が 2 列に 2 行ずつ）の下から上の余白 -30 で 10 に置く
        TestBoxes.Box root = TestBoxes.layout(CSS + MC + line("a") + line("b") + line("c") + line("d") + spanner("s", "margin-top:-30px")
                + "</div>", 400, 300);
        assertAt(TestBoxes.find(root, "s"), 0, 10);
        assertEquals(20, TestBoxes.find(root, "m").h(), 0.01f);
    }

    @Test
    void aSpannerIsAnIndependentFormattingContext() {
        // スパナーの子の余白 15 はスパナーの中に留まる（スパナーの高さ 15 + 20 + 15 = 50、外へ相殺しない）
        TestBoxes.Box root = TestBoxes.layout(CSS + MC + line("a") + "<div id=s style='column-span:all'><p id=k style='margin:15px 0'>x</p></div>"
                + "</div>", 400, 300);
        TestBoxes.Box s = TestBoxes.find(root, "s");
        assertAt(s, 0, 20);
        assertEquals(50, s.h(), 0.01f);
        assertAt(TestBoxes.find(root, "k"), 0, 35);
    }
}
