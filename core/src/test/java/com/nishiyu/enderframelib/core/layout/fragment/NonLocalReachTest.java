package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxChildren;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.BoxTreeCompiler;
import com.nishiyu.enderframelib.core.dom.node.HtmlElement;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.HtmlText;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * M6f ⑩（計画書 §1.13 決定 BK・§1.4 の 17）: シートに {@code :has()}・{@code text-transform: capitalize}・CSS カウンタがあっても、1 要素の
 * 変化で前回の箱の木を捨てない。{@code :has()} の持ち主と {@code capitalize} の語の続きは台帳の節から届く節だけを解き直し、カウンタと主語で
 * ない {@code :has()} は全ての節を解き直しても値の変わらない箱・チャンクを前回の参照のまま保つ（下流の {@code LayoutCache} が {@code ==} で
 * 当たる）。どの手も、同じ DOM をゼロから作った結果と全ての断片で一致する。
 */
class NonLocalReachTest {
    private static final int ROWS = 2_000;

    @Test
    void hasOwnerIsRestyledWithoutRebuildingTheList() {
        SpikeView v = view(SpikeView.largeList(ROWS), "li:has(b.hot) { padding-left: 9px } ul:has(> li.sel) { margin-top: 3px }");
        HtmlElement li = (HtmlElement) v.byId("item-1000");
        HtmlElement b = new HtmlElement("b");
        b.setAttribute("class", "hot");
        BoxNode old = box(v, li);
        assertTrue(step(v, "b.hot を足す", () -> li.appendChild(b), 12), "持ち主の li に規則が当たる");
        assertNotSame(old, box(v, li));
        assertTrue(step(v, "b の class を外す", () -> b.setAttribute("class", ""), 12));
        step(v, "b を除く", () -> li.removeChild(b), 12);
        assertTrue(step(v, "li.sel で ul が持ち主", () -> li.setAttribute("class", "sel"), 12));
    }

    @Test
    void siblingHasRestylesOnlyTheReachOfThePlusChain() {
        SpikeView v = view(SpikeView.largeList(ROWS), "li:has(+ li.sel) { padding-left: 7px } li:has(+ li + li.far) { padding-right: 5px }");
        HtmlElement li = (HtmlElement) v.byId("item-1200");
        BoxNode prev = box(v, v.byId("item-1199"));
        assertTrue(step(v, "li.sel の前の兄弟", () -> li.setAttribute("class", "sel"), 12));
        assertNotSame(prev, box(v, v.byId("item-1199")), "1 個前の兄弟が持ち主");
        BoxNode prev2 = box(v, v.byId("item-1198"));
        assertTrue(step(v, "+ の連なり 2 個前", () -> li.setAttribute("class", "far"), 12));
        assertNotSame(prev2, box(v, v.byId("item-1198")), "2 個前の兄弟が持ち主");
    }

    @Test
    void capitalizeRedoesOnlyTheWordThatContinues() {
        StringBuilder sb = new StringBuilder("<html><head><style>body{margin:4px;width:500px} p{text-transform:capitalize;margin:2px}</style></head><body>");
        for (int i = 0; i < 400; i++) sb.append("<p id=p").append(i).append(">ab<span id=s").append(i).append(">cd</span>ef gh</p>");
        SpikeView v = new SpikeView(sb.append("</body></html>").toString(), 640, 480);
        v.frame();
        HtmlText ab = (HtmlText) v.byId("p200").children().get(0);
        HtmlNode cd = v.byId("s200").children().get(0);
        assertEquals("cd", text(v, cd), "ab の語の続きなので頭を大文字にしない");
        step(v, "前の語を空白で終える", () -> ab.setData("ab "), 8);
        assertEquals("Cd", text(v, cd), "前の文字が空白になれば語の頭");
        step(v, "前の語を続ける", () -> ab.setData("xy"), 8);
        assertEquals("cd", text(v, cd));
        step(v, "前に文字の節を足す", () -> v.byId("p200").insertBefore(new HtmlText("q "), ab), 8);
    }

