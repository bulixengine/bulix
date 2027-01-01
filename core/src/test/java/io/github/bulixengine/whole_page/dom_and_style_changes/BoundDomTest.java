package io.github.bulixengine.whole_page.dom_and_style_changes;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.Text;
import io.github.bulixengine.api.html.HTMLElement;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.observer.MutationRecord;
import io.github.bulixengine.spi.element.ElementBehavior;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;

/**
 * 状態の値（{@code View#state()}）が文書へ写ること（BX-382）: 書いた値は DOM の変更として規則・観測者・レイアウトへ届き、束縛は節に付いて、後から足した・
 * 動かした・差し替えた節でも働く。書き込む側が知らせずに DOM を変える口と、節ごとの控えの表が無いことを、外から見た結果で確かめる。
 */
class BoundDomTest {
    private static final String RED = "rgb(255, 0, 0)";
    private double time;

    private void frame(View v) {
        v.frame(time += 16, true);
    }

    private static View view(String html) {
        return BulixEngine.html("<style>*{margin:0;padding:0;font:10px/20px monospace;color:rgb(0,0,0)}</style>" + html).size(300, 400).manualTime().build();
    }

    private static Document doc(View v) {
        return v.window().getDocument();
    }

    private static Element id(View v, String id) {
        return doc(v).getElementById(id);
    }

    private static String text(View v, String id) {
        return id(v, id).getTextContent();
    }

    private static String color(View v, String id) {
        return v.window().getComputedStyle(id(v, id)).getPropertyValue("color");
    }

    private static double height(View v, String id) {
        return id(v, id).getBoundingClientRect().getHeight();
    }

    /** {@code html} の要素を {@code parent} の末尾へ足す。 */
    private static void add(View v, String parent, String html) {
        Element made = doc(v).createElement("div");
        made.setInnerHTML(html);
        id(v, parent).appendChild(made.getFirstChild());
    }

    private static List<Map<String, String>> rows(int... n) {
        return Arrays.stream(n).mapToObj(i -> Map.of("id", "" + i, "n", "row" + i)).toList();
    }

    // ---- 書いた値は DOM の変更として届く

    /** 束縛が書く口ごとに、書いた要素のほかの所に掛かる規則が当て直されるか（当たるかは {@code matches} が決める）。 */
    @TestFactory
    Stream<DynamicTest> aWrittenValueReachesTheRulesOfOtherElements() {
        String p = "<p id=t>p</p>";
        return Stream.of(
                rule(".on p", "<div class='{{k}}'><div>" + p + "</div></div>"),
                rule(".on + p", "<div class='{{k}}'>a</div>" + p),
                rule(".on ~ p", "<div class='{{k}}'>a</div><i>i</i>" + p),
                rule("#on + p", "<div id='{{k}}'>a</div>" + p),
                rule("[data-x=on] p", "<div data-x='{{k}}'><div>" + p + "</div></div>"),
                rule("[data-x=on] + p", "<div data-x='{{k}}'>a</div>" + p),
                rule("div:has([data-x=on]) p", "<div><i data-x='{{k}}'>a</i>" + p + "</div>"),
                rule("[title=on] + p", "<div data-bind='title:k'>a</div>" + p),
                rule("[value=on] + p", "<input data-model=k>" + p),
                rule(":placeholder-shown + p", "<input placeholder=x value='{{e}}'>" + p),
                rule("form:invalid p", "<form><input required value='{{e}}'>" + p + "</form>"),
                rule(":checked + p", "<input type=checkbox data-model=b>" + p),
                rule(":disabled + p", "<button data-bind='disabled:d'>x</button>" + p),
                rule("[hidden] + p", "<div data-if=b>a</div>" + p),
                rule(".sel + p", "<div data-class='sel:b'>a</div>" + p),
                rule("[style*=none] + p", "<div data-show=b>a</div>" + p),
                rule("[style*='7px'] + p", "<div style='width:{{w}}px'>a</div>" + p),
                rule("li:nth-child(3) p", "<ul data-list=rows><template><li></li></template><li>" + p + "</li></ul>"),
                rule("li:nth-last-child(3) p", "<ul data-list=rows><li>" + p + "</li><template><li></li></template></ul>"),
                rule("ul:has(li + li) + p", "<ul data-list=rows><template><li>x</li></template></ul>" + p));
    }

