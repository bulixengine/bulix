package io.github.bulixengine.core.l5_host.accessibility;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.ErrorReport;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.accessibility.AccessibilityNode;
import io.github.bulixengine.api.accessibility.AccessibilityRole;
import io.github.bulixengine.api.accessibility.AccessibilityUpdate;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.event.Subscription;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.form.HTMLSelectElement;
import io.github.bulixengine.api.frame.ElementHandle;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

/** 読み上げの口の約束（BX-222A）: 木と要素の対応・変わったことの知らせ・頼まれなくても読む文・操作・スレッドと終わり。役割と名前の決まりは、ほかの 2 つの試験が見る。 */
class ViewAccessibilityTest {

    private static View view(String body) {
        View v = BulixEngine.html("<!DOCTYPE html><title> The  page </title><body>" + body).size(400, 300).manualTime().build();
        v.frame(0, true);
        return v;
    }

    private static Document doc(View v) {
        return v.window().getDocument();
    }

    private static ElementHandle handle(View v, String id) {
        return v.elements().handle(doc(v).getElementById(id));
    }

    private static AccessibilityNode node(View v, String id) {
        return v.accessibility().tree().node(handle(v, id)).orElseThrow();
    }

    /** 1 秒ずつ進めてフレームを組む（続けて変わる間に空ける間隔より長い）。 */
    private static final class Clocked {
        final View view;
        final List<AccessibilityUpdate> updates = new ArrayList<>();
        double now;

        Clocked(View view) {
            this.view = view;
        }

        List<AccessibilityUpdate> step() {
            return step(1000);
        }

        List<AccessibilityUpdate> step(double ms) {
            updates.clear();
            view.frame(now += ms, false);
            return List.copyOf(updates);
        }

        List<String> said() {
            return step().stream().flatMap(u -> u.announcements().stream()).map(a -> a.live() + " " + a.text()).toList();
        }
    }

    // ---- 木 ----

    @Test
    void theTreeStartsAtTheDocumentAndFindsNodesByElement() {
        try (View v = view("<main id=m><button id=b>Go</button><p id=gone hidden>x</p></main>")) {
            var tree = v.accessibility().tree();
            assertEquals(AccessibilityRole.DOCUMENT, tree.root().role());
            assertEquals("The page", tree.root().name());
            AccessibilityNode b = tree.node(handle(v, "b")).orElseThrow();
            assertEquals("Go", b.name());
            assertSame(doc(v).getElementById("b"), v.elements().resolve(b.element()).orElseThrow());
            assertTrue(tree.node(handle(v, "gone")).isEmpty(), "描いていない要素は木に無い");
            assertTrue(tree.focused().isEmpty());
            assertEquals(tree, v.accessibility().tree(), "変わっていなければ、値で等しい");
        }
    }

    @Test
    void theTreeShowsChangesThatAreNotOnTheScreenYet() {
        try (View v = view("<p id=p>one</p>")) {
            doc(v).getElementById("p").setTextContent("two");
            assertEquals("two", node(v, "p").children().getFirst().name());
        }
    }

    @Test
    void theFocusedNodeFollowsTheActiveDescendant() {
        try (View v = view("<div role=listbox tabindex=0 id=l aria-activedescendant=o2><div role=option id=o1>a</div><div role=option id=o2>b</div></div>")) {
            assertTrue(v.accessibility().focus(handle(v, "l")));
            assertEquals("b", v.accessibility().tree().focused().orElseThrow().name());
            doc(v).getElementById("l").removeAttribute("aria-activedescendant");
            assertEquals(AccessibilityRole.LISTBOX, v.accessibility().tree().focused().orElseThrow().role());
        }
    }

    @Test
    void aPasswordIsNeverInTheTree() {
        try (View v = view("<label>Secret <input type=password id=p value=hunter2></label><button aria-labelledby='w p' id=b>x</button><span id=w>With</span>"
                + "<div role=status id=s aria-labelledby=p>ok</div>")) {
            assertEquals("•••••••", node(v, "p").value().orElseThrow());
            assertTrue(node(v, "p").password());
            assertFalse(node(v, "b").password());
            assertEquals("With •••••••", node(v, "b").name());
            StringBuilder all = new StringBuilder();
            collect(v.accessibility().tree().root(), all);
            assertFalse(all.toString().contains("hunter"), all.toString());
        }
    }

    private static void collect(AccessibilityNode n, StringBuilder out) {
        out.append(n).append(n.description()).append('\n');
        for (AccessibilityNode c : n.children()) collect(c, out);
    }

