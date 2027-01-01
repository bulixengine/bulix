package io.github.bulixengine.web.events_and_tasks;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.bulixengine.host.BulixEngine;
import io.github.bulixengine.host.HostInput;
import io.github.bulixengine.host.MouseButton;
import io.github.bulixengine.host.View;
import io.github.bulixengine.web.AbortController;
import io.github.bulixengine.web.AbortSignal;
import io.github.bulixengine.web.AddEventListenerOptions;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventInit;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.EventListenerOptions;
import io.github.bulixengine.web.EventTarget;
import io.github.bulixengine.web.Window;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * イベント（{@code Event}・{@code EventTarget}）の契約（ENGINE_REARCHITECTURE_PLAN BX-135）。公開 API だけを使い、利用者が自分で書く
 * {@code Event}・{@code AbortSignal} の実装と、面への入力から来るイベントの両方で、WHATWG DOM §2.7〜2.9 の約束を確かめる。
 */
class EventContractTest {

    private static final String PAGE = "<html><body style=\"margin:0\"><div id=\"outer\"><div id=\"mid\">"
            + "<button id=\"btn\" style=\"display:block;width:80px;height:30px\">x</button></div></div></body></html>";

    private static View surface() {
        return BulixEngine.html(PAGE).size(120, 60).build();
    }

    /** 利用者が書くイベント（公開の interface だけで作る）。 */
    static final class UserEvent implements Event {
        final String type;
        final boolean bubbles, cancelable;
        boolean prevented;

        UserEvent(String type, boolean bubbles, boolean cancelable) {
            this.type = type;
            this.bubbles = bubbles;
            this.cancelable = cancelable;
        }

        @Override public String getType() { return type; }
        @Override public EventTarget getTarget() { return null; }
        @Override public EventTarget getCurrentTarget() { return null; }
        @Override public List<EventTarget> composedPath() { return List.of(); }
        @Override public short getEventPhase() { return NONE; }
        @Override public void stopPropagation() { }
        @Override public void stopImmediatePropagation() { }
        @Override public boolean isBubbles() { return bubbles; }
        @Override public boolean isCancelable() { return cancelable; }
        @Override public void preventDefault() { if (cancelable) prevented = true; }
        @Override public boolean isDefaultPrevented() { return prevented; }
        @Override public boolean isComposed() { return false; }
        @Override public boolean isTrusted() { return false; }
        @Override public double getTimeStamp() { return 0; }
    }

    /** 利用者が書く中止の信号（AbortController の役も兼ねる）。 */
    static final class UserSignal implements AbortSignal {
        private final List<EventListener> listeners = new ArrayList<>();
        private Object reason;

        void abort(Object why) {
            reason = why;
            for (EventListener l : List.copyOf(listeners)) l.handleEvent(new UserEvent("abort", false, false));
        }

        @Override public boolean isAborted() { return reason != null; }
        @Override public Object getReason() { return reason; }
        @Override public void throwIfAborted() { if (reason != null) throw new IllegalStateException(String.valueOf(reason)); }
        @Override
        public void addEventListener(String type, EventListener listener, AddEventListenerOptions options) {
            if ("abort".equals(type)) listeners.add(listener);
        }

        @Override public void removeEventListener(String type, EventListener listener, EventListenerOptions options) { listeners.remove(listener); }

        @Override
        public boolean dispatchEvent(Event event) {
            for (EventListener l : List.copyOf(listeners)) l.handleEvent(event);
            return true;
        }
    }

    // ---- 選択肢の値 ----