    private static DynamicTest rule(String selector, String body) {
        return DynamicTest.dynamicTest(selector, () -> {
            try (View v = view("<style>" + selector + "{color:" + RED + "}</style>" + body)) {
                double t = 0;
                boolean matched = false, unmatched = false;
                for (int step = 0; step < 4; step++) {
                    boolean on = step % 2 == 1;
                    v.state().set("k", on ? "on" : "off").set("b", on).set("w", on ? 7 : 5).set("e", on ? "x" : "");
                    v.state().setList("rows", on ? rows(1, 2) : rows());
                    if (on) v.state().set("d", "on"); // 値が無い間は書かれたまま
                    v.frame(t += 16, true);
                    boolean matches = id(v, "t").matches(selector);
                    assertEquals(matches, color(v, "t").equals(RED), "変更 " + step + " の後");
                    matched |= matches;
                    unmatched |= !matches;
                }
                assertTrue(matched && unmatched, "この試験の値で、規則は当たる・当たらないの両方になる");
            }
        });
    }

    private static List<String> watch(View v) {
        List<String> seen = new ArrayList<>();
        MutationObserver o = v.window().newMutationObserver((records, self) -> {
            for (MutationRecord r : records) {
                String what = r.getAttributeName() != null ? "." + r.getAttributeName() : " +" + r.getAddedNodes().getLength() + " -" + r.getRemovedNodes().getLength();
                seen.add(r.getTarget().getNodeName().toLowerCase() + (r.getType().equals("characterData") ? "" : what));
            }
        });
        o.observe(doc(v).getBody(), MutationObserverInit.builder().childList(true).attributes(true).characterData(true).subtree(true).build());
        return seen;
    }

    @Test
    void observersSeeWhatTheStateWrote() {
        try (View v = view("<div class='{{c}}' data-bind='title:c'><p>{{c}}</p></div><ul data-list=rows><template><li>{{n}}</li></template></ul>")) {
            v.state().set("c", "a").setList("rows", rows(1, 2, 3));
            frame(v);
            List<String> seen = watch(v);
            v.state().set("c", "b").setList("rows", rows(1, 4, 2, 5));
            frame(v);
            frame(v);
            assertEquals(List.of("div.class", "div.title", "#text", "ul +0 -1", "ul +1 -0", "ul +1 -0"), seen);
            seen.clear();
            v.state().set("c", "b").setList("rows", rows(1, 4, 2, 5));
            v.state().forceSync();
            frame(v);
            frame(v);
            assertEquals(List.of(), seen, "同じ値では何も書かない");
        }
    }

    @Test
    void behavioursSeeWhatTheStateWrote() {
        List<String> seen = new ArrayList<>();
        try (View v = BulixEngine.html("<div id=d data-tip='{{c}}'></div><ul data-list=rows><template><li id=i data-tip=x></li></template></ul>").size(300, 200).manualTime()
                .extension(ctx -> ctx.behaviors().register("data-tip", e -> new ElementBehavior() {
                    @Override public void connected() { seen.add("+" + e.getId()); }

                    @Override public void attributeChanged(String name, String before, String after) { seen.add(e.getId() + ":" + after); }

                    @Override public void disconnected() { seen.add("-" + e.getId()); }
                })).build()) {
            v.state().set("c", 1).setList("rows", rows(1));
            frame(v);
            frame(v);
            seen.clear();
            v.state().set("c", 2).setList("rows", rows(2, 1));
            frame(v);
            frame(v);
            assertEquals(List.of("d:2", "+i_k_2"), seen);
            seen.clear();
            v.state().setList("rows", rows(1, 2));
            frame(v);
            frame(v);
            assertEquals(List.of(), seen, "並べ替えただけの行は、外れも付きもしない");
            v.state().setList("rows", rows(2));
            frame(v);
            frame(v);
            assertEquals(List.of("-i_k_1"), seen);
        }
    }

