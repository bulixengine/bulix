package io.github.bulixengine.api.view_lifetime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.api.BulixEngine;
import io.github.bulixengine.api.ScriptHost;
import io.github.bulixengine.api.View;
import io.github.bulixengine.api.dom.Document;
import io.github.bulixengine.api.dom.Element;
import io.github.bulixengine.api.dom.Window;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.observer.MutationRecord;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import org.junit.jupiter.api.Test;

/**
 * 文書の {@code <script>} を動かす口 {@link ScriptHost}（計画書 §2.5 の BX-361C「文書の読み込み」）の契約を、公開 API だけで固定する。
 * スクリプトの言語は持たず、Java の {@link ScriptHost} が本文を受け取って DOM を読む（GraalJS の実行は開発用の {@code :core:wptJsSmoke}）。
 *
 * <p>期待値は HTML §13.2.6.4.8（{@code </script>} で解析を止める）・§4.12.1（古典的なスクリプトの種類・{@code defer}・{@code async}）・
 * §13.2.7（解析の終わりの {@code DOMContentLoaded} と {@code load}）。</p>
 */
class ScriptHostContractTest {

    /** 本文を「名前」とみなし、動いたときの木の様子を記録するホスト。 */
    private static final class Recorder implements ScriptHost {
        final List<String> log = new ArrayList<>();
        final Map<String, BiConsumer<Window, Script>> actions;

        Recorder(Map<String, BiConsumer<Window, Script>> actions) {
            this.actions = actions;
        }

        @Override
        public void runScript(Window window, Script script) {
            String name = script.text().strip();
            log.add(name);
            BiConsumer<Window, Script> a = actions.get(name);
            if (a != null) a.accept(window, script);
        }
    }

    private static View open(String html, ScriptHost host) {
        return BulixEngine.html(html).size(300, 200).manualTime().scripts(host)
                .resources(href -> href.equals("ext.js") ? "external" : null).build();
    }

    /** 解析は {@code </script>} で止まる: スクリプトの時点では後続の要素はまだ木に無く、前の要素と自分の要素はある。 */
    @Test
    void parsingPausesAtEachScript() {
        List<String> seen = new ArrayList<>();
        Recorder host = new Recorder(Map.of(
                "first", (w, s) -> {
                    Document d = w.getDocument();
                    seen.add("before=" + (d.getElementById("before") != null) + " after=" + (d.getElementById("after") != null)
                            + " body=" + (d.getBody() != null) + " self=" + (s.element() == d.querySelector("script")));
                },
                "second", (w, s) -> seen.add("after=" + (w.getDocument().getElementById("after") != null)
                        + " last=" + (w.getDocument().getElementById("last") != null))));
        try (View view = open("<p id=before>a</p><script>first</script><p id=after>b</p><script>second</script><p id=last>c</p>", host)) {
            assertEquals(List.of("first", "second"), host.log);
            assertEquals(List.of("before=true after=false body=true self=true", "after=true last=false"), seen);
            Document d = view.window().getDocument();
            assertNotNull(d.getElementById("last"), "解析は最後まで続く");
            assertEquals(3, d.querySelectorAll("p").getLength());
        }
    }

    /** {@code head} の中のスクリプトでは {@code body} がまだ無い。スクリプトが前の節を書き換えた結果と、後の解析が足した節が両方残る。 */
    @Test
    void aHeadScriptRunsBeforeTheBodyExistsAndItsEditsSurvive() {
        List<String> seen = new ArrayList<>();
        Recorder host = new Recorder(Map.of("head", (w, s) -> {
            seen.add("body=" + (w.getDocument().getBody() != null));
            Element title = w.getDocument().querySelector("title");
            title.setTextContent("changed");
        }));
        try (View view = open("<html><head><title>t</title><script>head</script></head><body><p id=p>x</p></body></html>", host)) {
            assertEquals(List.of("body=false"), seen);
            Document d = view.window().getDocument();
            assertEquals("changed", d.getTitle());
            assertNotNull(d.getElementById("p"));
        }
    }

    /**
     * 最初のスクリプトの後に解析器が足した節は DOM の変更として知らせる（HTML の解析器の挿入は DOM の insert）: スクリプトで観測を始めた
     * {@code MutationObserver} が後続の要素の追加を受け取る。
     */
    @Test
    void nodesInsertedByTheParserAfterAScriptAreObservable() {
        List<String> added = new ArrayList<>();
        Recorder host = new Recorder(Map.of("observe", (w, s) -> {
            var mo = w.newMutationObserver((records, observer) -> {
                for (MutationRecord r : records) {
                    for (int k = 0; k < r.getAddedNodes().getLength(); k++) {
                        if (r.getAddedNodes().item(k) instanceof Element e) added.add(e.getTagName() + "#" + e.getId());
                    }
                }
            });
            mo.observe(w.getDocument().getBody(), MutationObserverInit.builder().childList(true).build());
        }));
        try (View view = open("<body><script>observe</script><div id=a></div><span id=b></span></body>", host)) {
            view.frame(16, false);
            assertEquals(List.of("DIV#a", "SPAN#b"), added);
        }
    }

