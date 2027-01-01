package io.github.bulixengine.demo.nohtml;

import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.form.HTMLInputElement;
import io.github.bulixengine.api.ui.Prop;
import io.github.bulixengine.api.signal.Signal;
import io.github.bulixengine.api.ui.VNode;
import io.github.bulixengine.api.signal.WritableSignal;
import io.github.bulixengine.api.ui.css.Color;
import io.github.bulixengine.api.ui.css.Length;
import io.github.bulixengine.core.l5_host.view_surface.standalone_view.StandaloneHost;
import io.github.bulixengine.core.l5_host.native_window.StandaloneViewer;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static io.github.bulixengine.api.signal.Signals.computed;
import static io.github.bulixengine.api.signal.Signals.effect;
import static io.github.bulixengine.api.signal.Signals.signal;
import static io.github.bulixengine.api.ui.UI.*;
import static io.github.bulixengine.api.ui.css.Css.hex;
import static io.github.bulixengine.api.ui.css.Css.inline;
import static io.github.bulixengine.api.ui.css.Css.width;
import static io.github.bulixengine.demo.nohtml.NoHtmlSiteStyles.*;

/**
 * HTML ファイルも HTML 文字列も CSS 文字列も一切使わず、Java UI（{@link io.github.bulixengine.api.ui.UI}・{@link io.github.bulixengine.api.signal.Signals}）
 * と型付きスタイル ({@link io.github.bulixengine.api.ui.css.CssClass}) だけで 1 から Web サイトを構築するデモアプリ。
 *
 * <p>見た目は {@link NoHtmlSiteStyles} に集め、ここは構造と状態だけを書く。テーマはトークン（CSS 変数）の組で、
 * 切り替えは body のクラス 1 つ、アクセント色は {@code ACCENT} トークン 1 つを変えるだけで全体に及ぶ。</p>
 *
 * <pre>
 * ./gradlew :core-desktop:runNoHtmlSite                                 窓で表示（リサイズ可）
 * ./gradlew :core-desktop:runNoHtmlSite --args="--png no-html.png --after 1200"  窓なしで PNG 出力
 * </pre>
 */
public final class NoHtmlSiteApp {
    private static final DateTimeFormatter CLOCK_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    private record TaskItem(int id, String title, String tag, boolean done) {
        TaskItem toggle() {
            return new TaskItem(id, title, tag, !done);
        }
    }

    private record PaletteCard(String name, Color color, String role) {}

    private static final List<PaletteCard> PALETTE = List.of(
            new PaletteCard("Sky Cyan", hex(0x38bdf8), "Primary / Highlights"),
            new PaletteCard("Violet Pulse", hex(0x8b5cf6), "Interactive Controls"),
            new PaletteCard("Emerald Mint", hex(0x10b981), "Success & Healthy"),
            new PaletteCard("Amber Glow", hex(0xf59e0b), "Warnings & Focus")
    );

    private NoHtmlSiteApp() {}

    public static void main(String[] args) throws Exception {
        StandaloneViewer.launchEmpty(args, NoHtmlSiteApp::wire);
    }