    @Test
    void addedAndRemovedRowsAreLaidOut() {
        try (View v = view("<ul id=l data-list=rows><template><li>{{n}}</li></template></ul>")) {
            for (int[] n : new int[][]{{1, 2}, {1, 2, 3, 4}, {4}, {}, {4, 5, 6}, {6, 5}}) {
                v.state().setList("rows", rows(n));
                frame(v);
                assertEquals(20.0 * n.length, height(v, "l"), n.length + " 行");
            }
        }
    }

    @Test
    void aNumberInTheStyleIsWrittenToTheAttribute() {
        try (View v = view("<div id=d style='height:{{h}}px; width: {{w}}%'></div>")) {
            v.state().set("h", 30).set("w", 50);
            frame(v);
            assertEquals("height:30px; width: 50%", id(v, "d").getAttribute("style"));
            assertEquals(30, height(v, "d"));
            v.state().set("h", 31.5);
            frame(v);
            assertEquals(31.5, height(v, "d"));
            assertEquals(150, id(v, "d").getBoundingClientRect().getWidth());
        }
    }

    // ---- 束縛は節に付く

    @Test
    void aBoundElementKeepsReadingTheStateWhereverItIsMoved() {
        try (View v = view("<div id=hud><span id=s>hp {{hp}}</span></div><div id=panel></div>")) {
            v.state().set("hp", 1);
            frame(v);
            id(v, "panel").appendChild(id(v, "s"));
            v.state().set("hp", 2);
            frame(v);
            assertEquals("hp 2", text(v, "s"));

            Element s = id(v, "s");
            s.remove();
            v.state().set("hp", 3);
            frame(v);
            id(v, "hud").appendChild(s);
            frame(v);
            assertEquals("hp 3", text(v, "s"), "外れている間に変わった値");
        }
    }

    @Test
    void markupAddedLaterIsFilledByTheNextFrameAndFollowsTheState() {
        try (View v = view("<div id=panel></div><div id=other>{{o}}</div>")) {
            v.state().set("hp", 1).set("o", 1);
            frame(v);
            id(v, "panel").setInnerHTML("<section><i id=i title='{{hp}}'>new {{hp}}</i><b id=b data-bind='text:hp'>-</b></section>");
            frame(v);
            assertEquals("new 1", text(v, "i"), "値が変わらなくても、足した次のフレームで埋まる");
            assertEquals("1", text(v, "b"));
            assertEquals("1", id(v, "i").getAttribute("title"));
            v.state().set("hp", 2);
            frame(v);
            assertEquals("new 2", text(v, "i"));
            add(v, "other", "<u id=u>{{hp}}</u>");
            v.state().set("o", 2);
            frame(v);
            assertEquals("2", text(v, "u"));
            assertEquals("22", text(v, "other"));
        }
    }

    @Test
    void sizesAskedRightAfterAddingMarkupAreThoseOfTheFilledContent() {
        try (View v = view("<div id=panel></div>")) {
            v.state().set("h", 70);
            frame(v);
            id(v, "panel").setInnerHTML("<p id=p style='height:{{h}}px'></p>");
            assertEquals(70, height(v, "p"));
        }
    }

    @Test
    void markupAddedInsideARowReadsTheRow() {
        try (View v = view("<ul id=l data-for='r in rows'><template><li id=r>{{n}}</li></template></ul>")) {
            v.state().setList("rows", rows(1, 2));
            frame(v);
            add(v, "r_k_2", "<i id=i>{{r.n}}/{{total}}</i>");
            v.state().set("total", 9);
            frame(v);
            assertEquals("row2/9", text(v, "i"));
            v.state().setList("rows", List.of(Map.of("id", "2", "n", "two")));
            frame(v);
            assertEquals("two/9", text(v, "i"));
        }
    }

    @Test
    void aReplacedListUsesItsOwnTemplate() {
        try (View v = view("<div id=host><ul id=l data-list=rows><template><li>A{{id}} </li></template></ul></div>")) {
            v.state().setList("rows", rows(1, 2));
            frame(v);
            assertEquals("A1 A2 ", text(v, "l"));
            id(v, "host").setInnerHTML("<ul id=l data-list=rows><template><li>B{{id}} </li></template></ul>");
            frame(v);
            assertEquals("B1 B2 ", text(v, "l"));
            v.state().setList("rows", rows(1, 3));
            frame(v);
            assertEquals("B1 B3 ", text(v, "l"));
        }
    }

