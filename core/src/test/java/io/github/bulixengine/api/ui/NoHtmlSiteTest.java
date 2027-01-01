package io.github.bulixengine.api.ui;

import static io.github.bulixengine.api.signal.Signals.computed;
import static io.github.bulixengine.api.signal.Signals.effect;
import static io.github.bulixengine.api.signal.Signals.signal;
import static io.github.bulixengine.api.ui.UI.*;
import static org.junit.jupiter.api.Assertions.*;

import io.github.bulixengine.api.signal.Effect;
import io.github.bulixengine.api.signal.Signal;
import io.github.bulixengine.api.signal.WritableSignal;
import io.github.bulixengine.test_support.Inputs;
import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.DOMRect;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.form.HTMLInputElement;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * HTML を一切使わず、Java UI（{@link UI}・{@link io.github.bulixengine.api.signal.Signals Signals}）だけで 1 から Web サイト（ヘッダ・タブ遷移・状態・検索リスト・テーマ切替・タイマー・
 * 描画）を組み、公開の View で操作して確かめる。UI は {@code api.dom} と {@code api.signal} だけに依存し、要素は DOM の標準の口で探す（計画書 BX-364）。
 */
class NoHtmlSiteTest {

    @Test
    void buildsAndInteractsWithFullSiteWithoutAnyHtml(@TempDir Path dir) throws Exception {
        try (View surface = BulixEngine.empty().size(960, 640).clearColor(0xFFFFFFFF).build()) {
            var doc = surface.window().getDocument();
            Element body = doc.getBody();
            assertEquals(0, body.getChildElementCount(), "初期状態の body は空であること");

            var activeTab = signal("home");
            var count = signal(0);
            var items = signal(List.of("Pickaxe", "Lantern", "Compass"));
            var query = signal("");
            var darkMode = signal(true);

            var filteredItems = computed(items, query, (list, q) -> {
                String needle = q.trim().toLowerCase();
                return needle.isEmpty() ? list : list.stream().filter(it -> it.toLowerCase().contains(needle)).toList();
            });
            var footerText = computed(() -> "tab=" + activeTab.get() + " | count=" + count.get() + " | items=" + items.get().size()
                    + " | theme=" + (darkMode.get() ? "dark" : "light"), activeTab, count, items, darkMode);

            // body 全体のスタイルも HTML なしで Java から（効果は描いた Mount の外なので自分で閉じる）
            Effect bodyTheme = effect(darkMode, dark -> body.setAttribute("style", "margin: 0; font-family: sans-serif; background: "
                    + (dark ? "#0f172a" : "#f8fafc") + "; color: " + (dark ? "#f8fafc" : "#0f172a")));

            Mount mount = render(div(id("app"), style("display: flex; flex-direction: column; width: 960px; height: 640px"),
                    header(activeTab, items, darkMode),
                    element("main", style("flex: 1; padding: 24px; display: flex; flex-direction: column; gap: 16px"),
                            dynamic(activeTab, tab -> switch (tab) {
                                case "catalog" -> catalogPage(items, filteredItems, query);
                                case "settings" -> settingsPage(darkMode);
                                default -> homePage(count, darkMode);
                            })),
                    footer(footerText, darkMode)), body);

            // 1. 初期描画と PNG 出力・画素
            assertTrue(surface.frame(0, true), "初回フレームが描画されること");
            Path png = dir.resolve("no-html-site.png");
            surface.writePng(png);
            byte[] pngBytes = Files.readAllBytes(png);
            assertTrue(pngBytes.length > 8 && pngBytes[0] == (byte) 0x89 && pngBytes[1] == (byte) 'P');

            Element previewBox = doc.getElementById("preview-box");
            DOMRect previewRect = previewBox.getBoundingClientRect();
            assertFalse(previewRect.getWidth() <= 0 || previewRect.getHeight() <= 0, "preview-box がレイアウトされていること");
            int px = samplePixel(surface.pixels(), surface.pixelWidth(), previewRect);
            assertEquals(0x38, (px >> 16) & 0xFF, 2, "preview-box の初期色 (#38bdf8) R");
            assertEquals(0xbd, (px >> 8) & 0xFF, 2, "preview-box の初期色 (#38bdf8) G");
            assertEquals(0xf8, px & 0xFF, 2, "preview-box の初期色 (#38bdf8) B");

            // 2. Home タブ: ボタンのクリックで値が変わる
            assertEquals("Count: 0", doc.getElementById("count-text").getTextContent());
            clickElement(surface, doc.getElementById("btn-inc"), 16);
            assertEquals("Count: 1", doc.getElementById("count-text").getTextContent());
            clickElement(surface, doc.getElementById("btn-inc"), 48);
            assertEquals("Count: 2", doc.getElementById("count-text").getTextContent());

            // 3. Catalog タブ（dynamic でページを入れ替える）
            clickElement(surface, doc.getElementById("tab-catalog"), 80);
            assertNull(doc.getElementById("btn-inc"), "Home ページが外れていること");
            assertNotNull(doc.getElementById("search-input"), "Catalog ページが描かれていること");
            assertEquals(3, doc.querySelectorAll(".catalog-item").getLength());
            clickElement(surface, doc.getElementById("btn-add-item"), 112);
            assertEquals(4, doc.querySelectorAll(".catalog-item").getLength());

            // 検索欄に "lan" を打ち、絞り込みが追う
            clickElement(surface, doc.getElementById("search-input"), 144);
            assertEquals("search-input", Inputs.focusedId(surface));
            assertTrue(Inputs.type(surface, "l"));
            assertTrue(Inputs.type(surface, "a"));
            assertTrue(Inputs.type(surface, "n"));
            surface.frame(176, false);
            assertEquals(1, doc.querySelectorAll(".catalog-item").getLength());
            assertEquals("Lantern", doc.querySelector(".catalog-item-name").getTextContent());

            // 4. Settings タブでテーマをダーク → ライトへ
            clickElement(surface, doc.getElementById("tab-settings"), 208);
            clickElement(surface, doc.getElementById("btn-theme"), 240);
            String footerNow = doc.getElementById("site-footer").getTextContent();
            assertTrue(footerNow.contains("tab=settings"), footerNow);
            assertTrue(footerNow.contains("count=2"), footerNow);
            assertTrue(footerNow.contains("items=4"), footerNow);
            assertTrue(footerNow.contains("theme=light"), footerNow);

            Element mainEl = doc.querySelector("main");
            int bg = samplePixel(surface.pixels(), surface.pixelWidth(), mainEl.getBoundingClientRect());
            assertEquals(0xf8, (bg >> 16) & 0xFF, 2, "ライトテーマ背景 R");
            assertEquals(0xfa, (bg >> 8) & 0xFF, 2, "ライトテーマ背景 G");
            assertEquals(0xfc, bg & 0xFF, 2, "ライトテーマ背景 B");
            mount.close();
            bodyTheme.close();
        }
    }

