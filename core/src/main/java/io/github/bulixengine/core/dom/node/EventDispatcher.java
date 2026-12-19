package io.github.bulixengine.core.dom.node;

import io.github.bulixengine.web.EventTarget;
import io.github.bulixengine.web.AbortSignal;
import io.github.bulixengine.web.Event;
import io.github.bulixengine.web.EventListener;
import io.github.bulixengine.web.EventListenerOptions;
import io.github.bulixengine.core.dom.node.EventForwardDeclaration;
import io.github.bulixengine.core.dom.node.HtmlNode;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;

/**
 * WHATWG DOM Standard §2.9 に準拠したイベントディスパッチャ。
 *
 * 伝播順序:
 * 1. キャプチャフェーズ (CAPTURING_PHASE): root -> target の親
 * 2. ターゲットフェーズ (AT_TARGET): target (capture リスナーおよび bubble リスナーを登録順に実行)
 * 3. バブリングフェーズ (BUBBLING_PHASE): target の親 -> root (bubbles == true の場合)
 * 4. 既定動作 (Default Action): !defaultPrevented の場合に実行
 */
public class EventDispatcher {

    /**
     * イベントを対象ノードにディスパッチする。
     */
    public static boolean dispatchEvent(
            HtmlNode target,
            Event event,
            BiConsumer<HtmlNode, String> inlineCallback,
            DefaultActionHandler defaultHandler
    ) {
        return dispatchEvent(target, event, inlineCallback, null, defaultHandler);
    }

    /**
     * @param forwardCallback 伝播経路の節が持つ {@link EventForwardDeclaration} のうち、このイベントの種別に
     *                        合うものを、{@code on*} 属性と同じ位置（各節のリスナーの後）で受け取る。{@code null} で無効
     */
    public static boolean dispatchEvent(
            HtmlNode target,
            Event event,
            BiConsumer<HtmlNode, String> inlineCallback,
            BiConsumer<HtmlNode, EventForwardDeclaration> forwardCallback,
            DefaultActionHandler defaultHandler
    ) {
        if (target == null || event == null) return false;
        return dispatch(target, event, inlineCallback, forwardCallback, defaultHandler);
    }

    /** 節でない的（{@link DomWindow}・{@link DomAbortSignal}）へ配る。経路は的だけで、既定動作は無い。 */
    public static boolean dispatchTo(ListenerTarget target, Event event) {
        if (target == null || event == null) return false;
        return dispatch(target, event, null, null, null);
    }

    private static boolean dispatch(
            ListenerTarget target,
            Event event,
            @Nullable BiConsumer<HtmlNode, String> inlineCallback,
            @Nullable BiConsumer<HtmlNode, EventForwardDeclaration> forwardCallback,
            @Nullable DefaultActionHandler defaultHandler
    ) {
        CoreEvent coreEvent = event instanceof CoreEvent ce ? ce : null;
        if (coreEvent != null) {
            coreEvent.setTarget(target);
            if (target instanceof HtmlNode node) {
                Object owner = node instanceof HtmlDocument d ? d : node.getOwnerDocument();
                if (owner instanceof HtmlDocument doc) coreEvent.stampIfUnset(doc.interactionState().nowMs());
            } else if (target instanceof DomWindow w) {
                coreEvent.stampIfUnset(w.document().interactionState().nowMs());
            }
        }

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

        if (coreEvent != null) {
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

            invokeListeners(node, event, true);
            if (isStopped(event)) break;
        }

        // 2. ターゲットフェーズ (target)
        if (!isStopped(event)) {
            setPhase(event, Event.AT_TARGET);
            setCurrentTarget(event, target);

            invokeListenersAtTarget(target, event);

            // インライン on* 属性の実行
            if (target instanceof HtmlNode t && !isImmediateStopped(event) && inlineCallback != null && t.attrs != null && !t.attrs.isEmpty()) {
                attrName = "on" + eventType.toLowerCase(Locale.ROOT);
                String action = t.attrs.get(attrName);
                if (action != null && !action.isEmpty()) {
                    inlineCallback.accept(t, action);
                }
            }
            if (target instanceof HtmlNode t && !isImmediateStopped(event)) {
                forwardDeclared(t, eventType, forwardCallback);
            }
        }

        // 3. バブリングフェーズ (target の親から root まで = composedPath の 1 から末尾まで正順)
        if (event.isBubbles() && !isStopped(event)) {
            setPhase(event, Event.BUBBLING_PHASE);
            for (int i = 1; i < pathSize; i++) {
                ListenerTarget at = composedPath.get(i);
                setCurrentTarget(event, at);

                invokeListeners(at, event, false);

                if (at instanceof HtmlNode node) {
                    // インライン on* 属性の実行
                    if (!isImmediateStopped(event) && inlineCallback != null && node.attrs != null && !node.attrs.isEmpty()) {
                        if (attrName == null) attrName = "on" + eventType.toLowerCase(Locale.ROOT);
                        String action = node.attrs.get(attrName);
                        if (action != null && !action.isEmpty()) {
                            inlineCallback.accept(node, action);
                        }
                    }
                    if (!isImmediateStopped(event)) {
                        forwardDeclared(node, eventType, forwardCallback);
                    }
                }

                if (isStopped(event)) break;
            }
        }

        // 伝播終了
        setPhase(event, Event.NONE);
        setCurrentTarget(event, null);

        // 4. 既定動作 (Default Action) の実行
        if (!event.isDefaultPrevented() && defaultHandler != null) {
            defaultHandler.executeDefaultAction(event);
        }

        return !event.isDefaultPrevented();
    }