    @Test
    void aBindingAttributeCanBeChangedLater() {
        try (View v = view("<p id=p data-bind='text:a'>-</p><p id=q>-</p><ul id=l></ul>")) {
            v.state().set("a", "A").set("b", "B").setList("rows", rows(1));
            frame(v);
            assertEquals("A", text(v, "p"));
            id(v, "p").setAttribute("data-bind", "text:b");
            ((HTMLElement) id(v, "q")).getDataset().put("bind", "text:b");
            id(v, "l").setAttribute("data-list", "rows");
            id(v, "l").setInnerHTML("<li>{{n}}</li>");
            frame(v);
            assertEquals("B", text(v, "p"));
            assertEquals("B", text(v, "q"));
            assertEquals("row1", text(v, "l"));
            v.state().set("b", "C").set("a", "D");
            frame(v);
            assertEquals("C", text(v, "p"));
            id(v, "p").removeAttribute("data-bind");
            v.state().set("b", "E");
            frame(v);
            assertEquals("C", text(v, "p"));
            assertEquals("E", text(v, "q"));
        }
    }

    // ---- 書かれた字句だけが雛形

    @Test
    void textWrittenByAScriptOrTheUserIsNotATemplate() {
        try (View v = view("<p id=a>x</p><p id=b title=y>{{k}}</p>")) {
            v.state().set("k", 1);
            frame(v);
            id(v, "a").setTextContent("{{k}}");
            id(v, "a").setAttribute("title", "{{k}}");
            id(v, "b").setAttribute("title", "{{k}}");
            v.state().set("k", 2);
            frame(v);
            v.state().forceSync();
            frame(v);
            assertEquals("{{k}} {{k}} {{k}} 2", text(v, "a") + " " + id(v, "a").getAttribute("title") + " " + id(v, "b").getAttribute("title") + " " + text(v, "b"));
        }
    }

    @Test
    void whatAScriptWroteStaysUntilTheBoundValueChanges() {
        try (View v = view("<p id=p class='row {{k}}'>{{t}}</p><i id=i data-class='sel:b'>{{o}}</i>")) {
            v.state().set("k", "a").set("t", "one").set("b", true).set("o", 1);
            frame(v);
            id(v, "p").getClassList().add("open");
            id(v, "p").getFirstChild().setTextContent("mine");
            v.state().set("t", "one").set("k", "b").set("o", 2);
            frame(v);
            assertEquals("row b", id(v, "p").getAttribute("class"), "変わった値は書く");
            assertEquals("mine", text(v, "p"), "変わっていない値は書き直さない");
            v.state().forceSync();
            frame(v);
            assertEquals("one", text(v, "p"), "forceSync は全てを当て直す");
            v.state().set("t", "two");
            frame(v);
            assertEquals("two", text(v, "p"));
        }
    }

    @Test
    void aCopyFilledByAScriptIsNotEmptiedAgain() {
        try (View v = view("<template id=m><p title='{{name}}'>{{name}} {{other}}</p></template><div id=host></div>")) {
            v.state().set("k", 1);
            frame(v);
            Element copy = (Element) ((io.github.bulixengine.api.html.HTMLTemplateElement) id(v, "m")).getContent().getFirstElementChild().cloneNode(true);
            ((Text) copy.getFirstChild()).setData("Ann {{other}}");
            copy.setAttribute("title", "Ann");
            id(v, "host").appendChild(copy);
            frame(v);
            v.state().set("k", 2).set("name", "Bob").set("other", "x");
            frame(v);
            assertEquals("Ann {{other}}", copy.getTextContent());
            assertEquals("Ann", copy.getAttribute("title"));

            Element untouched = (Element) ((io.github.bulixengine.api.html.HTMLTemplateElement) id(v, "m")).getContent().getFirstElementChild().cloneNode(true);
            id(v, "host").appendChild(untouched);
            frame(v);
            assertEquals("Bob x", untouched.getTextContent(), "書かれたままの写しは雛形のまま");
        }
    }

