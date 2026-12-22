package io.github.bulixengine.common.view;

import io.github.bulixengine.core.dom.Bindings;
import io.github.bulixengine.core.dom.ReactiveDomBinder;
import io.github.bulixengine.core.dom.TemplateDeps;
import io.github.bulixengine.core.dom.node.HtmlNode;


import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * リアクティブ状態（値・リスト・ウォッチャー・サプライヤ）の保持と管理を行うストア。
 * <p>STRUCTURE_PLAN S6 に準拠し、DOM へのバインディング反映・条件解釈は
 * {@link Bindings} に委譲する。</p>
 */
public class UiStateStore {

    private static final String DEP_ALWAYS = TemplateDeps.ALWAYS;

    private final String sessionId;
    private final Supplier<EngineView> viewSupplier;
    private final Map<String, String> values = new ConcurrentHashMap<>();
    private final Map<String, List<Map<String, String>>> lists = new ConcurrentHashMap<>();

    private final Map<String, Supplier<?>> boundSuppliers = new ConcurrentHashMap<>();
    private final Map<String, List<Consumer<String>>> watchers = new ConcurrentHashMap<>();

    private final Set<String> dirtyKeys = ConcurrentHashMap.newKeySet();
    /** 値を変えたスレッドが立て、DOM へ写すビューの論理のスレッドが下ろす（M3f-9b）。 */
    private volatile boolean dirty = false;
    /** DOM へ写す仕事を、ビューの論理のスレッドで動かす口（既定は呼び手のスレッド）。 */
    private final java.util.function.Consumer<Runnable> onLogic;

    private final ReactiveDomBinder binder = new ReactiveDomBinder();
    private final Set<String> loggedCallbackFailures = ConcurrentHashMap.newKeySet();

    /** @param viewSupplier このストアが書き換える文書を持つビューを引く口（ビューが無ければ null を返す）。 */
    public UiStateStore(String sessionId, Supplier<EngineView> viewSupplier) {
        this(sessionId, viewSupplier, Runnable::run);
    }

    /**
     * @param onLogic DOM へ写す仕事（{@link #applyToDom}）をビューの論理のスレッドで動かす口（M3f-9b。値はどのスレッドから変えてもよく、
     *                サプライヤは {@link #syncToDom} を呼んだスレッドで読む）
     */
    public UiStateStore(String sessionId, Supplier<EngineView> viewSupplier, java.util.function.Consumer<Runnable> onLogic) {
        this.sessionId = sessionId;
        this.viewSupplier = viewSupplier;
        this.onLogic = java.util.Objects.requireNonNull(onLogic, "onLogic");
        this.dirty = true;
        this.dirtyKeys.add(DEP_ALWAYS);
    }

    public UiStateStore set(String key, Object value) {
        return setInternal(key, value, true);
    }

    /** 束縛と購読の例外を、種類と鍵の組ごとに最初の 1 度だけ報告する（サプライヤは写すたびに呼ぶので）。 */
    private void reportOnce(String kind, String key, Throwable t) {
        if (loggedCallbackFailures.add(kind + ":" + key)) {
            EngineView view = viewSupplier.get();
            (view != null ? view.errors() : io.github.bulixengine.core.dom.node.UserErrors.LOG)
                    .report(io.github.bulixengine.host.ErrorReport.Source.STATE, key, t);
        }
    }

    private UiStateStore setInternal(String key, Object value, boolean notifyWatchers) {
        String strVal = value != null ? String.valueOf(value) : "";
        String prev = values.put(key, strVal);
        if (!Objects.equals(prev, strVal)) {
            dirty = true;
            dirtyKeys.add(key);
            if (notifyWatchers) {
                List<Consumer<String>> list = watchers.get(key);
                if (list != null) {
                    for (Consumer<String> listener : list) {
                        try { listener.accept(strVal); } catch (Exception e) { reportOnce("watcher", key, e); }
                    }
                }
            }
            scheduleApply();
        }
        return this;
    }

