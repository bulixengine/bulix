package io.github.bulixengine.api.ui;

import static io.github.bulixengine.api.signal.Signals.computed;
import static io.github.bulixengine.api.signal.Signals.signal;
import static io.github.bulixengine.api.ui.UI.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Comment;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.event.Event;
import io.github.bulixengine.api.signal.SignalProbe;
import io.github.bulixengine.api.signal.Signals;
import io.github.bulixengine.api.signal.WritableSignal;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Java UI の関数（計画書 §2.5 の BX-364A）: 要素・指定・イベント・値に結んだ文字と指定・{@code dynamic} の条件と key の繰り返し。
 * 画面は公開の View の文書へ描き、確かめるのも DOM の標準の口だけ（UI に要素を探す関数は無い）。
 */
class UiTest {

    private View view;
    private Document doc;
    private Element root;

    @BeforeEach
    void open() {
        view = BulixEngine.empty().size(320, 200).build();
        doc = view.window().getDocument();
        root = doc.createElement("div");
        root.setId("root");
        doc.getBody().appendChild(root);
    }

    @AfterEach
    void close() {
        view.close();
    }

    private Element q(String selector) {
        return doc.querySelector(selector);
    }

    @Test
    void elementsPropsAndChildren() {
        Ref<Element> input = new Ref<>();
        Element raw = doc.createElement("em");
        raw.setTextContent("raw");
        render(div(id("card"), className("card featured"), className("x"), attr("data-n", 3), attr("hidden", false), attr("open", true),
                attr("title", (Object) null), style("color: red; margin: 2px"), style("--gap", "4px"),
                label(htmlFor("name"), "Name"), input(ref(input), id("name"), attr("type", "text")),
                fragment("a", List.of("b", span("c")), null, true), raw, 42), root);
        Element card = q("#card");
        assertEquals("card featured x", card.getClassName());
        assertEquals("3", card.getAttribute("data-n"));
        assertFalse(card.hasAttribute("hidden"), "false の属性は付けない");
        assertEquals("", card.getAttribute("open"), "true は値の無い属性");
        assertFalse(card.hasAttribute("title"), "null の属性は付けない");
        assertEquals("red", card.getStyle().getPropertyValue("color"));
        assertEquals("4px", card.getStyle().getPropertyValue("--gap"));
        assertEquals("name", q("label").getAttribute("for"), "htmlFor は for 属性");
        assertSame(q("#name"), input.get(), "ref は描いた要素を受け取る");
        assertEquals("Nameabcraw42", card.getTextContent());
        assertSame(raw, card.getChildNodes().item(card.getChildNodes().getLength() - 2), "DOM の節はそのまま置く");
    }

    @Test
    void textFollowsItsSignalInTheSameTextNode() {
        WritableSignal<Integer> count = signal(1);
        render(div(id("counter"), text(count, n -> n + " 件"), " / ", count), root);
        Element counter = q("#counter");
        Node first = counter.getFirstChild();
        assertEquals("1 件 / 1", counter.getTextContent());
        count.set(42);
        assertEquals("42 件 / 42", counter.getTextContent());
        assertSame(first, counter.getFirstChild(), "同じ Text の中身だけが替わる");
        WritableSignal<String> none = signal(null);
        render(span(id("empty"), text(none, s -> s), none), root);
        assertEquals("", q("#empty").getTextContent(), "null は空の文字");
    }

    @Test
    void boundPropsFollowTheirSignalsAndKeepOtherClasses() {
        WritableSignal<Boolean> active = signal(false);
        WritableSignal<Integer> width = signal(10);
        WritableSignal<String> height = signal("5px");
        List<String> applied = new ArrayList<>();
        render(div(id("box"), className("card"), className(computed(active, a -> a ? "active pulse" : "idle")),
                attr("aria-pressed", active), style("width", computed(width, w -> w + "px")), style("height", height),
                bind(width, (el, w) -> applied.add(el.getId() + "=" + w))), root);
        Element box = q("#box");
        assertEquals("card idle", box.getClassName());
        assertFalse(box.hasAttribute("aria-pressed"));
        active.set(true);
        width.set(20);
        assertEquals("card active pulse", box.getClassName(), "前に足した名前だけを替え、静的なクラスは残す");
        assertTrue(box.getClassList().contains("pulse"));
        box.getClassList().remove("pulse"); // 外から外した名前があっても付け替えは壊れない
        active.set(false);
        assertEquals("card idle", box.getClassName());
        active.set(true);
        assertEquals("", box.getAttribute("aria-pressed"));
        assertEquals("20px", box.getStyle().getPropertyValue("width"));
        assertEquals(List.of("box=10", "box=20"), applied);
        assertEquals("5px", box.getStyle().getPropertyValue("height"));
        height.set(null);
        assertEquals("", box.getStyle().getPropertyValue("height"), "null で外す");
    }

