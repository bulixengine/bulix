package io.github.bulixengine.api.ui;

import static io.github.bulixengine.api.ui.UI.attr;
import static io.github.bulixengine.api.ui.UI.button;
import static io.github.bulixengine.api.ui.UI.cls;
import static io.github.bulixengine.api.ui.UI.div;
import static io.github.bulixengine.api.ui.UI.each;
import static io.github.bulixengine.api.ui.UI.id;
import static io.github.bulixengine.api.ui.UI.p;
import static io.github.bulixengine.api.ui.UI.render;
import static io.github.bulixengine.api.ui.UI.show;
import static io.github.bulixengine.api.ui.UI.span;
import static io.github.bulixengine.api.ui.UI.style;
import static io.github.bulixengine.api.ui.UI.watch;
import static io.github.bulixengine.api.ui.UI.when;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.AbortSignal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

/**
 * 計画書 M6a-0 の完了条件（M6f ④ から前倒し）: {@code NoHtmlSiteApp} と同じ形の画面（{@code watch} でタブのページを作り直し、ページの中で
 * {@code map}・{@code each}・{@code when}・{@code show}・{@code style}・{@code attr} が状態を購読する）で、タブを 100 回切り替えた後の購読の数が
 * 1 回目と等しく、面を閉じる・別の文書を読み込むと全て外れる。
 *
 * <p>以前は購読に持ち主が無く、ページを作り直すたびに古いページの購読と導出した状態が積もった（N 回切り替えると、1 回の変更で画面に無い
 * ページの値を N 回計算し直した）。</p>
 */
class SubscriptionLifetimeTest {

    private record Task(int id, String title, boolean done) {}

    /** NoHtmlSiteApp の形の画面と、購読を数える状態。 */
    private static final class App {
        final State<String> activeTab = State.of("home");
        final State<List<Task>> tasks = State.of(List.of(new Task(1, "Pickaxe", false), new Task(2, "Lantern", true)));
        final State<String> filter = State.of("all");
        final State<Boolean> dark = State.of(true);
        final State<Integer> counter = State.of(1);
        /** 画面の外で作った導出（ページから購読される間だけ tasks を購読する）。 */
        final State<Long> openCount = tasks.map(l -> l.stream().filter(t -> !t.done()).count());
        /** ホームのページの中で作る導出の関数が動いた回数（画面に無いページの分まで計算し直していないか）。 */
        final AtomicInteger homeRecomputes = new AtomicInteger();

        void mount(Element body) {
            render(body, div(id("app"),
                    div(tab("home"), tab("tasks"), tab("settings")),
                    watch(activeTab, tab -> switch (tab) {
                        case "tasks" -> tasksPage();
                        case "settings" -> settingsPage();
                        default -> homePage();
                    })));
        }

        private VElement tab(String key) {
            return button(id("tab-" + key), when("active", activeTab.map(key::equals)), key);
        }

        private VElement homePage() {
            return div(id("home"),
                    span(id("open"), openCount.map(n -> {
                        homeRecomputes.incrementAndGet();
                        return n + " open";
                    })),
                    p(show(dark), "dark"),
                    div(style("width", counter.map(c -> c * 10 + "px")), attr("data-count", counter)));
        }

        private VElement tasksPage() {
            State<List<Task>> visible = State.combine(tasks, filter,
                    (l, f) -> l.stream().filter(t -> f.equals("all") || (f.equals("open") == !t.done())).toList());
            return div(id("tasks"),
                    each(visible, t -> div(cls("task", when("done", State.of(t.done()))), attr("data-id", t.id()), t.title())),
                    span(openCount.map(n -> n + " left")));
        }

        private VElement settingsPage() {
            return div(id("settings"), button(cls(dark.map(d -> d ? "on" : "off")), "theme"),
                    p(UI.hidden(dark.map(d -> !d)), "dark only"));
        }

        int[] counts() {
            return new int[]{activeTab.listenerCount(), tasks.listenerCount(), filter.listenerCount(), dark.listenerCount(),
                    counter.listenerCount(), openCount.listenerCount()};
        }
    }

    private static final String[] CYCLE = {"tasks", "settings", "home"};

    @Test
    void switchingTabsAHundredTimesKeepsTheSubscriptionCountOfTheFirstSwitch() {
        App app = new App();
        try (View surface = BulixEngine.empty().size(320, 200).clearColor(0xFFFFFFFF).build()) {
            app.mount(surface.window().getDocument().getBody());
            surface.frame(0, true);
            for (String tab : CYCLE) app.activeTab.set(tab); // 1 回目の一巡（ホームへ戻る）
            int[] afterFirst = app.counts();
            assertTrue(afterFirst[1] > 0 && afterFirst[5] > 0, "前提: ホームのページが tasks を（openCount を通して）購読している");
            for (int i = 0; i < 100; i++) app.activeTab.set(CYCLE[i % CYCLE.length]);
            app.activeTab.set("home");
            assertArrayEquals(afterFirst, app.counts(), "100 回切り替えた後も購読の数は 1 回目と同じ");
            surface.frame(16, true);

            // 画面に無いページの導出は計算し直さない（以前は作ったページの数だけ動いた）
            app.homeRecomputes.set(0);
            app.tasks.update(l -> {
                List<Task> next = new ArrayList<>(l);
                next.add(new Task(3, "Compass", false));
                return List.copyOf(next);
            });
            assertEquals(1, app.homeRecomputes.get(), "今のホームのページの 1 つだけ");
            assertEquals("2 open", surface.window().getDocument().getElementById("open").getTextContent());
        }
        assertArrayEquals(new int[6], app.counts(), "面を閉じると全ての購読が外れる");
    }

    @Test
    void aReplacedPageStopsFollowingTheStateAndTheNewOneFollowsIt() {
        App app = new App();
        try (View surface = BulixEngine.empty().size(320, 200).build()) {
            app.mount(surface.window().getDocument().getBody());
            Element oldOpen = surface.window().getDocument().getElementById("open");
            Element oldWidth = (Element) oldOpen.getNextSibling().getNextSibling();
            app.activeTab.set("tasks");
            app.activeTab.set("home");
            app.counter.set(7);
            app.tasks.set(List.of());
            assertEquals("1 open", oldOpen.getTextContent(), "外したページの文字は追わない");
            assertEquals("1", oldWidth.getAttribute("data-count"), "外したページの属性は追わない");
            Element open = surface.window().getDocument().getElementById("open");
            assertEquals("0 open", open.getTextContent());
            assertEquals("7", ((Element) open.getNextSibling().getNextSibling()).getAttribute("data-count"));
        }
    }

    @Test
    void loadingAnotherDocumentEndsTheOldDocumentsSubscriptions() {
        App app = new App();
        try (View surface = BulixEngine.empty().size(320, 200).build()) {
            Document first = surface.window().getDocument();
            app.mount(first.getBody());
            boolean[] hidden = {false};
            first.getDefaultView().addEventListener("pagehide", e -> hidden[0] = true);
            surface.load("<html><body><p>next</p></body></html>");
            assertTrue(hidden[0], "前の文書の Window に pagehide が届く（寿命の終わり）");
            assertArrayEquals(new int[6], app.counts(), "前の文書の購読は全て外れる");
            Document second = surface.window().getDocument();
            assertNotNull(second);
            assertFalse(second.getDefaultView() == first.getDefaultView(), "新しい文書は新しい Window");
            app.mount(second.getBody());
            assertTrue(app.counts()[0] > 0, "新しい文書には結べる");
        }
        assertArrayEquals(new int[6], app.counts());
    }
}