    @Test
    void cyclesAndSelfReferencesEnd() {
        try (View v = view("<div id=a aria-owns=b aria-labelledby='a b' role=group>A<div id=b aria-owns=a aria-labelledby=a role=group>B</div></div>"
                + "<label id=l>L <input id=i aria-labelledby='l i'><span aria-labelledby=i>s</span></label>"
                + "<label for=y id=q><input id=x></label><label for=x id=r><input id=y></label><button aria-labelledby='q r x y' id=z>z</button>")) {
            assertFalse(v.accessibility().tree().root().children().isEmpty());
        }
    }

    // ---- 知らせ ----

    @Test
    void aListenerHearsTheCurrentTreeOnceAndThenOnlyChanges() {
        try (View v = view("<button id=b>Go</button><p id=p>x</p>")) {
            Clocked c = new Clocked(v);
            Subscription s = v.accessibility().onUpdate(c.updates::add);
            assertEquals(1, c.step().size(), "登録した後の最初のフレームで 1 度");
            assertEquals(0, c.step().size(), "変わらなければ来ない");
            doc(v).getElementById("b").setAttribute("aria-label", "Start");
            assertEquals(0, v.untilNextFrameMs(), "読む物だけの変化でも、フレームを頼む");
            List<AccessibilityUpdate> u = c.step();
            assertEquals(1, u.size());
            assertEquals("Start", u.getFirst().tree().node(handle(v, "b")).orElseThrow().name());
            doc(v).getElementById("p").setAttribute("data-x", "1");
            assertEquals(0, c.step().size(), "木の変わらない変化は来ない");
            s.close();
            doc(v).getElementById("b").setAttribute("aria-label", "Again");
            assertEquals(0, c.step().size(), "やめた後は来ない");
            assertNotEquals(0, v.untilNextFrameMs(), "やめた後は、フレームも頼まない");
        }
    }

    @Test
    void aSecondListenerHearsTheCurrentTreeToo() {
        try (View v = view("<button id=b>Go</button>")) {
            Clocked c = new Clocked(v);
            List<AccessibilityUpdate> late = new ArrayList<>();
            v.accessibility().onUpdate(c.updates::add);
            c.step();
            v.accessibility().onUpdate(late::add);
            assertEquals(0, c.step().size());
            assertEquals(1, late.size());
        }
    }

    @Test
    void changesInARowAreGatheredButFocusIsToldAtOnce() {
        try (View v = view("<button id=b>0</button><button id=c>c</button>")) {
            Clocked c = new Clocked(v);
            v.accessibility().onUpdate(c.updates::add);
            c.step();
            int told = 0;
            for (int i = 1; i <= 60; i++) { // 16 ms ごとに 60 回変わる（960 ms）
                doc(v).getElementById("b").setTextContent(Integer.toString(i));
                told += c.step(16).size();
            }
            assertTrue(told >= 8 && told <= 10, "約 100 ms に 1 度のはず: " + told);
            doc(v).getElementById("b").setTextContent("last");
            if (c.step(1).isEmpty()) { // 待たせた変化は、次の期限に自分で起きて知らせる
                assertTrue(v.untilNextFrameMs() > 0 && v.untilNextFrameMs() <= 101, "次の期限: " + v.untilNextFrameMs());
                assertEquals(1, c.step(101).size());
            }
            v.accessibility().focus(handle(v, "c"));
            List<AccessibilityUpdate> u = c.step(1);
            assertEquals(1, u.size(), "フォーカスの移りは待たせない");
            assertEquals("c", u.getFirst().tree().focused().orElseThrow().name());
        }
    }

    @Test
    void whatIsTypedReachesTheListener() {
        try (View v = view("<input id=i aria-label=N>")) {
            Clocked c = new Clocked(v);
            v.accessibility().onUpdate(c.updates::add);
            v.accessibility().focus(handle(v, "i"));
            c.step();
            v.input().dispatch(io.github.bulixengine.api.input.HostInput.text("ab"));
            assertEquals("ab", c.step().getFirst().tree().focused().orElseThrow().value().orElseThrow());
        }
    }

