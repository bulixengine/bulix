package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.AbortSignal;
import io.github.bulixengine.web.AddEventListenerOptions;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.EventListenerOptions;
import io.github.bulixengine.core.dom.node.EventDispatcher.EventListenerEntry;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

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
            if (existing.matches(type, listener, capture)) return;
        }
        listeners.add(new EventListenerEntry(type, listener, capture, once, passive, signal));
        if (signal != null) {
            signal.addEventListener("abort", ev -> n.removeEventListener(type, listener, options));
        }
    }

    /**
     * 節 {@code target} か祖先が種類 {@code type} の受け手を持つか（捕捉の受け手は泡立たない事象も受けるので、泡立つかに依らず祖先まで見る）。
     * 受け手は {@link EventDispatcher} が呼ぶ 2 つ: 登録したリスナーとインラインの {@code on<type>} 属性。受け手が無ければ配送は見えない（既定動作の無い事象だけに使う）。費用は深さに比例し、確保しない。
     */
    static boolean listened(HtmlNode target, String type) {
        for (HtmlNode n = target; n != null; n = n.parent()) {
            List<EventListenerEntry> listeners = NodeRare.eventListeners(n, false);
            if (listeners != null) {
                for (EventListenerEntry e : listeners) if (e.type().equals(type)) return true;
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
        listeners.removeIf(entry -> entry.removeIfMatches(type, listener, capture));
    }

    static List<EventListenerEntry> snapshot(HtmlNode n) {
        List<EventListenerEntry> listeners = NodeRare.eventListeners(n, false);
        return listeners == null || listeners.isEmpty() ? List.of() : new ArrayList<>(listeners);
    }

    /**
     * 既定動作を {@code defaultActions} に差し替えて配送する。{@code on*} 属性のアクション名は、文書の
     * 持ち主（{@link DocumentOwner#runInlineAction}）へ渡る。ただし渡るのは
     * 伝播がすべて終わってからで、どこかのリスナーが {@code preventDefault} していれば渡らない
     * （クライアントのリスナーが先に走り、取り消されなければ文書の外へ出す）。
     */
    static boolean dispatch(HtmlNode n, HtmlDocument document, Event event,
                            EventDispatcher.DefaultActionHandler defaultActions) {
        DocumentOwner owner = document != null ? document.owner() : DocumentOwner.NONE;
        if (owner == DocumentOwner.NONE) return EventDispatcher.dispatchEvent(n, event, null, defaultActions);

        DeferredRunnables deferredOutbound = new DeferredRunnables();
        return EventDispatcher.dispatchEvent(n, event,
                (node, action) -> deferredOutbound.add(() -> owner.runInlineAction(node, event, action)),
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