    static void wire(StandaloneHost view) {
        Element body = view.document().getBody();

        var activeTab = signal("dashboard");
        var darkMode = signal(true);
        var accent = signal(PALETTE.getFirst().color());
        var autoTick = signal(true);
        var ticks = signal(0);
        var counter = signal(3);
        var clock = signal(LocalTime.now().format(CLOCK_FMT));

        var nextTaskId = new AtomicInteger(5);
        var draftTitle = signal("");
        var filterQuery = signal("");
        var statusFilter = signal("all"); // all | open | done
        var tasks = signal(List.of(
                new TaskItem(1, "HTML レス DOM 構築を確認", "Core", true),
                new TaskItem(2, "dynamic と key で動的タブとリストを実装", "UI DSL", true),
                new TaskItem(3, "ダーク／ライトテーマとアクセントカラーを切替", "UI", false),
                new TaskItem(4, "ウィンドウリサイズとスクロール挙動を確認", "Layout", false)
        ));

        var selectedPalette = signal(0);

        var openCount = computed(tasks, l -> (int) l.stream().filter(t -> !t.done()).count());
        var doneCount = computed(tasks, l -> (int) l.stream().filter(TaskItem::done).count());
        var filteredTasks = computed(() -> {
            String q = filterQuery.get().trim().toLowerCase();
            String status = statusFilter.get();
            return tasks.get().stream()
                    .filter(t -> switch (status) {
                        case "open" -> !t.done();
                        case "done" -> t.done();
                        default -> true;
                    })
                    .filter(t -> q.isEmpty()
                            || t.title().toLowerCase().contains(q)
                            || t.tag().toLowerCase().contains(q))
                    .toList();
        }, tasks, filterQuery, statusFilter);

        // テーマ（トークンの組）とアクセント色を body に付ける。子孫はトークン経由で色を受け取る
        // body は描く入れ物なので、値に結ぶのは効果で（アプリと同じ寿命）
        PAGE.apply(body);
        effect(darkMode, d -> {
            body.getClassList().remove((d ? LIGHT : DARK).className());
            (d ? DARK : LIGHT).apply(body);
        });
        effect(accent, c -> body.getStyle().setProperty(ACCENT.name(), c.css()));

        // 1 秒ごとに時計とライブメトリクスを更新
        view.timers().setInterval(() -> {
            clock.set(LocalTime.now().format(CLOCK_FMT));
            if (Boolean.TRUE.equals(autoTick.get())) {
                ticks.update(t -> t + 1);
            }
        }, 1000);

        render(
                div(id("app-shell"),
                        Header(activeTab, darkMode, clock, openCount),
                        div(id("workspace"), WORKSPACE,
                                Sidebar(activeTab, tasks, openCount, doneCount),
                                element("main", id("content-scroll"), CONTENT,
                                        dynamic(activeTab, tab -> switch (tab) {
                                            case "tasks" -> TasksPage(tasks, filteredTasks, draftTitle, filterQuery, statusFilter, nextTaskId);
                                            case "palette" -> PalettePage(selectedPalette, accent);
                                            case "settings" -> SettingsPage(darkMode, autoTick);
                                            default -> DashboardPage(ticks, counter, openCount, doneCount, autoTick);
                                        })
                                )
                        ),
                        Footer(activeTab, ticks, darkMode, accent)
                ), body);
    }

    private static VNode Header(WritableSignal<String> activeTab, WritableSignal<Boolean> darkMode, Signal<String> clock, Signal<Integer> openCount) {
        return header(HEADER,
                div(DOT),
                div(column(0), GROW,
                        span(BRAND_TITLE, "Bulix Pure-Java Site"),
                        small(BRAND_SUB, "0 HTML files / 0 HTML strings / 0 CSS strings — built 100% from Java DSL")
                ),
                span(PILL, text(openCount, n -> n + " open tasks")),
                span(CLOCK, clock),
                nav(row(8),
                        NavButton("Dashboard", "dashboard", activeTab),
                        NavButton("Tasks", "tasks", activeTab),
                        NavButton("Palette", "palette", activeTab),
                        NavButton("Settings", "settings", activeTab)
                ),
                button(attr("type", "button"), THEME_BTN,
                        onClick(e -> darkMode.update(d -> !Boolean.TRUE.equals(d))),
                        text(darkMode, v -> v ? "Light Mode" : "Dark Mode"))
        );
    }

    private static VNode NavButton(String label, String key, WritableSignal<String> activeTab) {
        return button(attr("type", "button"), NAV_BTN, toggleClass(ACTIVE, computed(activeTab, key::equals)),
                onClick(e -> activeTab.set(key)),
                label);
    }

    private static VNode Sidebar(WritableSignal<String> activeTab, WritableSignal<List<TaskItem>> tasks,
                                 Signal<Integer> openCount, Signal<Integer> doneCount) {
        return aside(SIDEBAR,
                div(SECTION_LABEL, "WORKSPACE SUMMARY"),
                div(column(8),
                        StatRow("Total tasks", computed(tasks, l -> String.valueOf(l.size()))),
                        StatRow("Remaining", computed(openCount, String::valueOf)),
                        StatRow("Completed", computed(doneCount, String::valueOf))
                ),
                div(DIVIDER),
                div(SECTION_LABEL, "QUICK JUMP"),
                div(column(6),
                        SidebarLink("Overview & Live Pulse", "dashboard", activeTab),
                        SidebarLink("Task Manager", "tasks", activeTab),
                        SidebarLink("Theme Palette", "palette", activeTab),
                        SidebarLink("App Preferences", "settings", activeTab)
                )
        );
    }

    private static VNode StatRow(String label, Signal<String> value) {
        return div(STAT_ROW,
                span(LABEL, label),
                span(STAT_VALUE, value));
    }

    private static VNode SidebarLink(String label, String key, WritableSignal<String> activeTab) {
        return button(attr("type", "button"), SIDE_LINK, toggleClass(ACTIVE, computed(activeTab, key::equals)),
                onClick(e -> activeTab.set(key)),
                label);
    }

