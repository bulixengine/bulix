package io.github.bulixengine.whole_page.dom_and_style_changes;

import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l1_base.primitives.Clock;
import io.github.bulixengine.core.l1_base.text.text_types.FontResolver;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.test_support.ResizeSettle;
import io.github.bulixengine.api.cssom.CSSStyleSheet;
import io.github.bulixengine.whole_page.incremental_vs_full.FrameOracle;
import io.github.bulixengine.whole_page.incremental_vs_full.MutationScenario;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 規則の変更（BX-370）: シートを替えたフレームは、足された・消えた規則が当たる要素だけを解き直し、絵は最初から作った面と同じになる。以前は規則を 1 つ
 * 足すだけで文書の全ての要素を解き直し、箱と断片も全て作り直した（2,000 行で 6,005 節・2,004 箱）。
 */
class RuleChangeTest {
    /** 1 つの文書と、採用する 1 枚のシート。 */
    private static final class Page implements AutoCloseable {
        final StandaloneHost view;
        final MutationScenario.NoDraw none = new MutationScenario.NoDraw();
        final HtmlDocument doc;
        final CSSStyleSheet sheet;
        long now = 10_000;

        Page(String css, String body) {
            view = new StandaloneHost("<!DOCTYPE html><html><head><style>" + css + "</style></head><body>" + body + "</body></html>", 400, 300,
                    FontResolver.FALLBACK);
            view.clock(new Clock.Manual());
            doc = (HtmlDocument) view.root();
            sheet = doc.window().newCSSStyleSheet();
            doc.setAdoptedStyleSheets(List.of(sheet));
            frame();
        }

        void frame() { view.frame(now += 16, none, true); }

        /** 採用するシートの中身を {@code css} にして 1 フレーム進め、解き直した節の数を返す。 */
        long rules(String css) {
            sheet.replaceSync(css);
            long before = view.ui().restyledNodes();
            frame();
            return view.ui().restyledNodes() - before;
        }

        void same(String what) { assertNull(FrameOracle.firstDifference(view), what); }

        @Override public void close() {
            view.close();
            none.close();
        }
    }

