package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.web.EventTarget;
import io.github.bulixengine.web.AbortSignal;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.EventListenerOptions;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * WHATWG DOM Standard §2.9 に準拠したイベントディスパッチャ。
 *
 * 伝播順序:
 * 1. キャプチャフェーズ (CAPTURING_PHASE): root -> target の親
 * 2. ターゲットフェーズ (AT_TARGET): target (capture のリスナーを登録順に、続けてほかのリスナーを登録順に実行)
 * 3. バブリングフェーズ (BUBBLING_PHASE): target の親 -> root (bubbles == true の場合)
 *
 * <p>行うのは伝播だけ。{@code on*} 属性の動作と既定の動作は {@link EventScope} が行う（BX-391）。</p>
 */
public class EventDispatcher {

    /**
     * {@code event} を {@code target} から伝える（節なら祖先と Window へ、{@link DomWindow}・{@link DomAbortSignal} ならそれだけへ）。{@code inline} なら、通った
     * {@code on*} 属性の動作を集めて返す（無ければ null で、何も作らない）。節へ送れるのは {@link EventScope} だけ。
     */
    static EventScope.@Nullable InlineActions propagate(ListenerTarget target, Event event, boolean inline) {
        // 配る文書は始めに 1 度だけ決める（受け手が的を別の文書へ移しても、マイクロタスクと例外の報告は、始めた文書のもの。BX-391）
        HtmlDocument document = target instanceof DomWindow w ? w.document() : target instanceof HtmlNode node ? DocumentLink.find(node) : null;
        if (!(event instanceof CoreEvent coreEvent)) return walk(target, event, inline, document);
        coreEvent.begin(target);
        try {
            if (document != null) coreEvent.stampIfUnset(document.interactionState().nowMs());
            return walk(target, event, inline, document);
        } finally {
            coreEvent.finish();
        }
    }

    private static EventScope.@Nullable InlineActions walk(ListenerTarget target, Event event, boolean inline, @Nullable HtmlDocument document) {
        EventScope.InlineActions actions = null;
        // ターゲットからルートまでのパス（[target, parent, ..., root, window]。composedPath と伝播の両方で共有）。文書の後は
        // Window（HTML §8.1.8.1 の「親を得る」。load は Window へ伝えない）。節でない的は自分だけ。
        List<ListenerTarget> composedPath = new ArrayList<>(8);
        if (target instanceof HtmlNode start) {
            HtmlNode cur = start;
            HtmlNode last = start;
            while (cur != null) {
                composedPath.add(cur);
                last = cur;
                cur = cur.parent;
            }
            if (last instanceof HtmlDocument doc && !"load".equals(event.getType())) {
                DomWindow window = doc.windowIfCreated();
                if (window != null) composedPath.add(window);
            }
        } else {
            composedPath.add(target);
        }

        if (event instanceof CoreEvent coreEvent) {
            @SuppressWarnings("unchecked")
            List<EventTarget> targets = (List<EventTarget>) (List<?>) composedPath;
            coreEvent.setComposedPathOwned(targets);
        }

        String eventType = event.getType();
        String attrName = null;
        int pathSize = composedPath.size();

        // 1. キャプチャフェーズ (root から target の親まで = composedPath の末尾から 1 まで逆順)
        setPhase(event, Event.CAPTURING_PHASE);
        for (int i = pathSize - 1; i >= 1; i--) {
            ListenerTarget node = composedPath.get(i);
            setCurrentTarget(event, node);

            invokeListeners(node, event, true, document);
            if (isStopped(event)) break;
        }

        // 2. ターゲットフェーズ (target)
        if (!isStopped(event)) {
            setPhase(event, Event.AT_TARGET);
            setCurrentTarget(event, target);

            // 的でも capture のリスナーが先（DOM §2.9 の 12・13 は経路の全体を capture で、続けて bubble で呼ぶ。以前は登録順に混ぜていた）
            invokeListeners(target, event, true, document);
            boolean goesOn = !isStopped(event); // capture のリスナーが止めたら、的のほかのリスナーと on* 属性へも進まない
            if (goesOn) invokeListeners(target, event, false, document);

            // インライン on* 属性の実行
            if (goesOn && target instanceof HtmlNode t && !isImmediateStopped(event) && inline && t.attrs != null && !t.attrs.isEmpty()) {
                attrName = "on".concat(eventType.toLowerCase(Locale.ROOT));
                String action = t.attrs.get(attrName);
                if (action != null && !action.isEmpty()) {
                    actions = EventScope.InlineActions.add(null, t, action);
                }
            }
        }

        // 3. バブリングフェーズ (target の親から root まで = composedPath の 1 から末尾まで正順)
        if (event.isBubbles() && !isStopped(event)) {
            setPhase(event, Event.BUBBLING_PHASE);
            for (int i = 1; i < pathSize; i++) {
                ListenerTarget at = composedPath.get(i);
                setCurrentTarget(event, at);

                invokeListeners(at, event, false, document);

                if (at instanceof HtmlNode node) {
                    // インライン on* 属性の実行
                    if (!isImmediateStopped(event) && inline && node.attrs != null && !node.attrs.isEmpty()) {
                        if (attrName == null) attrName = "on".concat(eventType.toLowerCase(Locale.ROOT));
                        String action = node.attrs.get(attrName);
                        if (action != null && !action.isEmpty()) {
                            actions = EventScope.InlineActions.add(actions, node, action);
                        }
                    }
                }

                if (isStopped(event)) break;
            }
        }
        return actions;
    }