    @Test
    void statesThatAreNotAttributesReachTheListener() {
        try (View v = view("<input id=c type=checkbox><input id=r type=range><input id=t><select id=s><option>a<option>b</select>")) {
            Clocked c = new Clocked(v);
            v.accessibility().onUpdate(c.updates::add);
            c.step();
            List<Runnable> changes = List.of(() -> ((HTMLInputElement) doc(v).getElementById("c")).setChecked(true),
                    () -> ((HTMLInputElement) doc(v).getElementById("r")).setValue("70"),
                    () -> ((HTMLInputElement) doc(v).getElementById("t")).setCustomValidity("no"), // 見た目は変わらない
                    () -> ((HTMLSelectElement) doc(v).getElementById("s")).setValue("b"),
                    () -> doc(v).setTitle("New"));
            for (int i = 0; i < changes.size(); i++) {
                changes.get(i).run();
                assertEquals(1, c.step().size(), "変化 " + i);
            }
        }
    }

    @Test
    void aChangeOfTheWindowThatHidesElementsReachesTheListener() {
        try (View v = view("<style>@media (max-width: 250px) { #b { display: none } }</style><button id=b>Go</button><button>Stay</button>")) {
            Clocked c = new Clocked(v);
            v.accessibility().onUpdate(c.updates::add);
            c.step();
            v.resize(200, 300);
            assertTrue(c.step().getFirst().tree().node(handle(v, "b")).isEmpty(), "DOM は変わらないが、箱が消えた");
        }
    }

    @Test
    void aListenerMayStopListeningWhileItIsCalled() {
        try (View v = view("<p>x</p>")) {
            Clocked c = new Clocked(v);
            int[] heard = new int[1];
            Subscription[] s = new Subscription[1];
            s[0] = v.accessibility().onUpdate(u -> {
                heard[0]++;
                s[0].close();
            });
            v.accessibility().onUpdate(c.updates::add);
            assertEquals(1, c.step().size());
            doc(v).setTitle("New");
            assertEquals(1, c.step().size());
            assertEquals(1, heard[0]);
        }
    }

    @Test
    void theListenerKeepsHearingAfterAnotherPageIsLoaded() {
        try (View v = view("<p role=status>old</p>")) {
            Clocked c = new Clocked(v);
            v.accessibility().onUpdate(c.updates::add);
            c.step();
            long before = c.view.accessibility().tree().documentGeneration();
            v.load("<!DOCTYPE html><title>Two</title><body><p role=status id=s>new</p>");
            List<AccessibilityUpdate> u = c.step();
            assertEquals(1, u.size());
            assertEquals("Two", u.getFirst().tree().root().name());
            assertNotEquals(before, u.getFirst().tree().documentGeneration());
            assertEquals(List.of(), u.getFirst().announcements(), "頁の初めの文字は、頼まれるまで読まない");
            doc(v).getElementById("s").setTextContent("saved");
            assertEquals(List.of("POLITE saved"), c.said());
        }
    }

    @Test
    void aThrowingListenerIsReportedAndTheOthersStillHear() {
        List<ErrorReport> errors = new ArrayList<>();
        try (View v = BulixEngine.html("<p>x</p>").size(100, 50).manualTime().onError(errors::add).build()) {
            List<AccessibilityUpdate> heard = new ArrayList<>();
            v.accessibility().onUpdate(u -> { throw new IllegalStateException("受け手の失敗"); });
            v.accessibility().onUpdate(heard::add);
            v.frame(0, true);
            assertEquals(1, heard.size());
            assertEquals(1, errors.size());
            assertEquals("ViewAccessibility#onUpdate", errors.getFirst().detail());
        }
    }

    @Test
    void aHiddenViewWaitsUntilItIsShown() {
        try (View v = view("<button id=b>Go</button>")) {
            Clocked c = new Clocked(v);
            v.accessibility().onUpdate(c.updates::add);
            c.step();
            v.setVisible(false);
            doc(v).getElementById("b").setAttribute("aria-label", "Start");
            assertEquals(0, c.step().size());
            assertNotEquals(0, v.untilNextFrameMs(), "見えない間は起こさない");
            v.setVisible(true);
            assertEquals(1, c.step().size());
        }
    }

    // ---- 頼まれなくても読む文 ----

    private static Clocked listening(View v) {
        Clocked c = new Clocked(v);
        v.accessibility().onUpdate(c.updates::add);
        c.step();
        return c;
    }

    @Test
    void liveRegionsSayOnlyWhatWasAdded() {
        try (View v = view("<ul id=l aria-live=polite><li>a</li></ul><p id=p>x</p>")) {
            Clocked c = listening(v);
            Element l = doc(v).getElementById("l");
            Element li = doc(v).createElement("li");
            li.setTextContent("b");
            l.appendChild(li);
            assertEquals(List.of("POLITE • b"), c.said());
            l.removeChild(l.getFirstElementChild());
            assertEquals(List.of(), c.said(), "消えただけなら読まない");
            doc(v).getElementById("p").setTextContent("y");
            assertEquals(List.of(), c.said(), "領域の外は読まない");
        }
    }