    @Test
    void timersDriveSignalsThroughTheViewClock() {
        try (View view = BulixEngine.empty().size(640, 360).manualTime().build()) {
            var doc = view.window().getDocument();
            var ticks = signal(0);
            List<WritableSignal<Integer>> bars = List.of(signal(20), signal(40), signal(60));
            render(div(id("dashboard"), style("padding: 20px; display: flex; flex-direction: column; gap: 12px"),
                    h1(id("title"), "Pure Java UI"),
                    p(id("ticks"), text(ticks, t -> "Ticks: " + t)),
                    div(id("bars"), style("display: flex; flex-direction: column; gap: 8px"),
                            bars.stream().map(w -> div(className("progress-bar"),
                                    style("height: 16px; background: #22d3ee; border-radius: 6px"),
                                    style("width", computed(w, v -> v + "px")))).toList())), doc.getBody());

            view.window().setInterval(() -> {
                ticks.update(t -> t + 1);
                for (int i = 0; i < bars.size(); i++) {
                    int step = (i + 1) * 10;
                    bars.get(i).update(w -> w + step);
                }
            }, 15);

            view.frame(0, true);
            assertEquals("Ticks: 0", doc.getElementById("ticks").getTextContent());
            assertEquals(3, doc.querySelectorAll(".progress-bar").getLength());
            view.frame(20, false); // タイマーはビューの時計で動く（実時間を待たない）
            assertEquals("Ticks: 1", doc.getElementById("ticks").getTextContent());
            assertEquals("30px", ((Element) doc.querySelector(".progress-bar")).getStyle().getPropertyValue("width"));
            assertFalse(doc.getElementById("title").getBoundingClientRect().getWidth() <= 0);
        }
    }

    // ---- サイトを組む関数（HTML ゼロ） ----

    private static VNode header(WritableSignal<String> activeTab, Signal<List<String>> items, Signal<Boolean> dark) {
        return UI.header(style("display: flex; align-items: center; gap: 12px; padding: 14px 24px"),
                style("background", computed(dark, d -> d ? "#1e293b" : "#e2e8f0")),
                span(style("font-size: 18px; font-weight: bold; flex: 1"), "No-HTML Site"),
                span(id("header-count"), style("font-size: 12px; padding: 4px 10px; border-radius: 999px; background: #0284c7; color: #ffffff"),
                        text(items, list -> list.size() + " items")),
                navTab("tab-home", "Overview", "home", activeTab),
                navTab("tab-catalog", "Catalog", "catalog", activeTab),
                navTab("tab-settings", "Settings", "settings", activeTab));
    }

