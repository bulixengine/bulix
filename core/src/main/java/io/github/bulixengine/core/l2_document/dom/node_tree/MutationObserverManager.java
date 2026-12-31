package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.dom_types.UserErrors;
import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.MutationCallback;
import io.github.bulixengine.web.MutationObserver;
import io.github.bulixengine.web.MutationObserverInit;
import io.github.bulixengine.web.MutationRecord;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.NodeList;
import org.jetbrains.annotations.Nullable;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * MutationObserver の登録と記録（DOM Standard §4.3）。
 *
 * <p>登録（registered observer）は対象の節が持ち（{@link NodeRare#mutationObservers}）、記録は対象の節から根までの登録へ配る。文書の側に観測者の列は無い。
 * 観測者は、登録した節を弱く指す（やめるときに外すため）ので、観測をやめずに捨てた要素は残らない（BX-386）。{@code subtree} の登録の下から外れた部分木には、
 * 次の知らせまでの登録（transient registered observer）を付ける: 外した後に中で起きた変化も、同じ知らせで届く。</p>
 *
 * <p>通知は文書の Window のマイクロタスク（{@link Microtasks}。BX-361B）: 記録が入ると通知のマイクロタスクを 1 つ入れ（DOM §4.3.2
 * queue a mutation observer microtask）、利用者のコールバックの終わりかフレームの初めの checkpoint で渡す。知らせの中の変更は、同じ checkpoint の
 * 次のマイクロタスクで渡す。</p>
 */
public final class MutationObserverManager {
    private MutationObserverManager() { }

    /** 節に付いた登録。{@code source} があれば、その登録の下から外れた部分木に、次の知らせまで付けるもの。 */
    record Registration(HtmlMutationObserver observer, MutationObserverInit options, @Nullable Registration source) {
        /** 種類 {@code type} の（属性なら {@code attribute} の）変化を記録するか。{@code self} は変わった節がこの登録の節か。 */
        boolean wants(String type, @Nullable String attribute, boolean self) {
            if (!self && !options.isSubtree()) return false;
            return switch (type) {
                case "childList" -> options.isChildList();
                case "attributes" -> options.isAttributes() && (options.getAttributeFilter() == null || options.getAttributeFilter().contains(attribute));
                default -> options.isCharacterData();
            };
        }

        /** 前の値も記録するか。 */
        boolean wantsOld(String type) {
            return type.equals("attributes") ? options.isAttributeOldValue() : type.equals("characterData") && options.isCharacterDataOldValue();
        }
    }

    /** {@code node} の文書。観測者の付いたことの無い文書か、文書が無ければ null（記録を作らない）。 */
    @Nullable
    private static HtmlDocument observed(Node node) {
        HtmlDocument doc = node instanceof HtmlNode n ? n instanceof HtmlDocument d ? d : n.ownerDocument : null;
        return doc != null && doc.mutationObserved ? doc : null;
    }

    /** 変化 {@code record} を、対象の節から根までの登録の観測者へ、それぞれ 1 件ずつ配る（DOM §4.3.2 queue a mutation record）。 */
    private static void queue(HtmlDocument doc, HtmlMutationRecord record) {
        Map<HtmlMutationObserver, Boolean> interested = null; // 観測者 → 前の値も要るか
        for (HtmlNode n = (HtmlNode) record.target; n != null; n = n.parent) {
            List<Registration> on = n.rare == null ? null : n.rare.mutationObservers;
            if (on == null) continue;
            for (Registration r : on) {
                if (!r.wants(record.type, record.attributeName, n == record.target)) continue;
                if (interested == null) interested = new LinkedHashMap<>();
                interested.merge(r.observer, r.wantsOld(record.type), Boolean::logicalOr);
            }
        }
        if (interested == null) return;
        interested.forEach((observer, old) -> {
            observer.queue.add(old || record.oldValue == null ? record : record.withoutOldValue());
            doc.window().microtasks().queueMutationObserver(observer);
        });
    }

    /** {@code childList} の変化を記録する。 */
    static void queueChildList(Node target, List<Node> addedNodes, List<Node> removedNodes, @Nullable Node previousSibling, @Nullable Node nextSibling) {
        HtmlDocument doc = observed(target);
        if (doc == null) return;
        queue(doc, new HtmlMutationRecord("childList", target, new HtmlCollections.StaticNodeList(addedNodes),
                new HtmlCollections.StaticNodeList(removedNodes), previousSibling, nextSibling, null, null));
    }

    /** {@code attributes} の変化を記録する。 */
    static void queueAttributes(Node target, String attributeName, @Nullable String oldValue) {
        HtmlDocument doc = observed(target);
        if (doc != null) queue(doc, HtmlMutationRecord.ofValue("attributes", target, attributeName, oldValue));
    }

    /** {@code characterData} の変化を記録する。 */
    static void queueCharacterData(Node target, @Nullable String oldValue) {
        HtmlDocument doc = observed(target);
        if (doc != null) queue(doc, HtmlMutationRecord.ofValue("characterData", target, null, oldValue));
    }

    /**
     * 部分木 {@code child} が {@code parent} から外れた: {@code parent} から根までの {@code subtree} の登録を、次の知らせまで {@code child} にも付ける
     * （DOM §4.2.3 remove の transient registered observer）。
     */
    static void detached(HtmlNode parent, HtmlNode child) {
        HtmlDocument doc = observed(parent);
        if (doc == null) return;
        for (HtmlNode n = parent; n != null; n = n.parent) {
            List<Registration> on = n.rare == null ? null : n.rare.mutationObservers;
            if (on == null) continue;
            for (Registration r : on) {
                if (!r.options.isSubtree()) continue;
                register(child, new Registration(r.observer, r.options, r));
                r.observer.left.add(child);
                doc.window().microtasks().queueMutationObserver(r.observer);
            }
        }
    }

    private static void register(HtmlNode node, Registration r) {
        NodeRare rare = node.rare();
        if (rare.mutationObservers == null) rare.mutationObservers = new ArrayList<>(1);
        rare.mutationObservers.add(r);
    }

    private static void unregister(HtmlNode node, Predicate<Registration> which) {
        NodeRare rare = node.rare;
        if (rare == null || rare.mutationObservers == null) return;
        rare.mutationObservers.removeIf(which);
        if (rare.mutationObservers.isEmpty()) rare.mutationObservers = null;
    }

    // ==========================================
    // HtmlMutationRecord
    // ==========================================

    static final class HtmlMutationRecord implements MutationRecord {
        private final String type;
        private final Node target;
        private final NodeList addedNodes;
        private final NodeList removedNodes;
        private final Node previousSibling;
        private final Node nextSibling;
        private final String attributeName;
        private final String oldValue;

        HtmlMutationRecord(String type, Node target, NodeList addedNodes, NodeList removedNodes,
                                  @Nullable Node previousSibling, @Nullable Node nextSibling,
                                  @Nullable String attributeName, @Nullable String oldValue) {
            this.type = type;
            this.target = target;
            this.addedNodes = addedNodes;
            this.removedNodes = removedNodes;
            this.previousSibling = previousSibling;
            this.nextSibling = nextSibling;
            this.attributeName = attributeName;
            this.oldValue = oldValue;
        }

        /** 値の変化（属性・文字）の記録。 */
        static HtmlMutationRecord ofValue(String type, Node target, @Nullable String attributeName, @Nullable String oldValue) {
            NodeList none = new HtmlCollections.StaticNodeList(List.of());
            return new HtmlMutationRecord(type, target, none, none, null, null, attributeName, oldValue);
        }

        /** 前の値を頼んでいない観測者へ渡す記録。 */
        HtmlMutationRecord withoutOldValue() {
            return new HtmlMutationRecord(type, target, addedNodes, removedNodes, previousSibling, nextSibling, attributeName, null);
        }

        @Override
        public String getType() { return type; }

        @Override
        public Node getTarget() { return target; }

        @Override
        public NodeList getAddedNodes() { return addedNodes; }

        @Override
        public NodeList getRemovedNodes() { return removedNodes; }

        @Nullable
        @Override
        public Node getPreviousSibling() { return previousSibling; }

        @Nullable
        @Override
        public Node getNextSibling() { return nextSibling; }

        @Nullable
        @Override
        public String getAttributeName() { return attributeName; }

        @Nullable
        @Override
        public String getOldValue() { return oldValue; }
    }

    // ==========================================
    // HtmlMutationObserver
    // ==========================================

    static final class HtmlMutationObserver implements MutationObserver {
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

        HtmlMutationObserver(MutationCallback callback, int order) {
            if (callback == null) {
                throw new IllegalArgumentException("Callback must not be null");
            }
            this.callback = callback;
            this.order = order;
        }

        int order() { return order; }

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
            HtmlDocument doc = node instanceof HtmlDocument d ? d : node.ownerDocument;
            if (doc != null) doc.mutationObserved = true;
            List<Registration> on = node.rare == null ? null : node.rare.mutationObservers;
            if (on != null) for (int i = 0; i < on.size(); i++) {
                Registration known = on.get(i);
                if (known.observer != this || known.source != null) continue; // 同じ節の登録は、条件を替える
                on.set(i, new Registration(this, options, null));
                for (HtmlNode n : left) unregister(n, r -> r.source == known);
                return;
            }
            register(node, new Registration(this, options, null));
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
                if (n != null) unregister(n, r -> r.observer == this);
            }
            nodes.clear();
            forgetLeft();
            queue.clear();
        }

        /** 外れた部分木に付けた登録を外す。 */
        private void forgetLeft() {
            for (HtmlNode n : left) unregister(n, r -> r.observer == this && r.source != null);
            left.clear();
        }

        @Override
        public List<MutationRecord> takeRecords() {
            List<MutationRecord> snapshot = new ArrayList<>(queue);
            queue.clear();
            return snapshot;
        }

        /** 知らせる（記録が無ければ、外れた部分木の登録を外すだけ）。 */
        void deliver(UserErrors errors) {
            forgetLeft();
            if (queue.isEmpty()) return;
            List<MutationRecord> copy = new ArrayList<>(queue);
            queue.clear();
            try {
                callback.call(copy, this);
            } catch (Exception e) {
                errors.report(io.github.bulixengine.host.ErrorReport.Source.OBSERVER, "MutationObserver", e);
            }
        }
    }
}