    @Test
    void eventsReceiveTheDomEvent() {
        List<String> seen = new ArrayList<>();
        render(button(id("b"), onClick(e -> seen.add(e.getType() + ":" + ((Element) e.getTarget()).getId())), "go"), root);
        Event click = view.window().newEvent("click");
        q("#b").dispatchEvent(click);
        assertEquals(List.of("click:b"), seen);
    }

    @Test
    void dynamicSwitchesChildrenWithoutAWrapperAndDisposesTheReplacedOnesInPlace() {
        WritableSignal<String> tab = signal("home");
        WritableSignal<Integer> count = signal(0);
        Mount mount = render(div(id("app"), dynamic(tab, t -> t.equals("home") ? p(id("home"), count) : p(id("other"), "other"))), root);
        Element app = q("#app");
        assertEquals(3, app.getChildNodes().getLength(), "子 1 つと 2 つの注釈（包む要素は無い）");
        assertTrue(app.getFirstChild() instanceof Comment);
        assertEquals(1, SignalProbe.subscriberCount(count));
        tab.set("other");
        assertNull(q("#home"));
        assertNotNull(q("#other"));
        assertEquals(0, SignalProbe.subscriberCount(count), "入れ替えた子の購読はその場で外れる");
        tab.set("home");
        assertEquals("0", q("#home").getTextContent());
        mount.close();
        assertEquals(0, root.getChildNodes().getLength(), "close は描いた節を外す");
        assertEquals(0, SignalProbe.subscriberCount(count) + SignalProbe.subscriberCount(tab));
    }

    private record Task(int id, String title) {}

    @Test
    void keyedChildrenKeepTheirNodesAndSubscriptionsAcrossReorders() {
        WritableSignal<List<Task>> tasks = signal(List.of(new Task(1, "a"), new Task(2, "b"), new Task(3, "c")));
        WritableSignal<String> suffix = signal("!");
        render(element("ul", id("list"), dynamic(tasks, list -> list.stream()
                .map(t -> li(key(t.id()), attr("data-id", t.id()), t.title(), suffix)).toList())), root);
        Element ul = q("#list");
        Element a = q("[data-id='1']");
        Element c = q("[data-id='3']");
        assertEquals(3, SignalProbe.subscriberCount(suffix));
        tasks.set(List.of(new Task(3, "c"), new Task(4, "d"), new Task(1, "a")));
        assertEquals(List.of("3", "4", "1"), ids(ul), "並べ替えと足した子");
        assertSame(a, q("[data-id='1']"), "同じ key の節は使い回す");
        assertSame(c, q("[data-id='3']"));
        assertEquals(3, SignalProbe.subscriberCount(suffix), "外した子（2）の購読はその場で外れる");
        suffix.set("?");
        assertEquals("c?", c.getTextContent(), "使い回した子の購読は生きている");
        assertEquals(3, doc.querySelectorAll("#list > li").getLength(), "子のセレクタはそのまま当たる");
        assertThrows(IllegalArgumentException.class, () -> tasks.set(List.of(new Task(5, "x"), new Task(5, "y"))), "同じ key は 2 つ置けない");
    }

    private static List<String> ids(Element ul) {
        List<String> out = new ArrayList<>();
        for (Element e = ul.getFirstElementChild(); e != null; e = e.getNextElementSibling()) out.add(e.getAttribute("data-id"));
        return out;
    }

    @Test
    void misuseFailsLoudly() {
        Prop bound = attr("x", signal(1));
        assertThrows(IllegalStateException.class, () -> bound.apply(root), "値に結んだ指定は描く範囲の外で掛けられない");
        assertThrows(IllegalArgumentException.class, () -> fragment(id("x")), "指定は要素にだけ");
        assertThrows(IllegalArgumentException.class, () -> div(key(1), key(2)), "key は 1 つ");
        assertThrows(IllegalArgumentException.class, () -> render(div(), doc.createTextNode("t")), "子を持てない節には描けない");
    }
}
