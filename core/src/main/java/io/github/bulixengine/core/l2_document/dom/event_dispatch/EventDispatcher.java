package io.github.bulixengine.core.l2_document.dom.event_dispatch;

import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.web.EventTarget;
import io.github.bulixengine.web.AbortSignal;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.EventListenerOptions;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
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
 * <p>行うのは伝播だけ。{@code on*} 属性の動作と既定の動作は {@code EventScope} が行う（BX-391）。</p>
 */
public class EventDispatcher {

    /** 通った節の {@code on*} 属性の動作 1 つ。 */
    public record InlineAction(ListenerTarget target, String action) { }

    /**
     * {@code event} を {@code target} から、親を持つ的なら（{@link ListenerTarget#eventParent}）その先へも伝える。{@code inline} なら、通った {@code on*} 属性の
     * 動作を集めて返す（無ければ空で、何も作らない）。節へ送れるのは {@code EventScope} だけ。
     *
     * @param host イベントの始まった文書（始めに 1 度だけ決める。受け手が的を別の文書へ移しても、マイクロタスクと例外の報告は、始めた文書のもの。
     *             BX-391）。どの文書のものでもなければ null
     */
    public static List<InlineAction> propagate(ListenerTarget target, Event event, boolean inline, @Nullable EventHost host) {
        if (!(event instanceof CoreEvent coreEvent)) return walk(target, event, inline, host);
        coreEvent.begin(target);
        try {
            if (host != null) coreEvent.stampIfUnset(host.nowMs());
            return walk(target, event, inline, host);
        } finally {
            coreEvent.finish();
        }
    }

    private static List<InlineAction> walk(ListenerTarget target, Event event, boolean inline, @Nullable EventHost host) {
        // ターゲットからルートまでのパス（[target, parent, ..., root, window]。composedPath と伝播の両方で共有）
        List<ListenerTarget> composedPath = new ArrayList<>(8);
        for (ListenerTarget at = target; at != null; at = at.eventParent(event)) composedPath.add(at);
        if (event instanceof CoreEvent coreEvent) {
            @SuppressWarnings("unchecked")
            List<EventTarget> targets = (List<EventTarget>) (List<?>) composedPath;
            coreEvent.setComposedPathOwned(targets);
        }

        String attribute = inline ? "on".concat(event.getType().toLowerCase(Locale.ROOT)) : null;
        List<InlineAction> actions = List.of();
        int pathSize = composedPath.size();

        // 1. キャプチャフェーズ (root から target の親まで = composedPath の末尾から 1 まで逆順)
        setPhase(event, Event.CAPTURING_PHASE);
        for (int i = pathSize - 1; i >= 1; i--) {
            ListenerTarget node = composedPath.get(i);
            setCurrentTarget(event, node);
            invokeListeners(node, event, true, host);
            if (isStopped(event)) break;
        }

        // 2. ターゲットフェーズ (target)
        if (!isStopped(event)) {
            setPhase(event, Event.AT_TARGET);
            setCurrentTarget(event, target);
            // 的でも capture のリスナーが先（DOM §2.9 の 12・13 は経路の全体を capture で、続けて bubble で呼ぶ。以前は登録順に混ぜていた）
            invokeListeners(target, event, true, host);
            if (!isStopped(event)) { // capture のリスナーが止めたら、的のほかのリスナーと on* 属性へも進まない
                invokeListeners(target, event, false, host);
                if (!isImmediateStopped(event)) actions = withInline(actions, target, attribute);
            }
        }

        // 3. バブリングフェーズ (target の親から root まで = composedPath の 1 から末尾まで正順)
        if (event.isBubbles() && !isStopped(event)) {
            setPhase(event, Event.BUBBLING_PHASE);
            for (int i = 1; i < pathSize; i++) {
                ListenerTarget at = composedPath.get(i);
                setCurrentTarget(event, at);
                invokeListeners(at, event, false, host);
                if (!isImmediateStopped(event)) actions = withInline(actions, at, attribute);
                if (isStopped(event)) break;
            }
        }
        return actions;
    }

    /** {@code at} の {@code on*} 属性 {@code attribute} の動作を足した並び（無ければ {@code actions} のまま）。 */
    private static List<InlineAction> withInline(List<InlineAction> actions, ListenerTarget at, @Nullable String attribute) {
        String action = attribute == null ? null : at.inlineAction(attribute);
        if (action == null || action.isEmpty()) return actions;
        List<InlineAction> all = actions.isEmpty() ? new ArrayList<>(2) : actions;
        all.add(new InlineAction(at, action));
        return all;
    }

    private static void invokeListeners(ListenerTarget node, Event event, boolean capturePhase, @Nullable EventHost host) {
        List<EventListenerEntry> listeners = node.getEventListenersSnapshot();
        for (int i = 0, n = listeners.size(); i < n; i++) {
            if (isImmediateStopped(event)) break;
            EventListenerEntry entry = listeners.get(i);
            if (!entry.type().equals(event.getType())) continue; // 種類は大文字小文字を区別する（DOM Standard §2.10）
            if (entry.capture() != capturePhase) continue;

            dispatchToListener(node, entry, event, host != null ? host.microtasks() : null);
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
