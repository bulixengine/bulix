package io.github.bulixengine.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.ScriptHost;
import io.github.bulixengine.host.View;
import io.github.bulixengine.host.ViewLifecycleListener;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Window;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * 文書の寿命の知らせ（PUBLIC_API_DESIGN の M6f-7G-4。公開 API だけ）: {@code View.Builder#lifecycleListener} で登録した知らせは、最初の文書から
 * 最初の {@code <script>} より前に {@code onDocumentAttached} を受け、読み直すたびに前の文書の {@code onDocumentDetached} → 次の文書の
 * {@code onDocumentAttached} → {@code onLoaded} の順に 1 度ずつ受ける。閉じるときは {@code onClosed} の後に 1 度だけ外し、閉じた後は何も来ない。
 * 呼び手方式とワーカー方式で同じ列になる。MOD のセッションがサーバーの木・入力・束縛を文書ごとに結ぶ口（以前の内部の橋 {@code HostedViews}）。
 */
class DocumentLifecycleContractTest {

    private static final String PAGE = "<html><body><script>first</script><p id='a'>one</p></body></html>";

    /** 知らせを文書の印（{@code body} の最初の子の id か、まだ無ければ「空」）で書き留める。 */
    private static final class Log implements ViewLifecycleListener {
        final List<String> events = Collections.synchronizedList(new ArrayList<>());
        final List<Document> attached = Collections.synchronizedList(new ArrayList<>());
        final List<Document> detached = Collections.synchronizedList(new ArrayList<>());

        @Override
        public void onDocumentAttached(Document document) {
            attached.add(document);
            events.add("attached:" + mark(document));
        }

        @Override
        public void onDocumentDetached(Document document) {
            detached.add(document);
            events.add("detached");
        }

        @Override public void onLoaded() { events.add("loaded"); }

        @Override public void onClosed() { events.add("closed"); }

        private static String mark(Document d) {
            var first = d.getElementById("a");
            return first == null ? "empty" : first.getTextContent();
        }
    }

    /** 動かしたスクリプトの本文を同じ列に書き留める。 */
    private static ScriptHost scripts(Log log) {
        return (Window window, ScriptHost.Script script) -> log.events.add("script:" + script.text());
    }

    @Test
    void callerMode() {
        eachDocumentIsAttachedBeforeItsFirstScriptAndDetachedOnceInOrder(false);
    }

    @Test
    void workerMode() {
        eachDocumentIsAttachedBeforeItsFirstScriptAndDetachedOnceInOrder(true);
    }

    private static void eachDocumentIsAttachedBeforeItsFirstScriptAndDetachedOnceInOrder(boolean worker) {
        Log log = new Log();
        View.Builder b = BulixEngine.html(PAGE).size(100, 60).scripts(scripts(log)).lifecycleListener(log);
        if (worker) b.workerThread();
        View v = b.build();
        try {
            v.post(w -> { }).join(); // 最初の文書を読み終えるまで
            v.load(PAGE.replace("first", "second").replace("one", "uno"));
            v.load(PAGE.replace("first", "third").replace("one", "eins"));
            v.post(w -> { }).join();
            assertEquals(List.of(
                    "attached:empty", "script:first",               // 最初の文書: スクリプトの時点では後続の要素がまだ無い
                    "detached", "attached:empty", "script:second", "loaded",
                    "detached", "attached:empty", "script:third", "loaded"), List.copyOf(log.events));
            assertEquals(3, log.attached.size());
            assertNotSame(log.attached.get(0), log.attached.get(1), "読み直すたびに新しい文書");
            for (int i = 0; i < 2; i++) assertSame(log.attached.get(i), log.detached.get(i), "外すのは結んだのと同じ文書");
        } finally {
            v.close();
        }
        List<String> tail = List.copyOf(log.events.subList(log.events.size() - 2, log.events.size()));
        assertEquals(List.of("closed", "detached"), tail, "閉じると onClosed の後に今の文書を 1 度だけ外す");
        assertEquals(3, log.detached.size(), "結んだ数と外した数が同じ（重複 0）");
        assertSame(log.attached.get(2), log.detached.get(2));
        int before = log.events.size();
        v.load(PAGE);       // 閉じた後の頼みは何もしない
        v.frame(16, true);
        v.close();          // 2 度目の close も知らせない
        assertEquals(before, log.events.size(), "閉じた後は知らせない");
    }

    @Test
    void theDocumentIsAttachedOnTheLogicSideWithItsWindowAlreadyUsable() {
        List<String> seen = new ArrayList<>();
        View v = BulixEngine.html("<html><body><p id='a'>x</p></body></html>").size(80, 40).workerThread()
                .lifecycleListener(new ViewLifecycleListener() {
                    @Override
                    public void onDocumentAttached(Document document) {
                        // 結んだ時点で文書にリスナーを付けられる（後で送るイベントが届く）
                        document.addEventListener("ping", e -> seen.add("ping:" + Thread.currentThread().getName()));
                        seen.add("attached:" + Thread.currentThread().getName());
                    }
                })
                .build();
        try {
            v.post(w -> w.getDocument().dispatchEvent(w.newEvent("ping", new io.github.bulixengine.web.EventInit()))).join();
        } finally {
            v.close();
        }
        assertEquals(2, seen.size(), seen.toString());
        String logic = seen.get(0).substring("attached:".length());
        assertEquals("ping:" + logic, seen.get(1), "結ぶ知らせはビューの論理の側で来る（DOM を触ってよい）");
    }

    @Test
    void aListenerAddedAfterBuildDoesNotSeeTheFirstDocumentButSeesLaterOnes() {
        Log log = new Log();
        try (View v = BulixEngine.html("<html><body><p id='a'>one</p></body></html>").size(80, 40).build()) {
            v.post(w -> { }).join();
            v.addLifecycleListener(log);
            v.load("<html><body><p id='a'>two</p></body></html>");
            v.post(w -> { }).join();
            v.removeLifecycleListener(log);
            v.load("<html><body><p id='a'>three</p></body></html>");
            v.post(w -> { }).join();
        }
        assertEquals(List.of("detached", "attached:two", "loaded"), List.copyOf(log.events));
        assertTrue(log.detached.get(0) != null);
    }
}
