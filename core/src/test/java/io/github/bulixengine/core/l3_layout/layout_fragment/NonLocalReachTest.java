package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.BoxTreeCompiler;
import io.github.bulixengine.core.l2_document.box_tree.box_inputs.StyleSource;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.html_elements.HtmlElement;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l3_layout.FormattingEngines;
import io.github.bulixengine.core.l3_layout.FragmentPipeline;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * BX-262 ⑩（計画書 §1.13 決定 BK・§1.4 の 17）: シートに {@code :has()}・{@code text-transform: capitalize} があっても、1 要素の
 * 変化で前回の箱の木を捨てない。{@code :has()} の持ち主と {@code capitalize} の語の続きは台帳の節から届く節だけを解き直し、主語で
 * ない {@code :has()} は全ての節を解き直しても値の変わらない箱・チャンクを前回の参照のまま保つ（下流の {@code LayoutCache} が {@code ==} で
 * 当たる）。CSS カウンタは {@code CounterRecountTest}。どの手も、同じ DOM をゼロから作った結果と全ての断片で一致する。
 */
class NonLocalReachTest {
    private static final int ROWS = 2_000;

    @Test
    void hasOwnerIsRestyledWithoutRebuildingTheList() {
        SpikeView v = view(SpikeView.largeList(ROWS), "li:has(b.hot) { padding-left: 9px } ul:has(> li.sel) { margin-top: 3px }");
        HtmlElement li = (HtmlElement) v.byId("item-1000");
        HtmlElement b = HtmlElement.create("b");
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
    void nonSubjectHasRestylesEverythingButKeepsTheUnchangedBoxes() {
        String css = "ul:has(b.never) li { color: red }";
        SpikeView v = view(SpikeView.largeList(ROWS), css);
        HtmlNode ul = v.byId("list");
        BoxChildren before = list(v).children;
        BoxNode first = box(v, v.byId("item-1"));
        HtmlElement added = HtmlElement.create("li");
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

    /** 持ち主を絞れない {@code :has()} があっても、中の選択子が読まない変化では、変わった要素だけを解き直す。 */
    @Test
    void nonSubjectHasIsUntouchedByChangesItDoesNotRead() {
        SpikeView v = view(SpikeView.largeList(ROWS), "body:has(#toc.on, :checked) li { color: red } li:hover { padding-left: 5px } ul:has(:is(.a .b)) { margin: 3px }");
        v.state.bindStyleSheet(v.doc.sheet);
        HtmlElement li = (HtmlElement) v.byId("item-1000");
        for (Runnable change : List.<Runnable>of(() -> v.state.setHoveredNode(li), () -> v.state.setHoveredNode(v.byId("item-3")),
                () -> li.setAttribute("class", "k"), () -> li.setAttribute("style", "padding-left:9px"))) {
            change.run();
            LayoutFragment inc = v.frame();
            BoxTreeCompiler.Stats st = v.compiler.stats();
            assertFalse(st.full(), "全体を作り直さない " + st);
            assertTrue(st.restyled() <= 12, "変わった要素だけを解き直す " + st);
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc));
        }
        for (String[] change : new String[][]{{"id", "toc"}, {"class", "on"}, {"class", "a"}}) {
            li.setAttribute(change[0], change[1]);
            LayoutFragment inc = v.frame();
            assertTrue(v.compiler.stats().full(), change[1] + ": 中の選択子が読む");
            assertEquals(SpikeView.dump(v.scratch()), SpikeView.dump(inc), change[1]);
        }
    }

    /** 持ち主を絞れない {@code :has()} の中の、部品の状態を読む選択子: ラジオボタン・値・値から決まる向き・検証・開閉・URL のフラグメント。 */
    @Test
    void nonSubjectHasFollowsTheStateOfControls() {
        String body = "<form id=f><input id=r1 type=radio name=g checked><input id=r2 type=radio name=g>"
                + "<input id=t dir=auto placeholder=p><textarea id=ta dir=auto></textarea><fieldset id=fs><input id=in></fieldset></form><details id=d><summary>s</summary>x</details><p id=p>y</p>";
        record Case(String inner, String id, String name, String value) { }
        List<String> stale = new ArrayList<>();
        for (Case c : List.of(new Case("#r2:checked", "r2", "checked", ""), new Case("#t:dir(rtl)", "t", "value", "\u05d0"), new Case("#ta:dir(rtl)", "ta", "value", "\u05d0"),
                new Case("#t:not(:placeholder-shown)", "t", "value", "v"), new Case("#t:invalid", "t", "required", ""), new Case("form:invalid", "t", "required", ""),
                new Case("#in:disabled", "fs", "disabled", ""), new Case("#in:read-only", "in", "readonly", ""), new Case("[open]", "d", "open", ""), new Case("#d:open", "d", "open", ""),
                new Case(":lang(fr)", "f", "lang", "fr"), new Case("#in:dir(rtl)", "f", "dir", "rtl"), new Case(":target", "p", "id", "goal"))) {
            SpikeView v = new SpikeView("<html><head><style>body:has(" + c.inner + ") p { color: rgb(1,2,3) }</style></head><body id=root>" + body + "</body></html>", 640, 480);
            v.state.bindStyleSheet(v.doc.sheet);
            if (c.inner.equals(":target")) ((HtmlDocument) v.byId("p").getOwnerDocument()).setTargetFragment("goal");
            if (styleOfTheParagraphStays(v, c.id, c.name, c.value)) stale.add(c.toString());
        }
        assertEquals(List.of(), stale, "一致が変わったのに、離れた要素のスタイルが変わらない");
    }

