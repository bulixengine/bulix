package io.github.bulixengine.api.ui;

import static io.github.bulixengine.api.signal.Signals.computed;
import static io.github.bulixengine.api.signal.Signals.signal;
import static io.github.bulixengine.api.ui.UI.attr;
import static io.github.bulixengine.api.ui.UI.className;
import static io.github.bulixengine.api.ui.UI.div;
import static io.github.bulixengine.api.ui.UI.dynamic;
import static io.github.bulixengine.api.ui.UI.element;
import static io.github.bulixengine.api.ui.UI.fragment;
import static io.github.bulixengine.api.ui.UI.key;
import static io.github.bulixengine.api.ui.UI.li;
import static io.github.bulixengine.api.ui.UI.ref;
import static io.github.bulixengine.api.ui.UI.render;
import static io.github.bulixengine.api.ui.UI.span;
import static io.github.bulixengine.api.ui.UI.text;
import static io.github.bulixengine.api.ui.UI.ul;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.signal.SignalProbe;
import io.github.bulixengine.api.ui.css.Color;
import io.github.bulixengine.api.ui.css.CssClass;
import io.github.bulixengine.api.ui.css.Css;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.Window;
import java.util.List;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Java UI の、失敗・手直しされた木・終了の後の契約（計画書 §2.5 の BX-374 の C）。 */
class UiFailureContractTest {

    private View view;
    private Window window;
    private Element root;

    @BeforeEach
    void open() {
        view = BulixEngine.html("<div id=r></div>").size(100, 100).manualTime().build();
        window = view.window();
        root = window.getDocument().getElementById("r");
    }

    @AfterEach
    void close() {
        view.close();
    }

    /** DOM を変えた後のマイクロタスク（Mount の見張り）まで動かす。 */
    private void task(Runnable r) {
        view.post(w -> r.run()).join();
    }

    private Element foreign(String text) {
        Element e = window.getDocument().createElement("i");
        e.setTextContent(text);
        return e;
    }

    // ---- Mount

    /** 閉じると、描いた節だけを外す。利用者が間や端に足した節は残る。 */
    @Test
    void closingRemovesOnlyWhatWasDrawn() {
        var items = signal(List.of("1", "2"));
        Mount m = render(fragment(span("A"), dynamic(items, l -> l.stream().map(UI::li).toList()), span("B")), root);
        root.insertBefore(foreign("x"), root.getFirstElementChild().getNextSibling());
        root.appendChild(foreign("y"));
        root.querySelector("li").after(foreign("z"));
        items.set(List.of("3"));
        m.close();
        assertEquals("<i>x</i><i>z</i><i>y</i>", root.getInnerHTML());
    }

    /** 描いた節を利用者が外して別の節に替えていても、残っているものだけを外す。 */
    @Test
    void closingAfterTheLastNodeWasReplacedKeepsTheReplacement() {
        Mount m = render(fragment(span("A"), span("B")), root);
        root.getLastElementChild().replaceWith(foreign("C"));
        m.close();
        assertEquals("<i>C</i>", root.getInnerHTML());
    }

    /** 端の節だけが外れても、描いた節が 1 つでも残っていれば購読は続く。 */
    @Test
    void theMountLivesWhileAnyDrawnNodeIsAttached() {
        var s = signal("1");
        Mount m = render(fragment(span("A"), element("b", s), span("C")), root);
        task(() -> {
            root.getFirstElementChild().remove();
            root.getLastElementChild().remove();
        });
        assertFalse(m.isClosed());
        s.set("2");
        assertEquals("<b>2</b>", root.getInnerHTML());
        task(() -> root.getFirstElementChild().remove());
        assertTrue(m.isClosed());
    }

    /** 描き直しに失敗したら、前の中身と購読がそのまま残り、途中まで作った購読は残らない。 */
    @Test
    void aFailedRedrawLeavesThePreviousContent() {
        var s = signal("1");
        Mount m = render(span(s), root);
        int owned = m.ownedCount();
        RuntimeException boom = new RuntimeException("boom");
        assertSame(boom, assertThrows(RuntimeException.class, () -> m.render(div(span(s), ref(e -> { throw boom; })))));
        s.set("2");
        assertEquals("<span>2</span>", root.getInnerHTML());
        assertEquals(owned, m.ownedCount());
        assertEquals(1, SignalProbe.subscriberCount(s));
        m.close();
        assertEquals(0, SignalProbe.subscriberCount(s));
    }

