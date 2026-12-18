package com.nishiyu.enderframelib.core.dom.node;

import com.nishiyu.enderframelib.api.event.AbortSignal;
import com.nishiyu.enderframelib.api.event.AddEventListenerOptions;
import com.nishiyu.enderframelib.api.event.Event;
import com.nishiyu.enderframelib.api.event.EventListener;
import com.nishiyu.enderframelib.api.event.EventListenerOptions;
import com.nishiyu.enderframelib.core.dom.node.EventDispatcher.EventListenerEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 節の EventTarget の実装（リスナーの登録と配送の入口）。{@link HtmlNode} から分けた（M5-1）。 */
final class NodeEvents {
    private NodeEvents() {}

    static void add(HtmlNode n, String type, EventListener listener, AddEventListenerOptions options) {
        if (type == null || type.isEmpty() || listener == null) return;
        boolean capture = options != null && options.isCapture();
        boolean once = options != null && options.isOnce();
        boolean passive = options != null && options.isPassive();
        AbortSignal signal = options != null ? options.getSignal() : null;
        if (signal != null && signal.isAborted()) return;

        // 同一 (type, listener, capture) の重複登録を防止 (§2.7)
        List<EventListenerEntry> listeners = NodeRare.eventListeners(n, true);
        for (EventListenerEntry existing : listeners) {
            if (existing.type().equalsIgnoreCase(type)
                    && Objects.equals(existing.listener(), listener)
                    && existing.capture() == capture) {
                return;
            }
        }
        listeners.add(new EventListenerEntry(type, listener, capture, once, passive, signal));
        if (signal != null) {
            signal.addEventListener("abort", ev -> n.removeEventListener(type, listener, options));
        }
    }

    /**
     * 節 {@code target} か祖先が種類 {@code type} の受け手を持つか（捕捉の受け手は泡立たない事象も受けるので、泡立つかに依らず祖先まで見る）。
     * 受け手は {@link EventDispatcher} が呼ぶ 3 つ全て: 登録したリスナー・インラインの {@code on<type>} 属性・転送の宣言（{@code data-forward}。
     * 中身を読まずに、宣言があれば受け手とみなす）。受け手が無ければ配送は見えない（既定動作の無い事象だけに使う）。費用は深さに比例し、確保しない。
     */
    static boolean listened(HtmlNode target, String type) {
        // 値の部品は宣言が無くても input・change を転送する（EventForwardDeclaration の暗黙の宣言）ので、その 2 つは常に受け手があるとみなす
        if ("input".equalsIgnoreCase(type) || "change".equalsIgnoreCase(type)) return true;
        for (HtmlNode n = target; n != null; n = n.parent()) {
            List<EventListenerEntry> listeners = NodeRare.eventListeners(n, false);
            if (listeners != null) {
                for (EventListenerEntry e : listeners) if (e.type().equalsIgnoreCase(type)) return true;
            }
            Map<String, String> attrs = n.attrs;
            if (attrs == null || attrs.isEmpty()) continue;
            // 属性の表が既定の形でなければ（試験の差し替えなど）、中身を見ずに受け手があるとみなす
            if (!(attrs instanceof AttributeMap am) || attributeReceives(am, type)) return true;
        }
        return false;
    }

    private static boolean attributeReceives(AttributeMap attrs, String type) {
        for (int i = 0, c = attrs.size(); i < c; i++) {
            String name = attrs.nameAt(i);
            if (name.equals(EventForwardDeclaration.ATTRIBUTE)) return true;
            if (name.length() == type.length() + 2 && name.regionMatches(true, 0, "on", 0, 2)
                    && name.regionMatches(true, 2, type, 0, type.length())) {
                String v = attrs.valueAt(i);
                if (v != null && !v.isEmpty()) return true;
            }
        }
        return false;
    }

    static void remove(HtmlNode n, String type, EventListener listener, EventListenerOptions options) {
        if (type == null || type.isEmpty() || listener == null) return;
        boolean capture = options != null && options.isCapture();
        List<EventListenerEntry> listeners = NodeRare.eventListeners(n, false);
        if (listeners == null) return;
        listeners.removeIf(entry -> entry.type().equalsIgnoreCase(type)
                && Objects.equals(entry.listener(), listener)
                && entry.capture() == capture);
    }

    static List<EventListenerEntry> snapshot(HtmlNode n) {
        List<EventListenerEntry> listeners = NodeRare.eventListeners(n, false);
        return listeners == null || listeners.isEmpty() ? List.of() : new ArrayList<>(listeners);
    }

    /**
     * 既定動作を {@code defaultActions} に差し替えて配送する。{@code on*} 属性のアクション名と
     * {@link EventForwardDeclaration} の宣言は、文書の {@link HtmlDocument.InlineActionSink} へ渡る。ただし渡るのは
     * 伝播がすべて終わってからで、どこかのリスナーが {@code preventDefault} していれば渡らない
     * （クライアントのリスナーが先に走り、取り消されなければ文書の外へ出す）。
     */
    static boolean dispatch(HtmlNode n, HtmlDocument document, Event event,
                            EventDispatcher.DefaultActionHandler defaultActions) {
        HtmlDocument.InlineActionSink sink = document != null ? document.inlineActionSink() : null;
        if (sink == null) return EventDispatcher.dispatchEvent(n, event, null, defaultActions);

        DeferredRunnables deferredOutbound = new DeferredRunnables();
        return EventDispatcher.dispatchEvent(n, event,
                (node, action) -> deferredOutbound.add(() -> sink.run(node, event, action)),
                (node, declaration) -> deferredOutbound.add(() -> sink.forward(node, event, declaration)),
                ev -> {
                    deferredOutbound.runAll();
                    if (defaultActions != null) defaultActions.executeDefaultAction(ev);
                });
    }

    private static final class DeferredRunnables {
        private List<Runnable> items;

        void add(Runnable action) {
            if (items == null) items = new ArrayList<>(2);
            items.add(action);
        }

        void runAll() {
            if (items == null) return;
            for (int i = 0, n = items.size(); i < n; i++) items.get(i).run();
        }
    }
}
