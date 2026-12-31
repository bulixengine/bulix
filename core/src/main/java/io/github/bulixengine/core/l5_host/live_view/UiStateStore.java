package io.github.bulixengine.core.l5_host.live_view;

import io.github.bulixengine.core.l2_document.dom.BoundValues;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * リアクティブ状態（値・リスト・ウォッチャー・サプライヤ）の保持と管理を行うストア。作ったときにビューへ結び、変わった名前をビューへ渡す。DOM へ写すのは
 * ビュー（{@link EngineView#applyState}）。閉じた後（{@link #close}）は、値を読めるだけで、ほかの口は何もしない（BX-382）。
 */
public class UiStateStore {

    private final String sessionId;
    private final Supplier<EngineView> viewSupplier;
    private final Map<String, String> values = new ConcurrentHashMap<>();
    /** 開いている間だけ持つ物（閉じたら null）。 */
    private volatile Open open = new Open(values);
    /** DOM へ写す仕事を、ビューの論理のスレッドで動かす口（既定は呼び手のスレッド）。 */
    private final java.util.function.Consumer<Runnable> onLogic;

    /** 値の供給元と購読者。{@code id} は 1 回の {@link #bind}・{@link #watch} の印で、やめる口は印だけを持つ（閉じた後に受け手を残さない）。 */
    private record Bound(Object id, Supplier<?> supplier) {}

    private record Watcher(Object id, Consumer<String> listener) {}

    /** 開いている間だけ持つ物。閉じるときに丸ごと手放すので、閉じるのと競って足した購読も残らない。 */
    private static final class Open {
        final Map<String, List<Map<String, String>>> lists = new ConcurrentHashMap<>();
        /** ビューに結ぶ、今の値の読み口。 */
        final BoundValues bound;
        final Map<String, Bound> boundSuppliers = new ConcurrentHashMap<>();
        final Map<String, List<Watcher>> watchers = new ConcurrentHashMap<>();
        final Set<String> dirtyKeys = ConcurrentHashMap.newKeySet();
        /** 値を変えたスレッドが立て、DOM へ写すビューの論理のスレッドが下ろす（BX-274B）。{@code whole} は、変わった名前だけでなく全てを写し直す。 */
        volatile boolean dirty, whole;
        final Set<String> loggedCallbackFailures = ConcurrentHashMap.newKeySet();

        Open(Map<String, String> values) {
            bound = new BoundValues(values, lists);
        }

        void changed(String key) {
            dirty = true;
            dirtyKeys.add(key);
        }
    }

    /** @param viewSupplier このストアが書き換える文書を持つビューを引く口（ビューが無ければ null を返す）。 */
    public UiStateStore(String sessionId, Supplier<EngineView> viewSupplier) {
        this(sessionId, viewSupplier, Runnable::run);
    }

    /**
     * @param onLogic DOM へ写す仕事（{@link #applyToDom}）をビューの論理のスレッドで動かす口（BX-274B。値はどのスレッドから変えてもよく、
     *                サプライヤは {@link #syncToDom} を呼んだスレッドで読む）
     */
    public UiStateStore(String sessionId, Supplier<EngineView> viewSupplier, java.util.function.Consumer<Runnable> onLogic) {
        this.sessionId = sessionId;
        this.viewSupplier = viewSupplier;
        this.onLogic = java.util.Objects.requireNonNull(onLogic, "onLogic");
        forceSync(); // ビューへ結ぶ
    }

    /** 閉じる: リスト・供給元・購読者を手放す。最後の値は読める（ダイアログを閉じた後に入力の結果を読む）。 */
    public void close() {
        open = null;
    }

    public UiStateStore set(String key, Object value) {
        Open o = open;
        if (o != null) put(o, key, value, true);
        return this;
    }

    /** 束縛と購読の例外を、種類と鍵の組ごとに最初の 1 度だけ報告する（サプライヤは写すたびに呼ぶので）。 */
    private void reportOnce(Open o, String kind, String key, Throwable t) {
        if (o.loggedCallbackFailures.add(kind + ":" + key)) {
            EngineView view = viewSupplier.get();
            (view != null ? view.errors() : io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors.LOG)
                    .report(io.github.bulixengine.host.ErrorReport.Source.STATE, key, t);
        }
    }

    private void put(Open o, String key, Object value, boolean notifyWatchers) {
        String strVal = value != null ? String.valueOf(value) : "";
        String prev = values.put(key, strVal);
        if (!Objects.equals(prev, strVal)) {
            o.changed(key);
            if (notifyWatchers) {
                List<Watcher> list = o.watchers.get(key);
                if (list != null) {
                    for (Watcher w : list) {
                        try { w.listener().accept(strVal); } catch (Exception e) { reportOnce(o, "watcher", key, e); }
                    }
                }
            }
            scheduleApply(o);
        }
    }

    /** 値を供給元から引く。戻り値を動かすと引くのをやめる（もう別の供給元と入れ替わっていれば何もしない）。 */
    public Runnable bind(String key, Supplier<?> supplier) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(supplier, "supplier");
        Open o = open;
        if (o == null) return () -> { };
        Object id = new Object();
        o.boundSuppliers.put(key, new Bound(id, supplier));
        try {
            put(o, key, supplier.get(), false);
        } catch (Exception e) { reportOnce(o, "bind supplier", key, e); }
        return () -> stopBinding(key, id);
    }

    private void stopBinding(String key, Object id) {
        Open o = open;
        if (o != null) o.boundSuppliers.computeIfPresent(key, (k, b) -> b.id() == id ? null : b);
    }

    /** 値の変化を購読する。戻り値を動かすとこの 1 回分だけを外す（同じ受け手を 2 度購読していても、もう片方は残る）。 */
    public Runnable watch(String key, Consumer<String> listener) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(listener, "listener");
        Open o = open;
        if (o == null) return () -> { };
        Object id = new Object();
        o.watchers.computeIfAbsent(key, k -> new CopyOnWriteArrayList<>()).add(new Watcher(id, listener));
        return () -> stopWatching(key, id);
    }

    private void stopWatching(String key, Object id) {
        Open o = open;
        if (o != null) o.watchers.computeIfPresent(key, (k, l) -> {
            l.removeIf(w -> w.id() == id);
            return l.isEmpty() ? null : l;
        });
    }

    public String get(String key) { return values.getOrDefault(key, ""); }

    public UiStateStore setList(String key, List<Map<String, String>> items) {
        Open o = open;
        if (o == null) return this;
        List<Map<String, String>> copy = copyListItems(items);
        List<Map<String, String>> prev = o.lists.put(key, copy);
        if (!Objects.equals(prev, copy)) {
            o.changed(key);
            scheduleApply(o);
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

    /** 値が変わっていなくても、文書の束縛の全てへ写し直させる（スクリプトや利用者が書き換えた所・翻訳も）。 */
    public void forceSync() {
        Open o = open;
        if (o == null) return;
        o.whole = o.dirty = true;
        scheduleApply(o);
    }

    private void pollBoundSuppliers(Open o) {
        for (Map.Entry<String, Bound> entry : o.boundSuppliers.entrySet()) {
            try {
                Object val = entry.getValue().supplier().get();
                String strVal = val != null ? String.valueOf(val) : "";
                String prev = values.put(entry.getKey(), strVal);
                if (!Objects.equals(prev, strVal)) o.changed(entry.getKey());
            } catch (Exception e) { reportOnce(o, "bind supplier", entry.getKey(), e); }
        }
    }

    /** サプライヤを呼び手のスレッドで読み、変わった値があれば DOM へ写す仕事をビューの論理のスレッドへ渡す。 */
    public void syncToDom() {
        Open o = open;
        if (o == null) return;
        pollBoundSuppliers(o);
        scheduleApply(o);
    }

    /**
     * フレームの始めに論理のスレッドで呼ぶ: 供給元を引き直し、変わった値をこのフレームのうちに DOM へ写す（BX-374。前は文書を読み込んだとき
     * しか引かず、{@code ViewState#bind} の値が変わっても画面に出なかった）。
     */
    public void refresh() {
        Open o = open;
        if (o == null || o.boundSuppliers.isEmpty()) return;
        pollBoundSuppliers(o);
        applyToDom();
    }

    /** 変わった値があれば DOM へ写す仕事をビューの論理のスレッドへ渡す（サプライヤは読まない）。 */
    private void scheduleApply(Open o) {
        if (o.dirty) onLogic.accept(this::applyToDom);
    }

    /** 変わった値を DOM へ写す（ビューの論理のスレッド。サプライヤは読まない）。 */
    public void applyToDom() {
        Open o = open;
        EngineView view = viewSupplier.get();
        if (o == null || !o.dirty || view == null) return;
        o.dirty = false; // 下ろしてから取り出す（取り出す間に変えた値は次に写す）
        Set<String> changed = new HashSet<>();
        for (Iterator<String> it = o.dirtyKeys.iterator(); it.hasNext(); it.remove()) changed.add(it.next());
        boolean whole = o.whole;
        if (whole) o.whole = false;
        view.applyState(o.bound, whole ? null : changed);
    }
}