    @Test
    void listenerOptionsHaveTheDictionaryDefaults() {
        assertFalse(EventListenerOptions.of(false).isCapture());
        assertTrue(new EventListenerOptions(true).isCapture());
        AddEventListenerOptions d = AddEventListenerOptions.builder().build();
        assertFalse(d.isCapture());
        assertFalse(d.isPassive());
        assertFalse(d.isOnce());
        assertNull(d.getSignal());
        AddEventListenerOptions o = AddEventListenerOptions.of(true, true);
        assertTrue(o.isCapture());
        assertTrue(o.isOnce());
        assertFalse(o.isPassive());
        UserSignal s = new UserSignal();
        AddEventListenerOptions b = AddEventListenerOptions.builder().capture(true).passive(true).once(true).signal(s).build();
        assertTrue(b.isCapture() && b.isPassive() && b.isOnce());
        assertSame(s, b.getSignal());
        assertTrue(b instanceof EventListenerOptions, "removeEventListener に同じ値を渡せる");
    }

    // ---- 登録と解除（§2.7 add/remove an event listener） ----

    @Test
    void theSameListenerIsRegisteredOncePerCaptureFlag() {
        try (View s = surface()) {
            Element btn = s.window().getDocument().getElementById("btn");
            List<String> log = new ArrayList<>();
            EventListener l = ev -> log.add("hit");
            btn.addEventListener("ping", l);
            btn.addEventListener("ping", l); // 重複は無視
            btn.addEventListener("ping", l, true); // capture が違えば別の登録
            btn.dispatchEvent(new UserEvent("ping", false, false));
            assertEquals(2, log.size(), "(type, listener, capture) ごとに 1 回");

            log.clear();
            btn.removeEventListener("ping", l, true);
            btn.dispatchEvent(new UserEvent("ping", false, false));
            assertEquals(1, log.size(), "capture の登録だけが外れる");

            log.clear();
            btn.removeEventListener("ping", l);
            btn.dispatchEvent(new UserEvent("ping", false, false));
            assertEquals(0, log.size());
        }
    }

    @Test
    void onceListenersRunOnlyOnce() {
        try (View s = surface()) {
            Element btn = s.window().getDocument().getElementById("btn");
            List<String> log = new ArrayList<>();
            btn.addEventListener("ping", ev -> log.add("once"), AddEventListenerOptions.of(false, true));
            btn.dispatchEvent(new UserEvent("ping", false, false));
            btn.dispatchEvent(new UserEvent("ping", false, false));
            assertEquals(List.of("once"), log);
        }
    }

    @Test
    void abortSignalRemovesTheListenerAndAnAbortedSignalAddsNothing() {
        try (View s = surface()) {
            Element btn = s.window().getDocument().getElementById("btn");
            List<String> log = new ArrayList<>();
            UserSignal signal = new UserSignal();
            btn.addEventListener("ping", ev -> log.add("live"), AddEventListenerOptions.builder().signal(signal).build());
            btn.dispatchEvent(new UserEvent("ping", false, false));
            signal.abort("stop");
            btn.dispatchEvent(new UserEvent("ping", false, false));
            assertEquals(List.of("live"), log, "中止した後は呼ばれない");

            UserSignal dead = new UserSignal();
            dead.abort("already");
            btn.addEventListener("ping", ev -> log.add("dead"), AddEventListenerOptions.builder().signal(dead).build());
            btn.dispatchEvent(new UserEvent("ping", false, false));
            assertEquals(List.of("live"), log, "中止済みの信号つきの登録は足されない");
        }
    }

    // ---- 配送（§2.9 dispatch） ----

    @Test
    void userEventsTravelCaptureTargetThenBubble() {
        try (View s = surface()) {
            Element outer = s.window().getDocument().getElementById("outer"), btn = s.window().getDocument().getElementById("btn");
            List<String> log = new ArrayList<>();
            outer.addEventListener("ping", ev -> log.add("outer-bubble"));
            outer.addEventListener("ping", ev -> log.add("outer-capture"), true);
            btn.addEventListener("ping", ev -> log.add("target"));
            assertTrue(btn.dispatchEvent(new UserEvent("ping", true, false)));
            assertEquals(List.of("outer-capture", "target", "outer-bubble"), log);

            log.clear();
            btn.dispatchEvent(new UserEvent("ping", false, false));
            assertEquals(List.of("outer-capture", "target"), log, "bubbles=false は泡立たない（capture は走る）");
        }
    }