    @Test
    void statusAndAlertsAreReadWhole() {
        try (View v = view("<div role=status>Items:<p id=n>1</p></div><output id=o></output><div id=box></div>")) {
            Clocked c = listening(v);
            doc(v).getElementById("n").setTextContent("2");
            assertEquals(List.of("POLITE Items: 2"), c.said());
            doc(v).getElementById("o").setTextContent("5");
            assertEquals(List.of("POLITE 5"), c.said());
            doc(v).getElementById("box").setInnerHTML("<div role=alert>Low <i>health</i></div>");
            assertEquals(List.of("ASSERTIVE Low health"), c.said(), "後から現れた知らせも読む");
        }
    }

    @Test
    void busyRegionsWaitAndNestedRegionsSpeakForThemselves() {
        try (View v = view("<div id=r aria-live=polite><span id=a>1</span><div aria-live=assertive id=in>x</div></div>")) {
            Clocked c = listening(v);
            doc(v).getElementById("r").setAttribute("aria-busy", "true");
            doc(v).getElementById("a").setTextContent("2");
            assertEquals(List.of(), c.said());
            doc(v).getElementById("a").setTextContent("3");
            doc(v).getElementById("r").removeAttribute("aria-busy");
            assertEquals(List.of("POLITE 3"), c.said());
            doc(v).getElementById("in").setTextContent("y");
            assertEquals(List.of("ASSERTIVE y"), c.said());
        }
    }

    // ---- 操作 ----

    @Test
    void pressingDoesWhatEnterDoes() {
        try (View v = view("<button id=b>x</button><button id=d disabled>x</button><input type=checkbox id=c><details><summary id=s>S</summary><p>t</p></details>"
                + "<select id=e><option>a<option>b</select><input id=t><div inert><button id=n>x</button></div>")) {
            List<String> events = new ArrayList<>();
            for (String id : new String[]{"b", "d", "n"}) doc(v).getElementById(id).addEventListener("click", e -> events.add(id));
            assertTrue(v.accessibility().press(handle(v, "b")));
            assertEquals("b", ((Element) doc(v).getActiveElement()).getId(), "押した要素へフォーカスも移る");
            assertFalse(v.accessibility().press(handle(v, "d")));
            assertFalse(v.accessibility().press(handle(v, "n")));
            assertEquals(List.of("b"), events);
            assertTrue(v.accessibility().press(handle(v, "c")));
            assertEquals(AccessibilityNode.Toggle.ON, node(v, "c").checked().orElseThrow());
            assertTrue(v.accessibility().press(handle(v, "s")));
            assertTrue(node(v, "s").expanded().orElseThrow());
            assertTrue(v.accessibility().press(handle(v, "e")));
            assertTrue(node(v, "e").expanded().orElseThrow(), "一覧が開く");
            assertTrue(v.accessibility().press(handle(v, "t")));
            assertTrue(node(v, "t").focused());
        }
    }

    @Test
    void focusMovesOnlyToWhatCanTakeIt() {
        try (View v = view("<button id=b>x</button><button id=d disabled>x</button><p id=p>x</p>"
                + "<button id=g style='display:none'>x</button><div id=t tabindex=-1>x</div><div inert><button id=n>x</button></div>")) {
            List<String> events = new ArrayList<>();
            for (String type : new String[]{"focus", "blur"}) {
                for (String id : new String[]{"b", "t"}) doc(v).getElementById(id).addEventListener(type, e -> events.add(id + "." + type));
            }
            assertTrue(v.accessibility().focus(handle(v, "b")));
            assertTrue(v.accessibility().focus(handle(v, "b")), "元からあれば、そのまま真");
            for (String id : new String[]{"d", "p", "g", "n"}) assertFalse(v.accessibility().focus(handle(v, id)), id);
            assertTrue(node(v, "b").focused(), "断っても、前のフォーカスは残る");
            assertTrue(v.accessibility().focus(handle(v, "t")));
            assertEquals(List.of("b.focus", "b.blur", "t.focus"), events);
        }
    }