    /** 値から向きの決まる欄（{@code dir=auto}）の値を変えると、その向きを読む規則の及ぶ兄弟も解き直す。 */
    @Test
    void theDirectionOfAFieldFollowsItsValue() {
        SpikeView v = new SpikeView("<html><head><style>input:dir(rtl) + p { color: rgb(1,2,3) }</style></head><body><input id=t dir=auto><p id=p>y</p></body></html>", 640, 480);
        v.state.bindStyleSheet(v.doc.sheet);
        assertFalse(styleOfTheParagraphStays(v, "t", "value", "\u05d0"));
    }

    /** 持ち主を絞れない {@code :has()} の、でたらめな変更の列。1 手ごとに、要素の算出スタイルを最初から組んだ結果と比べる。 */
    @Test
    void randomEditsUnderNonSubjectHasMatchAFreshBuild() {
        String css = ".x:has(.on) .y{color:red} .x:has(> .on:hover) + .y{padding-left:3px} :is(.x:has(.k)) .y{margin-left:5px} .x:not(:has(.on)) > .y{top:1px}"
                + " .x:has(:is(.k .on)) .y{left:2px} .x:has(+ .on) .y{right:4px} .x:has(~ .k) > *{bottom:5px} div:has(:checked) .y{width:50px}"
                + " .x:has([title=t]) .y{height:9px} .x:has(:empty) .y{min-width:2px} :nth-child(1 of :has(.on)) .y{max-width:90px} .x:has(:focus-within) .y{opacity:.5}"
                + " .x:has(:disabled) .y{z-index:3} form:has(:invalid) .y{order:2} .x:has(:nth-child(2).k) .y{min-height:7px} *:hover{background:#eee}"
                + " body:has(.on.k) i{letter-spacing:1px} .x:has(:lang(fr)) .y{word-spacing:2px} .x:has(.on, .y:hover) b{text-indent:4px}";
        String[] classes = {"", "x", "y", "on", "k", "x on", "y on", "x y", "on k", "x k"};
        for (int seed = 0; seed < 60; seed++) {
            Random r = new Random(seed);
            SpikeView v = new SpikeView("<html><head><style>" + css + "</style></head><body id=root><div id=a1 class=x><p id=a2 class=y>a<b id=a3>b</b></p><p id=a4><i id=a5>c</i></p></div>"
                    + "<form id=a6 class=x><input id=a7 type=checkbox><input id=a8 required><div id=a9 class='x y'><b id=a10 class=y>d</b></div></form><p id=a11 class=y>e</p></body></html>", 640, 480);
            v.state.bindStyleSheet(v.doc.sheet);
            v.frame();
            StringBuilder log = new StringBuilder("seed " + seed);
            for (int k = 0; k < 40; k++) {
                List<HtmlElement> all = new ArrayList<>();
                elements(v.byId("root"), all);
                HtmlElement t = all.get(r.nextInt(all.size())), to = all.get(r.nextInt(all.size()));
                int op = r.nextInt(10);
                switch (op) {
                    case 0, 1, 2 -> t.setAttribute("class", classes[r.nextInt(classes.length)]);
                    case 3 -> v.state.setHoveredNode(t);
                    case 4 -> v.state.setFocusedNode(t, false);
                    case 5 -> {
                        String name = new String[]{"title", "lang", "disabled", "checked", "required"}[r.nextInt(5)];
                        if (r.nextBoolean()) t.setAttribute(name, name.equals("lang") ? "fr" : "t");
                        else t.removeAttribute(name);
                    }
                    case 6 -> {
                        HtmlElement add = HtmlElement.create(r.nextBoolean() ? "p" : "b");
                        add.setAttribute("id", "n" + k);
                        add.setAttribute("class", classes[r.nextInt(classes.length)]);
                        t.appendChild(add);
                    }
                    case 7 -> {
                        if (t.getAttribute("id").startsWith("n")) t.parent().removeChild(t);
                    }
                    case 8 -> {
                        if (!t.contains(to)) to.appendChild(t);
                    }
                    default -> {
                        if (!t.children().isEmpty() && t.children().get(0) instanceof HtmlText text) text.setData(r.nextBoolean() ? "" : "t" + k);
                    }
                }
                log.append(" | ").append(op).append(" #").append(t.getAttribute("id")).append(" class=").append(t.getAttribute("class")).append(" → #").append(to.getAttribute("id"));
                v.frame();
                FragmentPipeline fresh = new FragmentPipeline(new StyleSource(v.doc.sheet, v.state, null, v.vw, v.vh, FontResolver.FALLBACK), FormattingEngines.session(FontResolver.FALLBACK));
                fresh.frame(v.doc.root, null, v.vw, v.vh);
                Map<HtmlNode, Style> now = BoxTreeCompiler.elementStyles(v.boxRoot);
                BoxTreeCompiler.elementStyles(fresh.boxRoot()).forEach((n, st) ->
                        assertEquals(st.toCssMap(), now.get(n).toCssMap(), "#" + n.getAttribute("id") + " " + log));
            }
        }
    }

    // ---- 補助 ----

    /** {@code id} の属性を変えた後も、{@code #p} の算出スタイルが前のままか。 */
    private static boolean styleOfTheParagraphStays(SpikeView v, String id, String name, String value) {
        HtmlNode p = v.byId("p");
        v.frame();
        Map<String, String> before = BoxTreeCompiler.elementStyles(v.boxRoot).get(p).toCssMap();
        ((HtmlElement) v.byId(id)).setAttribute(name, value);
        v.frame();
        return before.equals(BoxTreeCompiler.elementStyles(v.boxRoot).get(p).toCssMap());
    }

    private static void elements(HtmlNode n, List<HtmlElement> out) {
        for (HtmlNode c : n.children()) {
            if (c instanceof HtmlElement e) out.add(e);
            elements(c, out);
        }
    }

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