    /** {@code src} と {@code defer}/{@code async} を持つスクリプトは解析の後に書いた順に動き、全ての後に DOMContentLoaded → load。 */
    @Test
    void deferredScriptsRunAfterParsingThenTheDocumentEventsFire() {
        List<String> order = new ArrayList<>();
        Recorder host = new Recorder(Map.of(
                "inline", (w, s) -> {
                    w.getDocument().addEventListener("DOMContentLoaded", e -> order.add("DOMContentLoaded bubbles=" + e.isBubbles()));
                    w.addEventListener("DOMContentLoaded", e -> order.add("window saw DOMContentLoaded"));
                    w.addEventListener("load", e -> order.add("load trusted=" + e.isTrusted()));
                    order.add("inline");
                },
                "external", (w, s) -> order.add("external src=" + s.src() + " last=" + (w.getDocument().getElementById("last") != null))));
        try (View view = open("<script src=ext.js defer></script><script>inline</script><p id=last></p>", host)) {
            assertEquals(List.of("inline", "external src=ext.js last=true", "DOMContentLoaded bubbles=true", "window saw DOMContentLoaded",
                    "load trusted=true"), order);
        }
    }

    /**
     * 動かすのは古典的なスクリプトだけ: {@code module}・データの種類・{@code template} の中身・外来要素の中は渡さない。{@code src} を
     * 読めなければ動かさない。スクリプトの例外は報告して解析を続ける。
     */
    @Test
    void onlyClassicScriptsRunAndAFailingScriptDoesNotStopParsing() {
        Recorder host = new Recorder(Map.of("boom", (w, s) -> { throw new IllegalStateException("script failed"); }));
        String html = "<script type=module>module</script><script type='application/json'>data</script>"
                + "<script type='text/javascript'>classic</script><template><script>template</script></template>"
                + "<svg><script>svg</script></svg><script src=missing.js></script><script>boom</script><p id=end></p>";
        try (View view = open(html, host)) {
            assertEquals(List.of("classic", "boom"), host.log);
            assertNotNull(view.window().getDocument().getElementById("end"), "例外の後も解析は続く");
        }
    }

    /** 登録が無ければ {@code <script>} は動かず、文書は同じ木になる。{@code load} は登録に依らず送る。 */
    @Test
    void withoutAHostNoScriptRuns() {
        try (View view = BulixEngine.html("<p id=a></p><script>x</script><p id=b></p>").size(300, 200).manualTime().build()) {
            Document d = view.window().getDocument();
            assertNotNull(d.getElementById("b"));
            assertEquals(1, d.querySelectorAll("script").getLength());
        }
    }

    /** スクリプトごとに 1 つのタスク: 戻った後にマイクロタスクの checkpoint（後続のスクリプトはマイクロタスクの後に動く）。 */
    @Test
    void eachScriptIsATaskFollowedByAMicrotaskCheckpoint() {
        List<String> order = new ArrayList<>();
        Recorder host = new Recorder(Map.of(
                "one", (w, s) -> {
                    w.queueMicrotask(() -> order.add("microtask of one"));
                    order.add("one");
                },
                "two", (w, s) -> order.add("two")));
        try (View view = open("<script>one</script><script>two</script>", host)) {
            assertEquals(List.of("one", "microtask of one", "two"), order);
        }
    }

    /**
     * 実行系がマイクロタスクを受け取る口（{@link ScriptHost#enqueueMicrotask}）: true を返した分は実行系が動かし（エンジンは動かさない）、
     * false の分はエンジンの checkpoint で動く。{@code MutationObserver} の通知も同じ口を通る。
     */
    @Test
    void theScriptHostMayTakeMicrotasksIntoItsOwnJobQueue() {
        List<Runnable> taken = new ArrayList<>();
        List<String> order = new ArrayList<>();
        ScriptHost host = new ScriptHost() {
            @Override
            public void runScript(Window window, Script script) {
                window.queueMicrotask(() -> order.add("queued"));
                var mo = window.newMutationObserver((records, observer) -> order.add("mutation " + records.size()));
                mo.observe(window.getDocument().getBody(), MutationObserverInit.builder().attributes(true).build());
                window.getDocument().getBody().setAttribute("data-x", "1");
                order.add("script");
            }

            @Override
            public boolean enqueueMicrotask(Window window, Runnable microtask) {
                taken.add(microtask);
                return true;
            }
        };
        try (View view = open("<body><script>x</script></body>", host)) {
            assertEquals(List.of("script"), order, "受け取った分をエンジンは動かさない");
            assertEquals(2, taken.size(), "queueMicrotask と変更の通知の 2 つ");
            view.post(w -> taken.forEach(Runnable::run)).join();
            assertEquals(List.of("script", "queued", "mutation 1"), order, "実行系が入れた順に動かす");
        }
    }

    /** 文書を替えると、新しい文書の Window でスクリプトが動く（前の Window とは別）。 */
    @Test
    void reloadingRunsTheNewDocumentsScriptsInItsOwnWindow() {
        List<Window> windows = new ArrayList<>();
        ScriptHost host = (w, s) -> windows.add(w);
        try (View view = open("<script>a</script>", host)) {
            view.load("<script>b</script><p id=q></p>");
            assertEquals(2, windows.size());
            assertFalse(windows.get(0) == windows.get(1), "文書ごとに Window が違う");
            assertSame(windows.get(1), view.window());
            assertTrue(view.window().getDocument().getElementById("q") != null);
            assertNull(windows.get(0).getDocument().getElementById("q"));
        }
    }
}