    private static VNode DashboardPage(Signal<Integer> ticks, WritableSignal<Integer> counter, Signal<Integer> openCount,
                                       Signal<Integer> doneCount, WritableSignal<Boolean> autoTick) {
        return section(column(18),
                // Hero panel
                div(CARD,
                        h1(TITLE, "Built Entirely Without HTML"),
                        p(LEAD, "This entire web interface is composed from pure-Java UI builders, signal / computed, "
                                + "typed style classes and theme tokens, dynamic() routing, and keyed list rendering "
                                + "starting from an empty document."),
                        div(row(10),
                                button(attr("type", "button"), BTN_PRIMARY,
                                        onClick(e -> counter.update(c -> c + 1)),
                                        "Boost Scale (+1)"),
                                button(attr("type", "button"), BTN_GHOST,
                                        onClick(e -> counter.set(1)),
                                        "Reset Scale"),
                                button(attr("type", "button"), BTN_TOGGLE, toggleClass(ON, autoTick),
                                        onClick(e -> autoTick.update(v -> !Boolean.TRUE.equals(v))),
                                        text(autoTick, v -> v ? "Live Pulse: ON" : "Live Pulse: PAUSED"))
                        )
                ),
                // KPI Cards
                div(row(14), WRAP,
                        KpiCard("Live Timer Ticks", computed(ticks, t -> t + "s"), "setInterval(1000ms)"),
                        KpiCard("Interactive Scale", computed(counter, c -> "x" + c), "Signal<Integer> binding"),
                        KpiCard("Open Tasks", computed(openCount, String::valueOf), "Derived via computed"),
                        KpiCard("Completed Tasks", computed(doneCount, String::valueOf), "Derived via computed")
                ),
                // Live signal bars
                div(CARD,
                        h2(HEADING, "Reactive Signal Channels"),
                        IntStream.range(0, 4).mapToObj(idx -> SignalBar("Channel " + (idx + 1), idx, ticks, counter)).toList()
                )
        );
    }

    private static VNode KpiCard(String title, Signal<String> value, String subtitle) {
        return div(KPI,
                span(KPI_LABEL, title),
                span(KPI_VALUE, value),
                small(CAPTION, subtitle));
    }

    private static VNode SignalBar(String label, int channel, Signal<Integer> ticks, WritableSignal<Integer> counter) {
        var percent = computed(ticks, counter, (t, c) -> 20 + ((t * (channel + 2) * 11 + c * 17 + channel * 13) % 75));
        return div(row(12),
                span(SIGNAL_LABEL, label),
                div(TRACK,
                        div(TRACK_FILL, inline(width(computed(percent, p -> Length.pct(p)))))),
                span(SIGNAL_VALUE, text(percent, p -> p + "%"))
        );
    }

    private static VNode TasksPage(WritableSignal<List<TaskItem>> tasks, Signal<List<TaskItem>> filteredTasks,
                                   WritableSignal<String> draftTitle, WritableSignal<String> filterQuery, WritableSignal<String> statusFilter,
                                   AtomicInteger nextTaskId) {
        return section(column(16),
                div(CARD,
                        h2(HEADING, "Reactive Task Board"),
                        // 新規タスク追加フォーム
                        div(row(10),
                                input(id("new-task-input"), attr("type", "text"), INPUT, GROW,
                                        attr("placeholder", "新しいタスク名を入力..."),
                                        valueOf(draftTitle)),
                                button(attr("type", "button"), BTN_PRIMARY,
                                        onClick(e -> {
                                            String title = draftTitle.get().trim();
                                            if (title.isEmpty()) {
                                                title = "Dynamic Java Component #" + nextTaskId.get();
                                            }
                                            int id = nextTaskId.getAndIncrement();
                                            String finalTitle = title;
                                            tasks.update(list -> {
                                                List<TaskItem> next = new ArrayList<>(list);
                                                next.add(0, new TaskItem(id, finalTitle, "Custom", false));
                                                return next;
                                            });
                                            draftTitle.set("");
                                        }),
                                        "+ Add Task")
                        ),
                        // 検索 & ステータスフィルタ
                        div(row(10), WRAP,
                                input(id("task-search"), attr("type", "text"), SEARCH,
                                        attr("placeholder", "キーワードで絞り込み..."),
                                        valueOf(filterQuery)),
                                FilterChip("All", "all", statusFilter),
                                FilterChip("Open", "open", statusFilter),
                                FilterChip("Done", "done", statusFilter)
                        )
                ),
                // タスク一覧 (each)
                div(column(10),
                        dynamic(filteredTasks, shown -> shown.stream().map(item -> div(key(item), TASK_ROW,
                                button(attr("type", "button"), BTN_STATUS, item.done() ? className(DONE) : null,
                                        onClick(e -> tasks.update(list -> list.stream()
                                                .map(t -> t.id() == item.id() ? t.toggle() : t)
                                                .toList())),
                                        item.done() ? "DONE" : "OPEN"),
                                div(column(2), GROW,
                                        span(TASK_TITLE, item.done() ? className(DONE) : null, item.title()),
                                        small(CAPTION, "#" + item.id() + "  [" + item.tag() + "]")
                                ),
                                button(attr("type", "button"), BTN_DANGER,
                                        onClick(e -> tasks.update(list -> list.stream()
                                                .filter(t -> t.id() != item.id())
                                                .toList())),
                                        "Delete")
                        )).toList())
                )
        );
    }

