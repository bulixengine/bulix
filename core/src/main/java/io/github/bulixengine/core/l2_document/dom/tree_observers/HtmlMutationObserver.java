package io.github.bulixengine.core.l2_document.dom.tree_observers;

import io.github.bulixengine.api.dom.DOMException;
import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.observer.MutationCallback;
import io.github.bulixengine.api.observer.MutationObserver;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.api.observer.MutationRecord;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.Microtasks;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.List;

/**
 * {@code MutationObserver} 1 つ（DOM Standard §4.3.1）。登録は節が持ち（{@link MutationRecorder}）、ここは渡していない記録と、やめるときに外す節だけを持つ。
 */
public final class HtmlMutationObserver implements MutationObserver, Microtasks.Delivery {
    private final MutationCallback callback;
    /** Window の中で作った順（知らせる順）。 */
    private final int order;
    /** 渡していない記録。 */
    private final List<MutationRecord> queue = new ArrayList<>();
    /** 登録した節（登録は節が持つ。やめるときに外す）。 */
    private final List<WeakReference<HtmlNode>> nodes = new ArrayList<>(1);
    /** {@link #nodes} がこの数になったら、もう無い節を除く。 */
    private int crowded = 16;
    /** 次の知らせまでの登録を付けた節。 */
    private final List<HtmlNode> left = new ArrayList<>(0);

    public HtmlMutationObserver(MutationCallback callback, int order) {
        if (callback == null) {
            throw new IllegalArgumentException("Callback must not be null");
        }
        this.callback = callback;
        this.order = order;
    }

    @Override public int order() { return order; }

    /** 記録 {@code record} を、次の知らせで渡す。 */
    void queue(MutationRecord record) { queue.add(record); }

    /** 外れた部分木 {@code child} へ、次の知らせまでの登録を付けた。 */
    void follows(HtmlNode child) { left.add(child); }

    @Override
    public void observe(Node target, MutationObserverInit options) {
        if (target == null) throw new IllegalArgumentException("Target node must not be null");
        if (options == null) throw new IllegalArgumentException("Init must not be null");

        if (!options.isChildList() && !options.isAttributes() && !options.isCharacterData()) {
            throw new DOMException("At least one of childList, attributes, or characterData must be true.", "TypeError");
        }
        if (options.isAttributeOldValue() && !options.isAttributes()) {
            throw new DOMException("attributeOldValue is true but attributes is false.", "TypeError");
        }
        if (options.getAttributeFilter() != null && !options.isAttributes()) {
            throw new DOMException("attributeFilter is present but attributes is false.", "TypeError");
        }
        if (options.isCharacterDataOldValue() && !options.isCharacterData()) {
            throw new DOMException("characterDataOldValue is true but characterData is false.", "TypeError");
        }

        HtmlNode node = (HtmlNode) target;
        if (node.nodeDocument() instanceof DocumentContext doc) doc.watchMutations();
        List<MutationRecorder.Registration> on = MutationRecorder.ON.get(node);
        if (on != null) for (int i = 0; i < on.size(); i++) {
            MutationRecorder.Registration known = on.get(i);
            if (known.observer() != this || known.source() != null) continue; // 同じ節の登録は、条件を替える
            on.set(i, new MutationRecorder.Registration(this, options, null));
            for (HtmlNode n : left) MutationRecorder.unregister(n, r -> r.source() == known);
            return;
        }
        MutationRecorder.register(node, new MutationRecorder.Registration(this, options, null));
        if (nodes.size() >= crowded) {
            nodes.removeIf(r -> r.get() == null);
            crowded = Math.max(16, 2 * nodes.size());
        }
        nodes.add(new WeakReference<>(node));
    }

    @Override
    public void disconnect() {
        for (WeakReference<HtmlNode> ref : nodes) {
            HtmlNode n = ref.get();
            if (n != null) MutationRecorder.unregister(n, r -> r.observer() == this);
        }
        nodes.clear();
        forgetLeft();
        queue.clear();
    }

    /** 外れた部分木に付けた登録を外す。 */
    private void forgetLeft() {
        for (HtmlNode n : left) MutationRecorder.unregister(n, r -> r.observer() == this && r.source() != null);
        left.clear();
    }

    @Override
    public List<MutationRecord> takeRecords() {
        List<MutationRecord> snapshot = new ArrayList<>(queue);
        queue.clear();
        return snapshot;
    }

    /** 知らせる（記録が無ければ、外れた部分木の登録を外すだけ）。 */
    @Override
    public void deliver(UserErrors errors) {
        forgetLeft();
        if (queue.isEmpty()) return;
        List<MutationRecord> copy = new ArrayList<>(queue);
        queue.clear();
        try {
            callback.call(copy, this);
        } catch (Exception e) {
            errors.report(io.github.bulixengine.api.ErrorReport.Source.OBSERVER, "MutationObserver", e);
        }
    }
}