    private static String rows(int n) {
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < n; i++) b.append("<div class='r r").append(i % 10).append("' id=i").append(i).append("><b>").append(i).append("</b></div>");
        return b.toString();
    }

    /** 1 つの要素に当たる規則の追加・変更・削除で解き直す節と整形し直す箱は、行の数に依らない。 */
    @Test
    void oneRuleRestylesOnlyTheElementsItMatches() {
        long[][] costs = new long[2][];
        for (int k = 0; k < 2; k++) {
            try (Page p = new Page("body{margin:0}", rows(k == 0 ? 200 : 800))) {
                long boxes = p.view.ui().laidOutBoxes();
                long added = p.rules("#i7 { height: 40px }"), changed = p.rules("#i7 { height: 50px }"), same = p.rules("#i7 {height:50px}");
                p.same("変えた後");
                long removed = p.rules("");
                p.same("消した後");
                costs[k] = new long[] {added, changed, same, removed, p.view.ui().laidOutBoxes() - boxes};
            }
        }
        assertEquals(List.of(boxed(costs[0])), List.of(boxed(costs[1])), "行の数を 4 倍にしても同じ");
        assertTrue(costs[0][0] <= 8, "足した規則: " + costs[0][0]);
        assertTrue(costs[0][3] <= 8, "消した規則: " + costs[0][3]);
    }

    private static List<Long> boxed(long[] a) {
        List<Long> out = new ArrayList<>();
        for (long x : a) out.add(x);
        return out;
    }

    /** 規則の順だけの入れ替わりは、入れ替わった規則が当たる要素を解き直す。 */
    @Test
    void reorderedRulesRestyleTheElementsTheyMatch() {
        try (Page p = new Page("", rows(200))) {
            p.rules(".r3 { width: 10px } #i4 { color: red } .r3 { width: 20px }");
            assertEquals(20, p.doc.getElementById("i3").getBoundingClientRect().getWidth(), 0.01);
            long n = p.rules(".r3 { width: 20px } #i4 { color: red } .r3 { width: 10px }");
            assertEquals(10, p.doc.getElementById("i3").getBoundingClientRect().getWidth(), 0.01);
            assertTrue(n <= 20 * 3 + 5, "当たる 20 行だけ: " + n);
            p.same("入れ替え");
        }
    }

    /** {@code @media} の切り替わりは、切り替わった規則が当たる要素だけを解き直す。 */
    @Test
    void mediaFlipRestylesOnlyTheElementsOfTheFlippedRules() {
        try (Page p = new Page("@media (min-width:600px) { #i5 { height: 33px } }", rows(300))) {
            long before = p.view.ui().restyledNodes();
            p.view.resize(700, 300);
            ResizeSettle.frameUntilApplied(p.view, p.none, p.now += 16);
            assertEquals(33, p.doc.getElementById("i5").getBoundingClientRect().getHeight(), 0.01);
            assertTrue(p.view.ui().restyledNodes() - before <= 10, "" + (p.view.ui().restyledNodes() - before));
            p.same("条件が真になった");
        }
    }

    /** 規則を消すのと同じフレームに DOM が変わり、今の DOM ではもう当たらない要素も、規則の無いスタイルになる。 */
    @Test
    void removedRulesReachElementsThatNoLongerMatch() {
        String[] css = {"#a.on ~ p { color: red }", "#a.on p { color: red }", "p:nth-child(3) { color: red }", "p:last-child { color: red }",
                "#a + p { color: red }", "#box:has(.k) { color: red }", "#box:has(.k) p { color: red }", "p:not(.z) { color: red }", "#a:empty + p { color: red }"};
        for (String rule : css) {
            try (Page p = new Page("", "<div id=box><div id=a class=on><p>i</p></div><p>1</p><p>2</p><i class=k>k</i><p>3</p></div>")) {
                p.rules(rule);
                HtmlNode box = p.doc.getElementById("box"), a = p.doc.getElementById("a");
                a.setAttribute("class", "");
                box.removeChild(box.querySelector(".k"));
                box.insertBefore((HtmlNode) p.doc.createElement("p"), a);
                p.rules("");
                p.same(rule);
            }
        }
    }

    private static final String[] SELECTORS = {".a", "#n3", "p", ".a .b", ".a > .b", ".b + .c", ".b ~ .c", "p:nth-child(2n)", "p:first-child", "div:last-child",
            ":empty", ".a:has(.c)", ".a:has(> .b) p", ".c:not(.a)", ":is(.a,.b) p", "[data-x]", "[data-x='1'] .b", ".b::before", ".c::after", "li::marker",
            ".a::first-line", "p::first-letter", ".a:hover", ".b:hover .c", "*", "html", "body", ":root", "p:nth-child(1 of .b)", "p:hover:first-child",
            "@container (min-width:100px) { .b", "@media (min-width:300px) { .c", "@layer x { .a", "@layer y { p", "@scope (.a) { .b", "@starting-style { .a",
            "@supports (color:red) { .c"};
    /** 容器は幅を持つ（寸法の封じ込めの内在サイズは未実装で、中身の幅に縮む容器は問い合わせの答えで幅が変わる。計画書 BX-343）。 */
    private static final String[] DECLARATIONS = {"color:red", "color:blue", "width:50px", "width:20vw", "font-size:20px", "font-size:1.5em", "display:none",
            "display:flex", "display:inline", "margin:3px", "background:currentcolor", "content:'x'", "--v:7px", "height:var(--v,3px)", "position:absolute",
            "position:relative", "opacity:0.5", "container-type:inline-size;width:150px", "text-transform:capitalize", "color:inherit", "border:1px solid", "float:left",
            "transform:rotate(3deg)", "overflow:hidden", "color:green !important", "line-height:2", "width:3rem", "counter-increment:q", "list-style:square"};

    /** ランダムな規則の追加・削除・入れ替えと DOM の変化を混ぜ、毎フレーム、最初から作った面と比べる。 */
    @Test
    void randomRuleAndDomChangesMatchAFreshBuild() {
        if (Boolean.getBoolean("verify.oracle")) IntStream.range(0, 4000).parallel().forEach(RuleChangeTest::randomChanges);
        else for (int seed = 0; seed < 40; seed++) randomChanges(seed);
    }

    private static void randomChanges(int seed) {
        Random r = new Random(seed);
        StringBuilder log = new StringBuilder("seed " + seed);
        try (Page p = new Page("div,p{margin:1px} li{margin-left:20px}" + (seed % 4 == 0 ? " .q::before{content:counter(q)}" : ""),
                "<div class=a id=n0><p class=b id=n1>one <b class=c>two</b></p><p id=n2>three</p><p class='b c' id=n3></p></div><ul><li class=c id=n4>x<li class=b data-x=1 id=n5><p class=b>y</p></ul>")) {
            List<String> rules = new ArrayList<>();
            for (int step = 0; step < 12; step++) {
                int edits = 1 + r.nextInt(3);
                for (int e = 0; e < edits; e++) {
                    if (!rules.isEmpty() && r.nextInt(3) == 0) rules.remove(r.nextInt(rules.size()));
                    else rules.add(r.nextInt(rules.size() + 1), rule(r));
                }
                if (r.nextInt(6) == 0) java.util.Collections.shuffle(rules, r);
                if (r.nextBoolean()) log.append("\n  dom ").append(mutate(p, r));
                String css = String.join("\n", rules);
                log.append("\n").append(css).append("\n--");
                p.rules(css);
                assertNull(FrameOracle.firstDifference(p.view), log.toString());
            }
        }
    }

    private static String rule(Random r) {
        String s = SELECTORS[r.nextInt(SELECTORS.length)];
        return s + " { " + DECLARATIONS[r.nextInt(DECLARATIONS.length)] + "; " + DECLARATIONS[r.nextInt(DECLARATIONS.length)] + " }" + (s.contains("{") ? " }" : "");
    }

    private static void elements(HtmlNode n, List<HtmlNode> out) {
        if (n.nodeType != io.github.bulixengine.core.l2_document.dom.dom_types.NodeType.ELEMENT) return;
        out.add(n);
        for (HtmlNode c : n.children()) elements(c, out);
    }

    private static String mutate(Page p, Random r) {
        List<HtmlNode> all = new ArrayList<>();
        for (HtmlNode c : new ArrayList<>(p.doc.querySelector("body").children())) elements(c, all);
        if (all.isEmpty()) return "none";
        HtmlNode n = all.get(r.nextInt(all.size()));
        switch (r.nextInt(5)) {
            case 0 -> { String c = new String[] {"a", "b", "c", "a c", ""}[r.nextInt(5)]; n.setAttribute("class", c); return n.tag + " class=" + c; }
            case 1 -> { n.setAttribute("data-x", "" + r.nextInt(2)); return n.tag + " data-x"; }
            case 2 -> {
                HtmlNode made = (HtmlNode) p.doc.createElement("p");
                made.setAttribute("class", "b");
                made.setTextContent("new");
                n.parent().insertBefore(made, n);
                return "insert before " + n.tag;
            }
            case 3 -> { if (all.size() > 4) n.parent().removeChild(n); return "remove " + n.tag; }
            default -> { p.view.mouseMove(r.nextInt(200), r.nextInt(100)); return "pointer"; }
        }
    }
}