    @Test
    void aCopyOfAFilledElementIsAPlainCopy() {
        try (View v = view("<ul id=l data-list=rows><template><li><b>{{n}}</b> of {{total}}</li></template></ul><div id=host></div>")) {
            v.state().set("total", 2).setList("rows", rows(1, 2));
            frame(v);
            Node copy = id(v, "l").querySelectorAll("li").item(1).cloneNode(true);
            id(v, "host").appendChild(copy);
            v.state().set("total", 3).setList("rows", rows(1));
            frame(v);
            assertEquals("row2 of 2", text(v, "host"));
            assertEquals("row1 of 3", text(v, "l"));
        }
    }

    @Test
    void aCopyOfAListIsAListOfItsOwn() {
        for (String body : new String[]{"<template><li>{{n}} </li></template>", "<li>{{n}} </li>"}) {
            try (View v = view("<ul id=l data-list=rows>" + body + "</ul><div id=host></div>")) {
                v.state().setList("rows", rows(1, 2));
                frame(v);
                Element copy = (Element) id(v, "l").cloneNode(true);
                id(v, "l").setId("first");
                id(v, "host").appendChild(copy);
                frame(v);
                assertEquals("row1 row2 ", copy.getTextContent());
                v.state().setList("rows", rows(2, 3, 4));
                frame(v);
                assertEquals("row2 row3 row4 ", copy.getTextContent());
                assertEquals("row2 row3 row4 ", text(v, "first"));
            }
        }
    }

    // ---- 一覧

    @Test
    void whatIsWrittenAroundTheTemplateStays() {
        try (View v = view("<div id=l data-list=rows>\n <h1 id=h>{{title}}</h1>\n <template><p>{{n}};</p></template>\n <i id=foot>end</i>\n</div>")) {
            v.state().set("title", "T");
            frame(v);
            Element h = id(v, "h");
            assertEquals("T", h.getTextContent(), "行の値がまだ無くても、行でない所は埋まる");
            for (int[] n : new int[][]{{1, 2, 3}, {3, 1}, {}, {5, 6}}) {
                v.state().setList("rows", rows(n)).set("title", "T" + n.length);
                frame(v);
                StringBuilder want = new StringBuilder("T" + n.length + " ");
                for (int i : n) want.append("row").append(i).append(';');
                assertEquals((want + " end").replaceAll("\\s+", " "), text(v, "l").strip().replaceAll("\\s+", " "));
                assertSame(h, id(v, "h"));
            }
        }
    }

    @Test
    void aListWithoutATemplateElementTakesItsContentAsTheTemplate() {
        try (View v = view("<ul id=l data-list=rows>\n <li id=x title='{{id}}'>{{n}}</li>\n</ul>")) {
            frame(v);
            assertEquals("{{n}}", text(v, "l").strip(), "値が無い間は書かれたまま");
            for (int[] n : new int[][]{{1, 2, 3}, {3, 1}, {}, {5}}) {
                v.state().setList("rows", rows(n));
                frame(v);
                var items = id(v, "l").querySelectorAll("li");
                assertEquals(n.length, items.getLength());
                for (int i = 0; i < n.length; i++) {
                    Element li = (Element) items.item(i);
                    assertEquals("x_k_" + n[i] + " " + n[i] + " row" + n[i], li.getId() + " " + li.getAttribute("title") + " " + li.getTextContent());
                }
            }
        }
    }

    @Test
    void childrenAddedByAScriptStayBesideTheRows() {
        try (View v = view("<ul id=l data-list=rows><template><li>{{id}}</li></template></ul>")) {
            v.state().setList("rows", rows(1, 2));
            frame(v);
            add(v, "l", "<li id=mine>+</li>");
            v.state().setList("rows", rows(2, 3, 1));
            frame(v);
            assertEquals("231+", text(v, "l"));
            v.state().setList("rows", rows());
            frame(v);
            assertEquals("+", text(v, "l"));
            v.state().setList("rows", rows(4));
            frame(v);
            assertEquals("4+", text(v, "l"));
        }
    }