    private static VNode navTab(String tabId, String label, String key, WritableSignal<String> activeTab) {
        Signal<Boolean> active = computed(activeTab, t -> t.equals(key));
        return button(id(tabId), attr("type", "button"),
                style("padding: 8px 14px; border: 0; border-radius: 8px; cursor: pointer; font-weight: bold"),
                style("background", computed(active, a -> a ? "#38bdf8" : "#334155")),
                style("color", computed(active, a -> a ? "#0f172a" : "#f8fafc")),
                onClick(e -> activeTab.set(key)),
                label);
    }

    private static VNode homePage(WritableSignal<Integer> count, Signal<Boolean> dark) {
        return section(style("padding: 20px; border-radius: 14px; display: flex; flex-direction: column; gap: 14px"),
                style("background", computed(dark, d -> d ? "#1e293b" : "#ffffff")),
                h2("100% Pure Java"),
                p(id("count-text"), text(count, c -> "Count: " + c)),
                div(style("display: flex; gap: 10px"),
                        button(id("btn-inc"), attr("type", "button"), style("padding: 10px 18px; border: 0; border-radius: 8px; background: #2563eb; color: #ffffff"),
                                onClick(e -> count.update(c -> c + 1)), "Increment"),
                        button(id("btn-reset"), attr("type", "button"), style("padding: 10px 18px; border: 0; border-radius: 8px; background: #475569; color: #ffffff"),
                                onClick(e -> count.set(0)), "Reset")),
                div(id("preview-box"), style("height: 48px; border-radius: 10px"),
                        style("width", computed(count, c -> (120 + c * 20) + "px")),
                        style("background", computed(count, c -> c == 0 ? "#38bdf8" : "#f59e0b"))));
    }

    private static VNode catalogPage(WritableSignal<List<String>> items, Signal<List<String>> filtered, WritableSignal<String> query) {
        return section(style("display: flex; flex-direction: column; gap: 12px"),
                div(style("display: flex; gap: 10px; align-items: center"),
                        input(id("search-input"), attr("type", "text"), attr("placeholder", "Filter items..."),
                                style("padding: 8px 12px; border-radius: 8px; border: 1px solid #64748b; width: 260px; background: #0f172a; color: #ffffff"),
                                onInput(e -> query.set(((HTMLInputElement) e.getTarget()).getValue()))),
                        button(id("btn-add-item"), attr("type", "button"),
                                style("padding: 8px 14px; border: 0; border-radius: 8px; background: #10b981; color: #052e16; font-weight: bold"),
                                onClick(e -> items.update(prev -> {
                                    List<String> next = new ArrayList<>(prev);
                                    next.add("Item #" + (prev.size() + 1));
                                    return List.copyOf(next);
                                })),
                                "Add Item")),
                div(style("display: flex; flex-direction: column; gap: 8px"),
                        dynamic(filtered, list -> list.stream().map(name -> div(key(name), className("catalog-item"),
                                style("display: flex; justify-content: space-between; align-items: center; padding: 10px 14px; border-radius: 10px; background: #1e293b; color: #f8fafc"),
                                span(className("catalog-item-name"), name))).toList())));
    }

    private static VNode settingsPage(WritableSignal<Boolean> dark) {
        return section(style("padding: 20px; border-radius: 14px; display: flex; flex-direction: column; gap: 12px"),
                style("background", computed(dark, d -> d ? "#1e293b" : "#ffffff")),
                h2("Settings"),
                button(id("btn-theme"), attr("type", "button"),
                        style("padding: 10px 18px; border: 0; border-radius: 8px; background: #8b5cff; color: #ffffff; width: 200px"),
                        onClick(e -> dark.update(d -> !d)),
                        text(dark, d -> d ? "Switch to Light" : "Switch to Dark")));
    }

    private static VNode footer(Signal<String> footerText, Signal<Boolean> dark) {
        return UI.footer(id("site-footer"), style("padding: 12px 24px; font-size: 12px"),
                style("background", computed(dark, d -> d ? "#1e293b" : "#e2e8f0")),
                footerText);
    }

    private static void clickElement(View surface, Element target, long nowMs) {
        assertNotNull(target, "クリック対象要素が見つかりません");
        DOMRect r = target.getBoundingClientRect();
        assertFalse(r.getWidth() <= 0 || r.getHeight() <= 0, "要素のサイズが 0 です");
        Inputs.move(surface, r.getX() + r.getWidth() / 2.0, r.getY() + r.getHeight() / 2.0);
        surface.frame(nowMs, false);
        Inputs.button(surface, true);
        Inputs.button(surface, false);
        surface.frame(nowMs + 16, false);
    }

    private static int samplePixel(int[] pixels, int stride, DOMRect rect) {
        int x = Math.max(0, Math.min(stride - 1, (int) Math.round(rect.getX() + rect.getWidth() / 2)));
        int y = Math.max(0, (int) Math.round(rect.getY() + rect.getHeight() / 2));
        return pixels[y * stride + x];
    }
}