    @Test
    void dispatchReturnsFalseOnlyWhenACancelableEventIsPrevented() {
        try (View s = surface()) {
            Element btn = s.window().getDocument().getElementById("btn");
            btn.addEventListener("ping", Event::preventDefault);
            assertFalse(btn.dispatchEvent(new UserEvent("ping", true, true)), "取り消せるイベントを取り消した");
            assertTrue(btn.dispatchEvent(new UserEvent("ping", true, false)), "取り消せないイベントの preventDefault は効かない");
        }
    }

    /**
     * エンジンのイベント（{@code Window#newEvent}）の配送を列で比べる（BX-361B）: Window → 文書 → … → 対象の捕捉、対象、対象 → … → Window の
     * 泡立ち。{@code once} は 1 回、{@link AbortController} の中止と {@code removeEventListener} は配送の途中でも後のリスナーを止める
     * （DOM §2.7 の removed の印）。
     */
    @Test
    void engineEventsTravelTheWholePathAndListenersRemovedMidDispatchDoNotRun() {
        try (View s = surface()) {
            Window w = s.window();
            Document doc = w.getDocument();
            Element outer = doc.getElementById("outer"), btn = doc.getElementById("btn");
            List<String> log = new ArrayList<>();
            AbortController controller = w.newAbortController();
            EventListener removedByEarlier = ev -> log.add("removed-by-earlier");
            w.addEventListener("ping", ev -> log.add("window-capture:" + ev.getEventPhase()), true);
            doc.addEventListener("ping", ev -> log.add("document-capture"), true);
            outer.addEventListener("ping", ev -> log.add("outer-capture"), true);
            btn.addEventListener("ping", ev -> log.add("target-once:" + ev.getEventPhase()), AddEventListenerOptions.of(false, true));
            btn.addEventListener("ping", ev -> {
                log.add("target-aborts");
                controller.abort();
                btn.removeEventListener("ping", removedByEarlier);
            });
            btn.addEventListener("ping", ev -> log.add("aborted-mid-dispatch"), AddEventListenerOptions.builder().signal(controller.getSignal()).build());
            btn.addEventListener("ping", removedByEarlier);
            outer.addEventListener("ping", ev -> log.add("outer-bubble:" + ev.getEventPhase()));
            doc.addEventListener("ping", ev -> log.add("document-bubble"));
            w.addEventListener("ping", ev -> log.add("window-bubble:" + (ev.getCurrentTarget() == w) + ":" + (ev.getTarget() == btn)));

            Event first = w.newEvent("ping", new EventInit().setBubbles(true));
            assertTrue(btn.dispatchEvent(first));
            assertEquals(List.of("window-capture:" + Event.CAPTURING_PHASE, "document-capture", "outer-capture",
                    "target-once:" + Event.AT_TARGET, "target-aborts", "outer-bubble:" + Event.BUBBLING_PHASE, "document-bubble",
                    "window-bubble:true:true"), log);
            assertEquals(Event.NONE, first.getEventPhase(), "配送の後は段階 0");
            assertNull(first.getCurrentTarget(), "配送の後は現在の対象なし");

            log.clear();
            btn.dispatchEvent(w.newEvent("ping", new EventInit()));
            assertEquals(List.of("window-capture:" + Event.CAPTURING_PHASE, "document-capture", "outer-capture", "target-aborts"), log,
                    "once は 1 回目で外れ、泡立たないイベントは祖先の泡立ちのリスナーを呼ばない");
        }
    }

