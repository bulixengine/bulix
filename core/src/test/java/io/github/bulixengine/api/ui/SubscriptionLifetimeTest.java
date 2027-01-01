package io.github.bulixengine.api.ui;

import static io.github.bulixengine.api.signal.Signals.computed;
import static io.github.bulixengine.api.signal.Signals.signal;
import static io.github.bulixengine.api.ui.UI.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.signal.Signal;
import io.github.bulixengine.api.signal.SignalProbe;
import io.github.bulixengine.api.signal.Signals;
import io.github.bulixengine.api.signal.WritableSignal;
import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 購読の持ち主（計画書 §2.5 の BX-364A の完了条件。BX-337 の同名の試験を広げた）: {@code NoHtmlSiteApp} と同じ形の画面
 * （{@code dynamic} でタブのページを作り直し、ページの中で導いた値・属性・スタイル・クラス・key の繰り返しが値を購読する）で、
 * タブの切替 100 回・同じ親への描き直し・外からの削除と付け直し・文書の交換のどれでも、通知の重複が 0 で、購読の数と Mount が持つ数が
 * 初回の定常の値に戻り、外したページは回収できる。
 */
class SubscriptionLifetimeTest {

    private record Task(int id, String title, boolean done) {}

    /** NoHtmlSiteApp の形の画面。 */
    private static final class App {
        final WritableSignal<String> activeTab = signal("home");
        final WritableSignal<List<Task>> tasks = signal(List.of(new Task(1, "Pickaxe", false), new Task(2, "Lantern", true)));
        final WritableSignal<String> filter = signal("all");
        final WritableSignal<Boolean> dark = signal(true);
        final WritableSignal<Integer> counter = signal(1);
        /** 画面の外で作った導出（ページから購読される間だけ tasks を購読する）。 */
        final Signal<Long> openCount = computed(tasks, l -> l.stream().filter(t -> !t.done()).count());
        /** ホームのページの中の導出が動いた回数（画面に無いページの分まで計算し直していないか）。 */
        final AtomicInteger homeRecomputes = new AtomicInteger();
        /** 1 回の変化で各ページの文字の効果が動いた回数（重複の通知を数える）。 */
        final AtomicInteger counterWrites = new AtomicInteger();
        /** 最後に作ったホームのページの節（回収できるかを見る）。 */
        WeakReference<Element> lastHome = new WeakReference<>(null);

        VNode app() {
            return div(id("app"),
                    div(tab("home"), tab("tasks"), tab("settings")),
                    dynamic(activeTab, t -> switch (t) {
                        case "tasks" -> tasksPage();
                        case "settings" -> settingsPage();
                        default -> homePage();
                    }));
        }

        private VNode tab(String key) {
            return button(id("tab-" + key), className(computed(activeTab, t -> t.equals(key) ? "active" : "")), key);
        }

        private VNode homePage() {
            return div(id("home"), ref(el -> lastHome = new WeakReference<>(el)),
                    span(id("open"), text(openCount, n -> {
                        homeRecomputes.incrementAndGet();
                        return n + " open";
                    })),
                    p(attr("hidden", computed(dark, d -> !d)), "dark"),
                    div(id("bar"), style("width", computed(counter, c -> c * 10 + "px")), attr("data-count", counter),
                            bind(counter, (el, c) -> counterWrites.incrementAndGet())));
        }

        private VNode tasksPage() {
            Signal<List<Task>> visible = computed(tasks, filter,
                    (l, f) -> l.stream().filter(t -> f.equals("all") || (f.equals("open") == !t.done())).toList());
            return div(id("tasks"),
                    element("ul", dynamic(visible, list -> list.stream()
                            .map(t -> li(key(t), className(t.done() ? "task done" : "task"), attr("data-id", t.id()), t.title())).toList())),
                    span(text(openCount, n -> n + " left")));
        }

        private VNode settingsPage() {
            return div(id("settings"), button(className(computed(dark, d -> d ? "on" : "off")), "theme"),
                    p(attr("hidden", dark), "light only"));
        }

        int[] counts() {
            return new int[]{SignalProbe.subscriberCount(activeTab), SignalProbe.subscriberCount(tasks), SignalProbe.subscriberCount(filter),
                    SignalProbe.subscriberCount(dark), SignalProbe.subscriberCount(counter), SignalProbe.subscriberCount(openCount)};
        }
    }

    private static final String[] CYCLE = {"tasks", "settings", "home"};

    private static View view() {
        return BulixEngine.empty().size(320, 200).manualTime().clearColor(0xFFFFFFFF).build();
    }