    /** 値を供給元から引く。戻り値を動かすと引くのをやめる（もう別の供給元と入れ替わっていれば何もしない）。 */
    public Runnable bind(String key, Supplier<?> supplier) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(supplier, "supplier");
        Supplier<?> mine = supplier::get;
        boundSuppliers.put(key, mine);
        try {
            setInternal(key, supplier.get(), false);
        } catch (Exception e) { reportOnce("bind supplier", key, e); }
        return () -> boundSuppliers.computeIfPresent(key, (k, s) -> s == mine ? null : s);
    }

    /** 値の変化を購読する。戻り値を動かすとこの 1 回分だけを外す（同じ受け手を 2 度購読していても、もう片方は残る）。 */
    public Runnable watch(String key, Consumer<String> listener) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(listener, "listener");
        Consumer<String> mine = listener::accept;
        watchers.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>()).add(mine);
        return () -> watchers.computeIfPresent(key, (k, l) -> {
            l.remove(mine);
            return l.isEmpty() ? null : l;
        });
    }

    public String get(String key) { return values.getOrDefault(key, ""); }

    public UiStateStore setList(String key, List<Map<String, String>> items) {
        List<Map<String, String>> copy = copyListItems(items);
        List<Map<String, String>> prev = lists.put(key, copy);
        if (!Objects.equals(prev, copy)) {
            dirty = true;
            dirtyKeys.add(key);
            scheduleApply();
        }
        return this;
    }

    private static List<Map<String, String>> copyListItems(List<Map<String, String>> items) {
        if (items == null || items.isEmpty()) return new ArrayList<>();
        List<Map<String, String>> copy = new ArrayList<>(items.size());
        for (Map<String, String> item : items) {
            copy.add(new HashMap<>(item));
        }
        return copy;
    }

    public void forceSync() {
        dirty = true;
        dirtyKeys.add(DEP_ALWAYS);
        scheduleApply(); // binder を空にするのも写す側（論理のスレッド）
    }

    private void pollBoundSuppliers() {
        for (Map.Entry<String, Supplier<?>> entry : boundSuppliers.entrySet()) {
            try {
                Object val = entry.getValue().get();
                String strVal = val != null ? String.valueOf(val) : "";
                String prev = values.put(entry.getKey(), strVal);
                if (!Objects.equals(prev, strVal)) {
                    dirty = true;
                    dirtyKeys.add(entry.getKey());
                }
            } catch (Exception e) { reportOnce("bind supplier", entry.getKey(), e); }
        }
    }

    /** 文書を作り直したとき用。値が変わっていなくても、次の {@link #syncToDom()} で全体を当て直させる。 */
    public void markAllDirty() {
        dirty = true;
        dirtyKeys.add(DEP_ALWAYS);
    }

    /** サプライヤを呼び手のスレッドで読み、変わった値があれば DOM へ写す仕事をビューの論理のスレッドへ渡す。 */
    public void syncToDom() {
        pollBoundSuppliers();
        scheduleApply();
    }

    /**
     * フレームの始めに論理のスレッドで呼ぶ: 供給元を引き直し、変わった値をこのフレームのうちに DOM へ写す（M6f-10。前は文書を読み込んだとき
     * しか引かず、{@code ViewState#bind} の値が変わっても画面に出なかった）。
     */
    public void refresh() {
        if (boundSuppliers.isEmpty()) return;
        pollBoundSuppliers();
        applyToDom();
    }

    /** 変わった値があれば DOM へ写す仕事をビューの論理のスレッドへ渡す（サプライヤは読まない）。 */
    private void scheduleApply() {
        if (dirty) onLogic.accept(this::applyToDom);
    }

    /** 変わった値を DOM へ写す（ビューの論理のスレッド。サプライヤは読まない）。 */
    public void applyToDom() {
        if (!dirty) return;
        EngineView session = viewSupplier.get();
        HtmlNode root = session != null ? session.rootNode() : null;
        if (root == null) return;

        dirty = false; // 下ろしてから取り出す（取り出す間に変えた値は次に写す）
        Set<String> changedKeys = new java.util.HashSet<>();
        for (java.util.Iterator<String> it = dirtyKeys.iterator(); it.hasNext(); ) {
            changedKeys.add(it.next());
            it.remove();
        }

        boolean changed = binder.sync(root, values, lists, changedKeys);
        // 書き換えた要素はキャッシュ済みの算出スタイルを捨てさせる（台帳に書かないと古いスタイルが使い回される）
        for (HtmlNode node : binder.drainChangedNodes()) {
            session.interactionState().invalidateNode(node);
        }
        boolean layoutTreeChanged = binder.drainLayoutTreeChanged();
        if (changed) {
            // 見た目（style / class）だけの書き換えは、箱の木を作り直さず再スタイルから必要な段だけ走らせる。
            // ドラッグで left / top を束ねている場合は位置の決め直しだけで済む
            if (layoutTreeChanged) {
                session.requestRender();
            } else {
                session.requestRestyle();
            }
        }
    }
}