    /** 入力欄の値と文字の値を両向きに結ぶ（打った値を書き、外から変えた値を欄へ戻す）。 */
    private static List<Prop> valueOf(WritableSignal<String> value) {
        return List.of(
                bind(value, (el, v) -> {
                    var input = (HTMLInputElement) el;
                    if (!input.getValue().equals(v)) input.setValue(v);
                }),
                onInput(e -> value.set(((HTMLInputElement) e.getTarget()).getValue())));
    }

    private static VNode FilterChip(String label, String key, WritableSignal<String> statusFilter) {
        return button(attr("type", "button"), FILTER_CHIP, toggleClass(ACTIVE, computed(statusFilter, key::equals)),
                onClick(e -> statusFilter.set(key)),
                label);
    }

    private static VNode PalettePage(WritableSignal<Integer> selectedPalette, WritableSignal<Color> accent) {
        return section(column(16),
                h2(HEADING, "Interactive Accent Palette"),
                p(NOTE, "カードをクリックするとサイト全体のアクセントカラーが即座に切り替わります。"),
                div(row(14), WRAP,
                        IntStream.range(0, PALETTE.size()).mapToObj(idx -> {
                            PaletteCard card = PALETTE.get(idx);
                            return div(SWATCH_CARD, toggleClass(ACTIVE, computed(selectedPalette, s -> s == idx)),
                                    inline(SWATCH.is(card.color())),
                                    onClick(e -> {
                                        selectedPalette.set(idx);
                                        accent.set(card.color());
                                    }),
                                    div(SWATCH_PREVIEW),
                                    span(SWATCH_NAME, card.name()),
                                    code(SWATCH_CODE, card.color().hexString() + " — " + card.role())
                            );
                        }).toList()
                )
        );
    }

    private static VNode SettingsPage(WritableSignal<Boolean> darkMode, WritableSignal<Boolean> autoTick) {
        return section(CARD,
                h2(HEADING, "Preferences"),
                div(SPREAD,
                        div(column(2),
                                span(STRONG, "Appearance Theme"),
                                small(CAPTION, "Toggle dark/light theme tokens on <body>")
                        ),
                        button(attr("type", "button"), BTN_PRIMARY,
                                onClick(e -> darkMode.update(d -> !Boolean.TRUE.equals(d))),
                                text(darkMode, v -> v ? "Switch to Light Theme" : "Switch to Dark Theme"))
                ),
                div(SPREAD,
                        div(column(2),
                                span(STRONG, "Realtime Signal Timer"),
                                small(CAPTION, "Controls 1-second setInterval signal pulse updates")
                        ),
                        button(attr("type", "button"), BTN_TOGGLE, toggleClass(ON, autoTick),
                                onClick(e -> autoTick.update(v -> !Boolean.TRUE.equals(v))),
                                text(autoTick, v -> v ? "Pause Timer" : "Resume Timer"))
                )
        );
    }

    private static VNode Footer(WritableSignal<String> activeTab, Signal<Integer> ticks, WritableSignal<Boolean> darkMode, WritableSignal<Color> accent) {
        var status = computed(
                () -> "tab=" + activeTab.get()
                        + " | ticks=" + ticks.get()
                        + " | theme=" + (Boolean.TRUE.equals(darkMode.get()) ? "dark" : "light")
                        + " | accent=" + accent.get().hexString(),
                activeTab, ticks, darkMode, accent
        );
        return footer(FOOTER,
                span("Bulix Demo — No HTML Mode"),
                span(MONO, status)
        );
    }
}