    @Test
    void settingAValueTellsThePageLikeAUser() {
        try (View v = view("<input id=t value=a><input id=r type=range min=0 max=10 step=5><select id=s><option value=1>One<option value=2>Two<option disabled>No</select>"
                + "<input id=o readonly value=q><input id=d disabled><select id=e disabled><option>One</select><textarea id=m></textarea><button id=b>x</button><input id=p type=password>")) {
            List<String> events = new ArrayList<>();
            for (String type : new String[]{"input", "change"}) {
                doc(v).addEventListener(type, e -> events.add(((Element) e.getTarget()).getId() + "." + type));
            }
            var a = v.accessibility();
            assertTrue(a.setValue(handle(v, "t"), "one\ntwo"));
            assertEquals("onetwo", node(v, "t").value().orElseThrow());
            assertEquals(List.of("t.input", "t.change"), events);
            assertTrue(a.setValue(handle(v, "t"), "onetwo"));
            assertEquals(2, events.size(), "同じ値なら何も届かない");
            assertTrue(a.setValue(handle(v, "r"), "7"));
            assertEquals(5, node(v, "r").valueNow().orElseThrow(), "刻みに合わせる");
            assertFalse(a.setValue(handle(v, "r"), "much"));
            assertTrue(a.setValue(handle(v, "s"), "Two"));
            assertEquals("Two", node(v, "s").value().orElseThrow());
            assertTrue(a.setValue(handle(v, "s"), "1"));
            assertEquals("One", node(v, "s").value().orElseThrow());
            assertFalse(a.setValue(handle(v, "s"), "No"));
            assertFalse(a.setValue(handle(v, "s"), "Three"));
            assertFalse(a.setValue(handle(v, "o"), "x"));
            assertFalse(a.setValue(handle(v, "d"), "x"));
            assertFalse(a.setValue(handle(v, "e"), "One"));
            assertFalse(a.setValue(handle(v, "b"), "x"));
            assertTrue(a.setValue(handle(v, "m"), "one\ntwo"));
            assertEquals("one\ntwo", node(v, "m").value().orElseThrow());
            assertTrue(a.setValue(handle(v, "p"), "abc"));
            assertEquals("•••", node(v, "p").value().orElseThrow());
        }
    }

    @Test
    void scrollingBringsTheElementIntoTheView() {
        try (View v = view("<div style='height:2000px'></div><button id=b>x</button><p id=h hidden>x</p>")) {
            assertTrue(v.accessibility().scrollIntoView(handle(v, "b")));
            v.frame(16, false);
            var r = ((io.github.bulixengine.api.html.HTMLElement) doc(v).getElementById("b")).getBoundingClientRect();
            assertTrue(r.getTop() >= 0 && r.getBottom() <= 300, r.toString());
            assertFalse(v.accessibility().scrollIntoView(handle(v, "h")));
        }
    }

    // ---- ハンドル・スレッド・終わり ----

    @Test
    void foreignHandlesAreRefusedAndOldOnesDoNothing() {
        try (View v = view("<button id=b>x</button>"); View other = view("<button id=b>x</button>")) {
            ElementHandle theirs = handle(other, "b"), old = handle(v, "b");
            assertThrows(IllegalArgumentException.class, () -> v.accessibility().press(theirs));
            doc(v).getElementById("b").remove();
            assertFalse(v.accessibility().press(old));
            assertFalse(v.accessibility().focus(old));
            assertFalse(v.accessibility().setValue(old, "x"));
            assertFalse(v.accessibility().scrollIntoView(old));
        }
    }

    @Test
    void theTreeBelongsToTheLogicSide() throws Exception {
        try (View v = BulixEngine.html("<button id=b>Go</button>").size(100, 50).workerThread().build()) {
            v.post(w -> { }).get(20, TimeUnit.SECONDS);
            assertThrows(IllegalStateException.class, () -> v.accessibility().tree());
            String[] name = new String[1];
            v.post(w -> name[0] = v.accessibility().tree().node(v.elements().handle(w.getDocument().getElementById("b"))).orElseThrow().name()).get(20, TimeUnit.SECONDS);
            assertEquals("Go", name[0]);
        }
    }

    @Test
    void aClosedViewHearsNothingAndDoesNotFail() {
        View v = view("<button id=b>x</button>");
        List<AccessibilityUpdate> heard = new ArrayList<>();
        var a = v.accessibility();
        ElementHandle b = handle(v, "b");
        Subscription s = a.onUpdate(heard::add);
        v.close();
        s.close();
        a.onUpdate(heard::add).close();
        assertFalse(a.press(b));
        assertEquals(List.of(), heard);
    }
}