    @Test
    void rowsFollowTheValuesOutsideThem() {
        try (View v = view("<ul id=l data-list=rows><template><li>{{id}}/{{total}} <b data-if='total > 5'>!</b></li></template></ul>")) {
            v.state().set("total", 2).setList("rows", rows(1, 2));
            frame(v);
            Node first = id(v, "l").querySelector("li");
            assertEquals("1/2 !2/2 !", text(v, "l"));
            v.state().set("total", 6);
            frame(v);
            assertEquals("1/6 !2/6 !", text(v, "l"));
            assertFalse(id(v, "l").querySelector("b").hasAttribute("hidden"));
            assertSame(first, id(v, "l").querySelector("li"));
        }
    }

    @Test
    void listsInsideRowsFollowTheirOwnRows() {
        try (View v = view("<div id=l data-for='g in groups'><template><section>{{g.id}}:<ul data-for='r in rows'><template><li>{{g.id}}{{r.id}} </li></template></ul></section></template></div>")) {
            v.state().setList("groups", rows(1, 2)).setList("rows", rows(7, 8));
            frame(v);
            assertEquals("1:17 18 2:27 28 ", text(v, "l"));
            v.state().setList("rows", rows(8, 9));
            frame(v);
            assertEquals("1:18 19 2:28 29 ", text(v, "l"));
            v.state().setList("groups", rows(2));
            frame(v);
            assertEquals("2:28 29 ", text(v, "l"));
        }
    }

    @Test
    void rowsWithTheSameKeyAreAllShown() {
        try (View v = view("<ul id=l data-list=rows><template><li>{{n}} </li></template></ul>")) {
            for (int step = 0; step < 3; step++) {
                List<Map<String, String>> twice = new ArrayList<>(rows(1, 1, 2, 1));
                if (step == 1) twice.remove(2);
                v.state().setList("rows", twice);
                frame(v);
                assertEquals(step == 1 ? "row1 row1 row1 " : "row1 row1 row2 row1 ", text(v, "l"));
            }
        }
    }

    @Test
    void onlyTheRowsThatChangedAreWritten() {
        try (View v = view("<ul id=l data-list=rows><template><li>{{n}}<input value='{{n}}'></li></template></ul>")) {
            v.state().setList("rows", rows(1, 2, 3));
            frame(v);
            List<Element> before = new ArrayList<>();
            for (Node n : list(v)) before.add((Element) n);
            for (Element li : before) li.getFirstChild().setTextContent("mine");
            v.state().setList("rows", List.of(Map.of("id", "1", "n", "row1"), Map.of("id", "2", "n", "TWO"), Map.of("id", "3", "n", "row3")));
            frame(v);
            assertEquals("mineTWOmine", text(v, "l"));
            assertEquals(before, list(v));
        }
    }

    private static List<Node> list(View v) {
        List<Node> out = new ArrayList<>();
        var items = id(v, "l").querySelectorAll("li");
        for (int i = 0; i < items.getLength(); i++) out.add(items.item(i));
        return out;
    }

    // ---- 表示・隠す

    @Test
    void showingAnElementPutsBackTheDisplayItHad() {
        try (View v = view("<div id=a style='display:flex;width:{{w}}px' data-show=s></div><div id=b data-show=s data-orig-display=grid style='display:none'></div>")) {
            v.state().set("s", false).set("w", 5);
            frame(v);
            assertEquals("none none", display(v, "a") + " " + display(v, "b"));
            v.state().set("w", 6);
            frame(v);
            assertEquals("none", display(v, "a"), "ほかの値が変わっても隠したまま");
            v.state().set("s", true);
            frame(v);
            assertEquals("flex grid", display(v, "a") + " " + display(v, "b"));
            ((HTMLElement) id(v, "a")).getStyle().setProperty("display", "inline-block");
            v.state().set("s", false);
            frame(v);
            v.state().set("s", true);
            frame(v);
            assertEquals("inline-block", display(v, "a"), "隠す前にスクリプトが決めた display");
        }
    }

    private static String display(View v, String id) {
        return v.window().getComputedStyle(id(v, id)).getPropertyValue("display");
    }