    // ---- dynamic

    private static VNode row(String k) {
        return li(key(k), k);
    }

    /** 重複した key は何も変えずに断る。次の正しい値で元どおり動く。 */
    @Test
    void duplicateKeysChangeNothing() {
        var s = signal(List.of("a", "b"));
        render(ul(dynamic(s, l -> l.stream().map(UiFailureContractTest::row).toList())), root);
        assertThrows(IllegalArgumentException.class, () -> s.set(List.of("b", "c", "c")));
        assertEquals("ab", root.getTextContent());
        s.set(List.of());
        assertEquals("", root.getTextContent());
        s.set(List.of("c"));
        assertEquals("c", root.getTextContent());
    }

    /** 子を作る途中の失敗も、何も変えない（先に作った子の購読も残らない）。 */
    @Test
    void aFailingChildChangesNothing() {
        var inner = signal("in");
        var s = signal(List.of("a"));
        render(ul(dynamic(s, l -> l.stream().map(k -> k.equals("bad") ? li(ref(e -> { throw new IllegalStateException("bad"); }))
                : li(key(k), k, inner)).toList())), root);
        assertThrows(IllegalStateException.class, () -> s.set(List.of("b", "bad")));
        assertEquals("ain", root.getTextContent());
        assertEquals(1, SignalProbe.subscriberCount(inner));
        s.set(List.of("a", "b"));
        assertEquals("ainbin", root.getTextContent());
    }

    /** 並べ替えは利用者が間に足した節を消さず、動かなくてよい節を入れ直さない。 */
    @Test
    void reorderingKeepsForeignNodesAndUnmovedElements() {
        var s = signal(List.of("a", "b", "c"));
        render(ul(dynamic(s, l -> l.stream().map(UiFailureContractTest::row).toList())), root);
        Element ul = root.getFirstElementChild();
        Element a = ul.getFirstElementChild(), c = ul.getLastElementChild();
        a.after(foreign("x"));
        int[] moves = {0};
        task(() -> {
            var o = window.newMutationObserver((records, ob) -> moves[0] += records.size());
            o.observe(ul, io.github.bulixengine.api.observer.MutationObserverInit.builder().childList(true).build());
            s.set(List.of("a", "c"));
        });
        assertEquals("axc", root.getTextContent());
        assertSame(a, ul.getFirstElementChild());
        assertSame(c, ul.getLastElementChild());
        assertEquals(1, moves[0], "b を外すだけ");
    }

    /** 同じ DOM の節を返し続けても消えない。 */
    @Test
    void theSameDomNodeCanBeReturnedAgain() {
        Node n = foreign("n");
        var s = signal(1);
        render(div(dynamic(s, v -> v == 1 ? n : List.of("t", n))), root);
        s.set(2);
        assertEquals("tn", root.getTextContent());
        s.set(1);
        assertEquals("n", root.getTextContent());
    }

    /** 描いた所を利用者が空にした直後（見張りが購読を外す前）の値の変化は、何もせずに済む。 */
    @Test
    void aChangeAfterTheContentWasClearedIsIgnored() {
        var s = signal(List.of("a"));
        render(fragment(dynamic(s, l -> l.stream().map(UiFailureContractTest::row).toList())), root);
        task(() -> {
            root.setInnerHTML("");
            s.set(List.of("b"));
        });
        assertEquals("", root.getInnerHTML());
        assertEquals(0, SignalProbe.subscriberCount(s));
    }

    /** 同じ key の子は中身も使い回す（仕様）。変わる所は値に結ぶ。 */
    @Test
    void theSameKeyKeepsItsContentAndSignalsUpdateIt() {
        record Task(int id, String title) {}
        var s = signal(List.of(new Task(1, "before")));
        render(ul(dynamic(s, l -> l.stream().map(t -> li(key(t.id()), t.title() + "/",
                text(s, now -> now.stream().filter(x -> x.id() == t.id()).map(Task::title).findFirst().orElse("")))).toList())), root);
        Element li = root.querySelector("li");
        s.set(List.of(new Task(1, "after")));
        assertSame(li, root.querySelector("li"));
        assertEquals("before/after", li.getTextContent());
    }