    /** 捕捉の途中の {@code stopPropagation} は対象と泡立ちを止め、取り消せるイベントの {@code preventDefault} は {@code dispatchEvent} が false。 */
    @Test
    void stopPropagationDuringCaptureAndPreventDefaultAreObservableFromTheResult() {
        try (View s = surface()) {
            Window w = s.window();
            Document doc = w.getDocument();
            Element btn = doc.getElementById("btn");
            List<String> log = new ArrayList<>();
            EventListener stopper = ev -> { log.add("doc-capture"); ev.preventDefault(); ev.stopPropagation(); };
            doc.addEventListener("ping", stopper, true);
            btn.addEventListener("ping", ev -> log.add("target"));
            w.addEventListener("ping", ev -> log.add("window-bubble"));
            Event e = w.newEvent("ping", new EventInit().setBubbles(true).setCancelable(true));
            assertFalse(btn.dispatchEvent(e), "取り消した");
            assertTrue(e.isDefaultPrevented());
            assertEquals(List.of("doc-capture"), log);

            log.clear();
            doc.removeEventListener("ping", stopper, true);
            assertTrue(btn.dispatchEvent(w.newEvent("ping", new EventInit().setBubbles(true).setCancelable(true))));
            assertEquals(List.of("target", "window-bubble"), log, "同じイベントの種類でも、次の配送は止めない（印はイベントごと）");
        }
    }

    /** 面への入力から来るイベントは、エンジンが段階・現在の対象・経路を持ち、伝播を止められる。 */
    @Test
    void inputEventsExposePhaseCurrentTargetPathAndStopPropagation() {
        try (View s = surface()) {
            Element outer = s.window().getDocument().getElementById("outer"), mid = s.window().getDocument().getElementById("mid"), btn = s.window().getDocument().getElementById("btn");
            List<String> log = new ArrayList<>();
            outer.addEventListener("click", ev -> {
                log.add("capture:" + ev.getEventPhase() + ":" + (ev.getCurrentTarget() == outer) + ":" + (ev.getTarget() == btn));
                List<EventTarget> path = ev.composedPath();
                log.add("path:" + (path.get(0) == btn) + ":" + path.contains(mid) + ":" + path.contains(outer));
            }, true);
            btn.addEventListener("click", ev -> log.add("target:" + ev.getEventPhase() + ":" + ev.isBubbles()));
            btn.addEventListener("click", Event::stopPropagation);
            btn.addEventListener("click", ev -> log.add("same-node-still-runs"));
            mid.addEventListener("click", ev -> log.add("mid-bubble"));
            s.frame(0, true);
            s.input().dispatch(HostInput.pointerMove(10, 10));
            s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            s.frame(16, false);
            assertEquals(List.of("capture:" + Event.CAPTURING_PHASE + ":true:true", "path:true:true:true",
                    "target:" + Event.AT_TARGET + ":true", "same-node-still-runs"), log,
                    "stopPropagation は同じ節の残りのリスナーを止めず、祖先へ泡立たない");
        }
    }

    @Test
    void stopImmediatePropagationSkipsTheRemainingListenersOnTheSameNode() {
        try (View s = surface()) {
            Element btn = s.window().getDocument().getElementById("btn");
            List<String> log = new ArrayList<>();
            btn.addEventListener("click", ev -> { log.add("first"); ev.stopImmediatePropagation(); });
            btn.addEventListener("click", ev -> log.add("second"));
            s.frame(0, true);
            s.input().dispatch(HostInput.pointerMove(10, 10));
            s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            s.frame(16, false);
            assertEquals(List.of("first"), log);
        }
    }

    @Test
    void preventDefaultInsideAPassiveListenerIsIgnored() {
        try (View s = surface()) {
            Element btn = s.window().getDocument().getElementById("btn");
            List<Boolean> seen = new ArrayList<>();
            btn.addEventListener("click", Event::preventDefault, AddEventListenerOptions.builder().passive(true).build());
            btn.addEventListener("click", ev -> seen.add(ev.isDefaultPrevented()));
            s.frame(0, true);
            s.input().dispatch(HostInput.pointerMove(10, 10));
            s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, true));
            s.input().dispatch(HostInput.pointerButton(MouseButton.LEFT, false));
            s.frame(16, false);
            assertEquals(List.of(false), seen);
        }
    }
}