    private static void forwardDeclared(
            HtmlNode node,
            String eventType,
            BiConsumer<HtmlNode, EventForwardDeclaration> forwardCallback
    ) {
        if (forwardCallback == null) return;
        List<EventForwardDeclaration> decls = EventForwardDeclaration.declaredOn(node, eventType);
        for (int i = 0, n = decls.size(); i < n; i++) {
            forwardCallback.accept(node, decls.get(i));
        }
    }

    public static boolean dispatchEvent(HtmlNode target, Event event) {
        return dispatchEvent(target, event, null, null);
    }

    private static void invokeListeners(ListenerTarget node, Event event, boolean capturePhase) {
        List<EventListenerEntry> listeners = node.getEventListenersSnapshot();
        Microtasks microtasks = null; // 最初に呼ぶリスナーの前に 1 度だけ引く（節ごとに祖先を辿る）
        boolean looked = false;
        for (int i = 0, n = listeners.size(); i < n; i++) {
            if (isImmediateStopped(event)) break;
            EventListenerEntry entry = listeners.get(i);
            if (!entry.type().equals(event.getType())) continue; // 種類は大文字小文字を区別する（DOM Standard §2.10）
            if (entry.capture() != capturePhase) continue;

            if (!looked) {
                microtasks = microtasksOf(node);
                looked = true;
            }
            dispatchToListener(node, entry, event, microtasks);
        }
    }

    private static void invokeListenersAtTarget(ListenerTarget target, Event event) {
        List<EventListenerEntry> listeners = target.getEventListenersSnapshot();
        Microtasks microtasks = null;
        boolean looked = false;
        for (int i = 0, n = listeners.size(); i < n; i++) {
            if (isImmediateStopped(event)) break;
            EventListenerEntry entry = listeners.get(i);
            if (!entry.type().equals(event.getType())) continue; // 種類は大文字小文字を区別する（DOM Standard §2.10）

            if (!looked) {
                microtasks = microtasksOf(target);
                looked = true;
            }
            dispatchToListener(target, entry, event, microtasks);
        }
    }

    /**
     * @param microtasks 相手の Window のマイクロタスクの列（外側に利用者のコードが無ければ、リスナーの終わりに checkpoint。HTML §8.1.4.4。
     *                   M6f-3B）。文書に属さない相手は null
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
            // イベントリスナー内の例外はログ記録または伝播
            e.printStackTrace();
        } finally {
            if (ce != null && entry.passive()) {
                ce.setInPassiveListener(false);
            }
            if (microtasks != null) microtasks.exit();
        }
    }

    /** リスナーを持つ相手の Window のマイクロタスクの列。文書に属さない相手（利用者が作った信号など）は null。 */
    private static @Nullable Microtasks microtasksOf(ListenerTarget target) {
        if (target instanceof DomWindow w) return w.microtasks();
        if (target instanceof HtmlNode n && DocumentLink.find(n) instanceof HtmlDocument doc) return doc.window().microtasks();
        return null;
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
     * イベントの既定動作（Default Action）を実行するハンドラ。
     */
    @FunctionalInterface
    public interface DefaultActionHandler {
        void executeDefaultAction(Event event);
    }

    /**
     * 登録されたイベントリスナーのエントリ。表から外すと {@link #removed} が立ち（DOM §2.7 remove an event listener）、配送の途中で取った
     * 写しに残っていても呼ばない（DOM §2.9 inner invoke の 2.1。M6f-3B）。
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