    // ---- computed

    /** 計算が失敗した値は、元が変わるまで同じ失敗を返す（前の値を今の値として返さない）。 */
    @Test
    void aFailedComputationStaysFailedUntilItsInputChanges() {
        var n = signal(1);
        int[] runs = {0};
        var c = computed(n, x -> {
            runs[0]++;
            return 10 / x;
        });
        assertEquals(10, c.get());
        n.set(0);
        ArithmeticException first = assertThrows(ArithmeticException.class, c::get);
        assertSame(first, assertThrows(ArithmeticException.class, c::get));
        assertEquals(2, runs[0]);
        n.set(5);
        assertEquals(2, c.get());
    }

    /** 失敗した値を読む効果も、値が直れば動く。 */
    @Test
    void anEffectRecoversAfterAFailedComputation() {
        var n = signal(1);
        var c = computed(n, x -> 10 / x);
        var d = computed(c, x -> "v" + x);
        render(span(d), root);
        assertThrows(ArithmeticException.class, () -> n.set(0));
        assertEquals("v10", root.getTextContent());
        n.set(1); // 前と同じ値へ戻っても読める
        assertEquals("v10", root.getTextContent());
        n.set(2);
        assertEquals("v5", root.getTextContent());
    }

    // ---- className

    /** 値に結んだクラスは、ほかの指定が付けている名前を外さない（指定の順にも、値どうしの重なりにも依らない）。 */
    @Test
    void aBoundClassNameDoesNotRemoveNamesOthersGave() {
        var one = signal("base active");
        var two = signal("active shared");
        render(div(className(one), className("base"), className(two)), root);
        Element e = root.getFirstElementChild();
        one.set("shared");
        assertEquals("active base shared", sorted(e));
        two.set("");
        assertEquals("base shared", sorted(e));
        one.set(null);
        assertEquals("base", sorted(e));
    }

    private static String sorted(Element e) {
        return String.join(" ", new java.util.TreeSet<>(List.of(e.getClassName().trim().split(" +"))));
    }

    // ---- 子に置けない値

    /** CSS の宣言や値を子に置いた間違いは、画面の文字にならずに断る。 */
    @Test
    void valuesThatAreNotContentAreRejected() {
        assertThrows(IllegalArgumentException.class, () -> div(Css.color(Color.hex(0xff0000))));
        assertThrows(IllegalArgumentException.class, () -> div(Color.hex(0xff0000)));
        assertThrows(IllegalArgumentException.class, () -> div(new Object()));
        Consumer<Object> notContent = x -> { };
        assertThrows(IllegalArgumentException.class, () -> div(notContent));
        render(div("a", 1, 2.5, 'c', new StringBuilder("d"), true, null), root);
        assertEquals("a12.5cd", root.getTextContent());
    }

    // ---- 宣言の文字列

    /** 宣言の文字列は、引用符・括弧・注釈の中の区切りで割らない。 */
    @Test
    void declarationTextIsSplitOnlyBetweenDeclarations() {
        CssClass c = CssClass.of("quoted", "background-image: url(data:image/png;base64,AAAA); color: red; /* a; b */ width: 10px",
                "--x: \"a;b{c}\"; --y: 'it\\'s; ok'; --z: calc((1px + 2px) * 2)");
        render(div(c, attr("id", "q")), root);
        var style = window.getComputedStyle(window.getDocument().getElementById("q"));
        assertEquals("rgb(255, 0, 0)", style.getPropertyValue("color"));
        assertEquals("10px", style.getPropertyValue("width"));
        assertEquals("\"a;b{c}\"", style.getPropertyValue("--x").trim());
        assertEquals("'it\\'s; ok'", style.getPropertyValue("--y").trim());
        assertTrue(style.getPropertyValue("background-image").contains("base64,AAAA"));
        assertThrows(IllegalArgumentException.class, () -> CssClass.of("open", "color: red } .x { color: blue"));
        assertThrows(IllegalArgumentException.class, () -> CssClass.of("unclosed", "--x: \"a; color: red"));
    }
}