    private static void invokeListeners(ListenerTarget node, Event event, boolean capturePhase, @Nullable HtmlDocument document) {
        List<EventListenerEntry> listeners = node.getEventListenersSnapshot();
        for (int i = 0, n = listeners.size(); i < n; i++) {
            if (isImmediateStopped(event)) break;
            EventListenerEntry entry = listeners.get(i);
            if (!entry.type().equals(event.getType())) continue; // 種類は大文字小文字を区別する（DOM Standard §2.10）
            if (entry.capture() != capturePhase) continue;

            dispatchToListener(node, entry, event, document != null ? document.window().microtasks() : null);
        }
    }

    /**
     * @param microtasks 配る文書の Window のマイクロタスクの列（外側に利用者のコードが無ければ、リスナーの終わりに checkpoint。HTML §8.1.4.4。
     *                   BX-361B）。文書に属さない相手（利用者が作った信号など）は null
     */
    private static void dispatchToListener(ListenerTarget node, EventListenerEntry entry, Event event, @Nullable Microtasks microtasks) {
        if (entry.removed()) return; // 配送の途中で外した（先のリスナーの removeEventListener・信号の中止・once）
        if (entry.once()) {
            node.removeEventListener(entry.type(), entry.listener(), EventListenerOptions.of(entry.capture()));
        }

        CoreEvent ce = event instanceof CoreEvent c ? c : null;
        if (ce != null && entry.passive()) {
            ce.setInPassiveListener(true);
        }

        if (microtasks != null) microtasks.enter();
        try {
            entry.listener().handleEvent(event);
        } catch (Exception e) {
            (microtasks != null ? microtasks.errors() : UserErrors.LOG).report(io.github.bulixengine.host.ErrorReport.Source.EVENT_LISTENER, event.getType(), e);
        } finally {
            if (ce != null && entry.passive()) {
                ce.setInPassiveListener(false);
            }
            if (microtasks != null) microtasks.exit();
        }
    }

    private static void setPhase(Event event, short phase) {
        if (event instanceof CoreEvent ce) {
            ce.setEventPhase(phase);
        }
    }

    private static void setCurrentTarget(Event event, EventTarget currentTarget) {
        if (event instanceof CoreEvent ce) {
            ce.setCurrentTarget(currentTarget);
        }
    }

    private static boolean isStopped(Event event) {
        if (event instanceof CoreEvent ce) {
            return ce.isPropagationStopped();
        }
        return false;
    }

    private static boolean isImmediateStopped(Event event) {
        if (event instanceof CoreEvent ce) {
            return ce.isImmediatePropagationStopped();
        }
        return false;
    }

    /**
     * 登録されたイベントリスナーのエントリ。表から外すと {@link #removed} が立ち（DOM §2.7 remove an event listener）、配送の途中で取った
     * 写しに残っていても呼ばない（DOM §2.9 inner invoke の 2.1。BX-361B）。
     */
    public static final class EventListenerEntry {
        private final String type;
        private final EventListener listener;
        private final boolean capture;
        private final boolean once;
        private final boolean passive;
        private final @Nullable AbortSignal signal;
        /** 表から外した（論理の側だけが読み書きする）。 */
        private boolean removed;

        public EventListenerEntry(String type, EventListener listener, boolean capture, boolean once, boolean passive,
                                  @Nullable AbortSignal signal) {
            this.type = type;
            this.listener = listener;
            this.capture = capture;
            this.once = once;
            this.passive = passive;
            this.signal = signal;
        }

        public String type() { return type; }

        public EventListener listener() { return listener; }

        public boolean capture() { return capture; }

        public boolean once() { return once; }

        public boolean passive() { return passive; }

        public @Nullable AbortSignal signal() { return signal; }

        /** 表から外したか。 */
        public boolean removed() { return removed; }

        /** {@code type}・{@code listener}・{@code capture} が同じ登録か（DOM §2.7 の同じリスナーの判定）。 */
        boolean matches(String type, EventListener listener, boolean capture) {
            return this.type.equals(type) && Objects.equals(this.listener, listener) && this.capture == capture;
        }

        /** 表から外す印を立てる（{@code removeIf} の述語の中から呼ぶ。外したら true）。 */
        boolean removeIfMatches(String type, EventListener listener, boolean capture) {
            if (!matches(type, listener, capture)) return false;
            removed = true;
            return true;
        }
    }
}