    @Test
    void countersAndNonSubjectHasRestyleEverythingButKeepTheUnchangedBoxes() {
        String counters = "ul { counter-reset: n } li { counter-increment: n } li::before { content: counter(n) '. ' }";
        String elsewhere = "ul:has(b.never) li { color: red }";
        for (String css : List.of(counters, elsewhere)) {
            SpikeView v = view(SpikeView.largeList(ROWS), css);
            HtmlNode ul = v.byId("list");
            BoxChildren before = list(v).children;
            BoxNode first = box(v, v.byId("item-1"));
            HtmlElement added = new HtmlElement("li");
            added.updateTextContent("appended");
            ul.appendChild(added);
            LayoutFragment inc = v.frame();
            BoxTreeCompiler.Stats st = v.compiler.stats();
            assertTrue(st.full(), css + ": 全ての節を解き直す " + st);
            assertSame(first, box(v, v.byId("item-1")), css + ": 値の変わらない箱は前回の参照");
            assertTrue(shared(before, list(v).children) >= before.chunkCount() - 1, css + ": 末尾のほかのチャンクは前回の参照");
            assertTrue(v.cacheStats().chunkHits >= before.chunkCount() - 2, css + ": レイアウトのキャッシュが当たる " + v.cacheStats());
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc), css);
            // 全ての節を解き直す世代でも、文字の節は文字列を読み直す（台帳の節を絞らないので、文字の変化の印に頼れない）
            ((HtmlText) v.byId("item-5").children().get(0)).setData("rewritten text of the fifth row");
            inc = v.frame();
            assertTrue(v.compiler.stats().full(), css);
            assertEquals("rewritten text of the fifth row", box(v, v.byId("item-5").children().get(0)).text, css);
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc), css);
        }
    }

    // ---- 補助 ----

    private static SpikeView view(String html, String css) {
        SpikeView v = new SpikeView(html.replace("</style>", " " + css + "</style>"), 800, 600);
        v.frame();
        return v;
    }

    /**
     * 1 手を加えてフレームを進め、全体を作り直さず・解き直した節が {@code maxRestyled} 以下・一覧のチャンクの他は前回の参照・
     * レイアウトのキャッシュが当たる・ゼロから作った結果と全ての断片で一致する、を確かめる。
     */
    private static boolean step(SpikeView v, String what, Runnable change, int maxRestyled) {
        HtmlNode ul = v.byId("list");
        BoxChildren before = ul != null ? list(v).children : null;
        List<String> was = SpikeView.dump(v.frame());
        change.run();
        LayoutFragment inc = v.frame();
        BoxTreeCompiler.Stats st = v.compiler.stats();
        assertFalse(st.full(), what + ": 全体を作り直さない " + st);
        // 規則を引き直した節を数える（継承し直しただけの子は数えない。ul の算出値が変わると子は継承し直す〔:has() に依らない既存の動き〕）
        assertTrue(st.restyled() <= maxRestyled, what + ": 届く節だけを解き直す " + st);
        if (before != null) {
            assertTrue(shared(before, list(v).children) >= before.chunkCount() - 2, what + ": 一覧のチャンクは前回の参照 " + st);
            assertTrue(v.cacheStats().chunkHits >= before.chunkCount() - 3, what + ": レイアウトのキャッシュが当たる " + v.cacheStats());
        }
        List<String> now = SpikeView.dump(inc);
        assertEquals(SpikeView.dump(v.scratch()), now, what + ": ゼロから作った結果と一致");
        return !now.equals(was);
    }

    private static BoxNode list(SpikeView v) {
        return BoxTreeCompilerTest.find(v.boxRoot, v.byId("list"));
    }

    private static BoxNode box(SpikeView v, HtmlNode n) {
        return BoxTreeCompilerTest.find(v.boxRoot, n);
    }

    private static String text(SpikeView v, HtmlNode n) {
        return box(v, n).text;
    }

    private static int shared(BoxChildren a, BoxChildren b) {
        Set<Object> s = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = 0; i < a.chunkCount(); i++) s.add(a.chunk(i));
        int n = 0;
        for (int i = 0; i < b.chunkCount(); i++) if (s.contains(b.chunk(i))) n++;
        return n;
    }
}