    @Test
    void switchingTabsAHundredTimesReturnsToTheSteadyStateOfTheFirstSwitch() {
        App app = new App();
        Mount mount;
        int[] afterFirst;
        int ownedAfterFirst;
        try (View v = view()) {
            Document doc = v.window().getDocument();
            mount = render(app.app(), doc.getBody());
            v.frame(0, true);
            for (String t : CYCLE) app.activeTab.set(t); // 1 回目の一巡（ホームへ戻る）
            afterFirst = app.counts();
            ownedAfterFirst = mount.ownedCount();
            assertTrue(afterFirst[1] > 0 && afterFirst[5] > 0, "前提: ホームのページが tasks を（openCount を通して）購読している");
            WeakReference<Element> firstHome = app.lastHome;
            for (int i = 0; i < 100; i++) app.activeTab.set(CYCLE[i % CYCLE.length]);
            app.activeTab.set("home");
            assertArrayEquals(afterFirst, app.counts(), "100 回切り替えた後も購読の数は 1 回目と同じ");
            assertEquals(ownedAfterFirst, mount.ownedCount(), "Mount が持つ効果と範囲の数も 1 回目と同じ");
            v.frame(16, true);

            app.homeRecomputes.set(0);
            app.counterWrites.set(0);
            app.tasks.update(l -> {
                List<Task> next = new ArrayList<>(l);
                next.add(new Task(3, "Compass", false));
                return List.copyOf(next);
            });
            app.counter.set(5);
            assertEquals(1, app.homeRecomputes.get(), "画面に無いページの導出は計算し直さない（今のホームの 1 つだけ）");
            assertEquals(1, app.counterWrites.get(), "1 回の変化の通知は 1 回（外したページへ重ねて届かない）");
            assertEquals("2 open", doc.getElementById("open").getTextContent());
            assertTrue(collected(firstHome), "外した最初のホームのページは回収できる（どこからも持たれていない）");
        }
        assertTrue(mount.isClosed(), "ビューを閉じると（pagehide）Mount も閉じる");
        assertArrayEquals(new int[6], app.counts(), "ビューを閉じると全ての購読が外れる");
    }

    @Test
    void renderingAgainIntoTheSameParentDisposesThePreviousRenderInPlace() {
        App app = new App();
        try (View v = view()) {
            Element body = v.window().getDocument().getBody();
            Mount mount = render(app.app(), body);
            int[] first = app.counts();
            int owned = mount.ownedCount();
            Element oldBar = v.window().getDocument().getElementById("bar");
            for (int i = 0; i < 100; i++) mount.render(app.app());
            assertArrayEquals(first, app.counts(), "描き直すたびに前の購読はその場で外れる");
            assertEquals(owned, mount.ownedCount());
            app.counter.set(7);
            assertEquals("1", oldBar.getAttribute("data-count"), "外したページの属性は追わない");
            assertEquals("7", v.window().getDocument().getElementById("bar").getAttribute("data-count"));
            mount.close();
            assertArrayEquals(new int[6], app.counts());
            assertEquals(0, body.getChildNodes().getLength());
        }
    }

    @Test
    void removalFromOutsideEndsTheMountAtTheCheckpointUnlessReattached() {
        App app = new App();
        try (View v = view()) {
            Element body = v.window().getDocument().getBody();
            Element host = v.window().getDocument().createElement("section");
            body.appendChild(host);
            Mount mount = render(app.app(), host);
            int[] first = app.counts();

            v.post(w -> { // 外して同じ仕事の中で付け直す: checkpoint では木の中にあるので生きている
                Element appEl = w.getDocument().getElementById("app");
                host.removeChild(appEl);
                w.getDocument().getBody().appendChild(appEl);
            });
            assertFalse(mount.isClosed(), "付け直した部分木の購読は残る");
            assertArrayEquals(first, app.counts());
            app.counter.set(3);
            assertEquals("3", v.window().getDocument().getElementById("bar").getAttribute("data-count"));

            v.post(w -> { // 入れ物へ戻してから入れ物ごと外す（祖先の削除）
                host.appendChild(w.getDocument().getElementById("app"));
                w.getDocument().getBody().removeChild(host);
            });
            assertTrue(mount.isClosed(), "外から外した部分木は checkpoint で購読を外す");
            assertArrayEquals(new int[6], app.counts());

            Mount direct = render(app.app(), body);
            v.post(w -> w.getDocument().getElementById("app").remove()); // 描いた節そのものを外す
            assertTrue(direct.isClosed());
            assertArrayEquals(new int[6], app.counts());
        }
    }

    @Test
    void loadingAnotherDocumentEndsTheOldDocumentsMounts() {
        App app = new App();
        try (View v = view()) {
            Document first = v.window().getDocument();
            Mount mount = render(app.app(), first.getBody());
            boolean[] hidden = {false};
            first.getDefaultView().addEventListener("pagehide", e -> hidden[0] = true);
            v.load("<html><body><p>next</p></body></html>");
            assertTrue(hidden[0], "前の文書の Window に pagehide が届く（寿命の終わり）");
            assertTrue(mount.isClosed());
            assertArrayEquals(new int[6], app.counts(), "前の文書の購読は全て外れる");
            Document second = v.window().getDocument();
            assertNotSame(first.getDefaultView(), second.getDefaultView(), "新しい文書は新しい Window");
            Mount next = render(app.app(), second.getBody());
            assertTrue(app.counts()[0] > 0, "新しい文書には結べる");
            next.close();
        }
        assertArrayEquals(new int[6], app.counts());
    }

    /** 弱い参照が回収されるまで GC を促す（回収されなければ false）。 */
    private static boolean collected(WeakReference<?> ref) {
        for (int i = 0; i < 20 && ref.get() != null; i++) System.gc();
        return ref.get() == null;
    }
}
