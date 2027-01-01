package io.github.bulixengine.web.events_and_tasks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.AbortController;
import io.github.bulixengine.web.AbortSignal;
import io.github.bulixengine.web.AddEventListenerOptions;
import io.github.bulixengine.web.CustomEvent;
import io.github.bulixengine.web.CustomEventInit;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventInit;
import io.github.bulixengine.web.Window;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Window の IDL のコンストラクタ（{@code new Event}・{@code new CustomEvent}・{@code new AbortController}）とイベントの経路
 * （DOM Standard §2.9 の get the parent: 文書の親は Window。{@code load} は除く）、{@code pagehide}、型名の大文字小文字（BX-361A）。
 */
class WindowEventsTest {

    private static final String PAGE = "<html><body><div id='outer'><div id='inner'></div></div></body></html>";

    private static View view() {
        return BulixEngine.html(PAGE).size(50, 50).build();
    }

    @Test
    void createdEventPassesCaptureTargetAndBubbleUpToTheWindow() {
        try (View s = view()) {
            Window w = s.window();
            Document d = w.getDocument();
            Element outer = d.getElementById("outer");
            Element inner = d.getElementById("inner");
            List<String> log = new ArrayList<>();
            w.addEventListener("ping", e -> log.add("window-capture:" + e.getEventPhase()), true);
            w.addEventListener("ping", e -> {
                log.add("window-bubble:" + e.getEventPhase());
                assertSame(w, e.getCurrentTarget());
                assertSame(inner, e.getTarget());
            });
            outer.addEventListener("ping", e -> log.add("outer-bubble:" + e.getEventPhase()));
            inner.addEventListener("ping", e -> log.add("inner-target:" + e.getEventPhase()));
            Event ev = w.newEvent("ping", new EventInit().setBubbles(true).setCancelable(true));
            assertEquals("ping", ev.getType());
            assertTrue(ev.isBubbles());
            assertTrue(ev.isCancelable());
            assertFalse(ev.isTrusted(), "スクリプトの作ったイベントは信頼されない");
            assertTrue(inner.dispatchEvent(ev));
            assertEquals(List.of("window-capture:" + Event.CAPTURING_PHASE, "inner-target:" + Event.AT_TARGET,
                    "outer-bubble:" + Event.BUBBLING_PHASE, "window-bubble:" + Event.BUBBLING_PHASE), log);
            assertTrue(ev.composedPath().contains(w), "合成した経路の終わりは Window");
            assertSame(w, ev.composedPath().get(ev.composedPath().size() - 1));
        }
    }

    @Test
    void loadDoesNotReachTheWindowThroughTheDocument() {
        try (View s = view()) {
            Window w = s.window();
            List<String> log = new ArrayList<>();
            w.addEventListener("load", e -> log.add("window"));
            w.getDocument().addEventListener("load", e -> log.add("document"));
            w.getDocument().dispatchEvent(w.newEvent("load", new EventInit().setBubbles(true)));
            assertEquals(List.of("document"), log, "文書へ送った load は Window へ上がらない（DOM §2.9）");
            w.dispatchEvent(w.newEvent("load"));
            assertEquals(List.of("document", "window"), log, "Window へ直に送れば届く");
        }
    }

    @Test
    void stopPropagationAndPreventDefaultWorkOnCreatedEvents() {
        try (View s = view()) {
            Window w = s.window();
            Element outer = w.getDocument().getElementById("outer");
            Element inner = w.getDocument().getElementById("inner");
            List<String> log = new ArrayList<>();
            outer.addEventListener("ping", e -> log.add("outer"));
            w.addEventListener("ping", e -> log.add("window"));
            inner.addEventListener("ping", e -> {
                log.add("inner");
                e.stopPropagation();
                e.preventDefault();
            });
            Event ev = w.newEvent("ping", new EventInit().setBubbles(true).setCancelable(true));
            assertFalse(inner.dispatchEvent(ev), "preventDefault された cancelable イベントは false");
            assertEquals(List.of("inner"), log, "stopPropagation で親へも Window へも届かない");
            assertTrue(ev.isDefaultPrevented());

            Event plain = w.newEvent("ping", new EventInit().setBubbles(true));
            plain.preventDefault();
            assertFalse(plain.isDefaultPrevented(), "cancelable でなければ preventDefault は効かない");
        }
    }

