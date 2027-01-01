package io.github.bulixengine.core.l2_document.box_tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.core.l2_document.box_tree.BoxTreeCompiler;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.SpikeView;
import org.junit.jupiter.api.Test;

/**
 * BX-312B: 無効化セットの的の絞り込み。子孫・兄弟へ及ぶ規則で、class・属性・状態を変えた要素から届く範囲のうち、規則の主語の特徴を持つ要素だけを
 * 台帳へ書いて解き直し、結果は最初から作った木と一致する。以前は子孫なら部分木の全て（{@code STYLE_SUBTREE}）、兄弟なら後続の全てを書いていた
 * （3,000 行の一覧の親の class で 6,000 節を照合し直し、1 万行の先頭の {@code .a + li} で 9,999 行を台帳に積んだ）。
 */
class TargetedInvalidationTest {

    /** {@code items} 個の行の一覧。{@code hot} の行（10 行に 1 行）は class {@code hot} を持つ。 */
    private static SpikeView list(String rules, int items) {
        StringBuilder sb = new StringBuilder(SpikeView.largeList(items).replace("<style>", "<style>" + rules + " "));
        String html = sb.toString();
        for (int i = 10; i <= items; i += 10) html = html.replace("<li id=\"item-" + i + "\">", "<li id=\"item-" + i + "\" class=\"hot\">");
        return bound(new SpikeView(html, 800, 600));
    }

    /** 本番のホストと同じく、対話状態にシートを結ぶ（無効化セットを引けるように。結ばなければ変わった要素だけを書く）。 */
    private static SpikeView bound(SpikeView v) {
        v.state.bindStyleSheet(v.doc.sheet);
        return v;
    }

    private static void assertMatchesFresh(SpikeView v, LayoutFragment f, String what) {
        assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(f), what + ": 最初から作った木と一致する");
    }

    @Test
    void descendantRuleRestylesOnlyTheElementsWithTheSubjectFeature() {
        SpikeView v = list(".dark li.hot { padding-left: 9px } .dark #item-3 { padding-left: 5px }", 3_000);
        v.frame();
        HtmlNode ul = v.byId("list");
        for (String cls : new String[]{"dark", ""}) {
            ul.setAttribute("class", cls);
            assertTrue(v.ledger().pendingCount() <= 2 + 300 + 1, "台帳は的の数だけ: " + v.ledger().pendingCount());
            LayoutFragment f = v.frame();
            BoxTreeCompiler.Stats st = v.compiler.stats();
            assertFalse(st.full(), st.toString());
            // ul と的（hot の 300 行・#item-3）と、その文字の節（継承し直し）。部分木の全て（6,000 節超）は解き直さない
            assertTrue(st.restyled() + st.reinherited() <= 2 * 302 + 2, "的だけを解き直す: " + st);
            assertMatchesFresh(v, f, "class='" + cls + "'");
        }
    }

    @Test
    void descendantRuleWithoutAFeatureStillRestylesTheWholeSubtree() {
        SpikeView v = list(".dark :not(.hot) { padding-left: 9px }", 400);
        v.frame();
        v.byId("list").setAttribute("class", "dark");
        LayoutFragment f = v.frame();
        assertTrue(v.compiler.stats().restyled() >= 400, "的の無い規則は部分木の全て " + v.compiler.stats());
        assertMatchesFresh(v, f, ":not()");
    }

    @Test
    void adjacentSiblingRuleRecordsOnlyTheSiblingsWithinTheChain() {
        Object[][] cases = {
                {"li.a + li { padding-left: 4px }", 4},
                {"li.a + li + li { padding-left: 4px }", 4},
                {"li.a ~ li.hot { padding-left: 4px }", 1_002},       // ~ は後続の全てのうち的（hot）だけ
                {"li.a + li span, li.a + .hot { padding-left: 4px }", 4},
        };
        for (Object[] c : cases) {
            String rule = (String) c[0];
            SpikeView v = list(rule, 10_000);
            v.frame();
            for (String cls : new String[]{"a", ""}) {
                v.byId("item-1").setAttribute("class", cls);
                assertTrue(v.ledger().pendingCount() <= (int) c[1], rule + ": 台帳は兄弟の数に比例しない " + v.ledger().pendingCount());
                LayoutFragment f = v.frame();
                assertFalse(v.compiler.stats().full(), rule + " " + v.compiler.stats());
                assertMatchesFresh(v, f, rule + " class='" + cls + "'");
            }
        }
    }

    /**
     * 属性が決める状態（{@code checked}・{@code disabled}・{@code indeterminate}・{@code open}）の範囲は、その属性が変わったときだけ書く。以前は
     * どの属性の変化でも 4 つの状態の範囲を足し、{@code li:checked ~ li} があると {@code data-*} の書き換えで後続の全ての行を台帳に積んだ。
     */
    @Test
    void unrelatedAttributesDoNotReachStateRules() {
        SpikeView v = list("li:checked ~ li { padding-left: 4px } li[open] + li { padding-left: 6px }", 5_000);
        v.frame();
        HtmlNode first = v.byId("item-1");
        first.setAttribute("data-x", "1");
        first.setAttribute("title", "t");
        assertTrue(v.ledger().pendingCount() <= 4, "状態を決めない属性は自身だけ: " + v.ledger().pendingCount());
        assertMatchesFresh(v, v.frame(), "data-x");
        first.setAttribute("open", "");
        assertTrue(v.ledger().pendingCount() <= 4, "open は直後の兄弟まで: " + v.ledger().pendingCount());
        assertMatchesFresh(v, v.frame(), "open");
        first.setAttribute("checked", "");
        assertTrue(v.ledger().pendingCount() >= 4_000, "checked は後続の全て（的は li）: " + v.ledger().pendingCount());
        assertMatchesFresh(v, v.frame(), "checked");
    }

    @Test
    void hoverOnAContainerRestylesOnlyTheTargetsInside() {
        SpikeView v = list("ul:hover li.hot { padding-left: 7px }", 2_000);
        v.frame();
        HtmlNode ul = v.byId("list");
        for (boolean on : new boolean[]{true, false}) {
            v.state.setHovered(ul, on);
            LayoutFragment f = v.frame();
            BoxTreeCompiler.Stats st = v.compiler.stats();
            assertTrue(st.restyled() + st.reinherited() <= 2 * 201 + 2, "的だけを解き直す: " + st);
            assertMatchesFresh(v, f, "hover " + on);
        }
    }

    /** {@code of S} の中の class の変化は、S に一致した要素の子孫へ届く（以前は要素自身だけを書いて子孫の span を古いまま残した）。 */
    @Test
    void ofSelectorChangeReachesTheDescendants() {
        SpikeView v = bound(new SpikeView("<style>li:nth-child(1 of .a) span { padding-left: 8px }</style><ul id=list>"
                + "<li id=l1><span>x</span></li><li id=l2 class=a><span>y</span></li><li id=l3><span>z</span></li></ul>", 800, 600));
        v.frame();
        v.byId("l1").setAttribute("class", "a");
        assertMatchesFresh(v, v.frame(), "l1 に a");
        v.byId("l2").setAttribute("class", "");
        assertMatchesFresh(v, v.frame(), "l2 から a");
        v.byId("l1").setAttribute("class", "");
        assertMatchesFresh(v, v.frame(), "l1 から a");
    }
}