    // ---- 翻訳

    @Test
    void aTranslatedViewTranslatesEveryDocumentAndWhatIsAddedLater() {
        String html = "<h1 id=h data-i18n=title>Fallback</h1><p id=p>{{i18n:hello}} {{x}}</p><div id=d></div>";
        try (View v = BulixEngine.html(html).size(300, 200).manualTime().i18n(k -> "T-" + k).build()) {
            for (int load = 0; load < 2; load++) {
                frame(v);
                assertEquals("T-title T-hello {{x}}", text(v, "h") + " " + text(v, "p"));
                id(v, "d").setInnerHTML("<input id=i data-i18n-placeholder=name>");
                frame(v);
                assertEquals("T-name", id(v, "i").getAttribute("placeholder"));
                v.load(html);
            }
        }
    }

    @Test
    void withoutValuesOrTranslationTheDocumentStaysAsWritten() {
        String html = "<h1 id=h data-i18n=title>Fallback</h1><p id=p>{{i18n:hello}} {{x}}</p>";
        try (View v = view(html)) {
            for (int load = 0; load < 2; load++) {
                frame(v);
                assertEquals("Fallback {{i18n:hello}} {{x}}", text(v, "h") + " " + text(v, "p"));
                v.load(html);
            }
        }
    }

    @Test
    void aLoadedDocumentIsFilledBeforeItsFirstFrame() {
        try (View v = view("<p>{{x}}</p>")) {
            v.state().set("x", 1).setList("rows", rows(1, 2));
            frame(v);
            v.load("<style>#s{height:{{x}}0px}</style><p id=p>{{x}}</p><div id=s></div><ul id=l data-list=rows><li>{{n}} </li></ul>");
            assertEquals("1", text(v, "p"));
            assertEquals("row1 row2 ", text(v, "l"));
            assertEquals(10, height(v, "s"), "シートの中の値");
            v.state().set("x", 2);
            frame(v);
            assertEquals(20, height(v, "s"));
        }
    }

    // ---- 知らせない口が残っていないこと（束縛のほか）

    @Test
    void settingAnIdReachesRulesAndObservers() {
        try (View v = view("<style>#new + p{color:" + RED + "}</style><b class=x>b</b><p id=t>t</p>")) {
            frame(v);
            List<String> seen = watch(v);
            doc(v).querySelector(".x").setId("new");
            frame(v);
            assertEquals(RED, color(v, "t"));
            doc(v).querySelector(".x").setId("");
            frame(v);
            frame(v);
            assertEquals("rgb(0, 0, 0)", color(v, "t"));
            assertEquals(List.of("b.id", "b.id"), seen);
        }
    }

    /** 残った印が次の文書へ移らないこと: 束縛は節の物なので、文書を替えれば前の文書の雛形・行は無くなる。 */
    @Test
    void theNextDocumentStartsFromItsOwnMarkup() {
        try (View v = view("<ul id=l data-list=rows><li>{{n}} </li></ul>")) {
            v.state().setList("rows", rows(1));
            frame(v);
            Element old = id(v, "l");
            v.load("<ol id=l data-list=rows><li>[{{n}}]</li></ol>");
            frame(v);
            assertNotSame(old, id(v, "l"));
            assertEquals("[row1]", text(v, "l"));
            v.state().setList("rows", rows(1, 2));
            frame(v);
            assertEquals("[row1][row2]", text(v, "l"));
            assertEquals("row1 ", old.getTextContent());
            assertNotNull(old.getOwnerDocument());
        }
    }

    /** 使う側の書き方（論理の側の仕事の中）でも同じ。 */
    @Test
    void theSameHoldsInsideAPostedTask() {
        try (View v = view("<div id=d></div>")) {
            Consumer<String> put = html -> v.post(w -> w.getDocument().getElementById("d").setInnerHTML(html));
            v.state().set("x", 1);
            put.accept("<p id=p>{{x}}</p>");
            frame(v);
            assertEquals("1", text(v, "p"));
            v.state().set("x", 2);
            put.accept("<p id=p>{{x}}!</p>");
            frame(v);
            assertEquals("2!", text(v, "p"));
        }
    }
}