    /** イベントの型名は大文字小文字を区別する（DOM §2.7 の event listener の type の一致。以前は区別しなかった）。 */
    @Test
    void listenerTypesAreCaseSensitive() {
        try (View s = view()) {
            Window w = s.window();
            Element inner = w.getDocument().getElementById("inner");
            List<String> log = new ArrayList<>();
            inner.addEventListener("Ping", e -> log.add("Ping"));
            inner.addEventListener("ping", e -> log.add("ping"));
            inner.dispatchEvent(w.newEvent("ping"));
            assertEquals(List.of("ping"), log);
            inner.dispatchEvent(w.newEvent("PING"));
            assertEquals(List.of("ping"), log, "どちらにも一致しない");
            w.addEventListener("Click", e -> log.add("window-Click"));
            inner.dispatchEvent(w.newEvent("click", new EventInit().setBubbles(true)));
            assertEquals(List.of("ping"), log, "Window の聞き手も区別する");
        }
    }

    @Test
    void customEventCarriesItsDetail() {
        try (View s = view()) {
            Window w = s.window();
            Element inner = w.getDocument().getElementById("inner");
            Object payload = List.of(1, 2, 3);
            Object[] seen = new Object[1];
            w.getDocument().addEventListener("custom", e -> seen[0] = assertInstanceOf(CustomEvent.class, e).getDetail());
            CustomEvent ev = w.newCustomEvent("custom", new CustomEventInit().setDetail(payload).setBubbles(true));
            assertSame(payload, ev.getDetail());
            inner.dispatchEvent(ev);
            assertSame(payload, seen[0], "聞き手は同じ値を読む");
            assertNull(w.newCustomEvent("custom").getDetail(), "既定の detail は null");
        }
    }

    @Test
    void abortControllerFiresAbortAndRemovesListeners() {
        try (View s = view()) {
            Window w = s.window();
            Element inner = w.getDocument().getElementById("inner");
            AbortController controller = w.newAbortController();
            AbortSignal signal = controller.getSignal();
            assertFalse(signal.isAborted());
            assertNull(signal.getReason());
            signal.throwIfAborted();
            int[] count = {0};
            List<String> aborts = new ArrayList<>();
            signal.addEventListener("abort", e -> aborts.add(e.getType() + ":" + e.isTrusted()));
            inner.addEventListener("ping", e -> count[0]++, AddEventListenerOptions.builder().signal(signal).build());
            inner.dispatchEvent(w.newEvent("ping"));
            assertEquals(1, count[0]);
            controller.abort("done");
            assertTrue(signal.isAborted());
            assertEquals("done", signal.getReason());
            assertEquals(List.of("abort:true"), aborts, "中止で signal に abort を 1 度送る");
            controller.abort("again");
            assertEquals("done", signal.getReason(), "2 度目は何もしない");
            assertEquals(1, aborts.size());
            inner.dispatchEvent(w.newEvent("ping"));
            assertEquals(1, count[0], "中止した signal のリスナーは外れる");
            inner.addEventListener("ping", e -> count[0]++, AddEventListenerOptions.builder().signal(signal).build());
            inner.dispatchEvent(w.newEvent("ping"));
            assertEquals(1, count[0], "中止済みの signal を渡した登録は足さない");
            assertThrows(RuntimeException.class, signal::throwIfAborted);
        }
    }

    @Test
    void abortWithoutAReasonUsesAnAbortErrorDomException() {
        try (View s = view()) {
            AbortController controller = s.window().newAbortController();
            controller.abort();
            DOMException reason = assertInstanceOf(DOMException.class, controller.getSignal().getReason());
            assertEquals("AbortError", reason.getName());
        }
    }

    /** 文書を替えると前の文書の Window に {@code pagehide} が 1 度届き、ビューは新しい文書の Window を返す。 */
    @Test
    void loadingAnotherDocumentFiresPagehideAndSwapsTheWindow() {
        try (View s = view()) {
            Window first = s.window();
            assertSame(first, first.getDocument().getDefaultView());
            List<String> log = new ArrayList<>();
            first.addEventListener("pagehide", e -> log.add("pagehide:" + e.isTrusted()));
            s.load("<html><body><p id='next'>next</p></body></html>");
            s.frame(0, false);
            assertEquals(List.of("pagehide:true"), log);
            Window second = s.window();
            assertFalse(second == first, "新しい文書は新しい Window");
            assertSame(second, second.getDocument().getDefaultView());
            assertTrue(second.getDocument().getElementById("next") != null);
        }
    }
}
