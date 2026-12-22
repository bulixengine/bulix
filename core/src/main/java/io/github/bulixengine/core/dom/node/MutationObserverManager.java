package io.github.bulixengine.core.dom.node;


import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.MutationCallback;
import io.github.bulixengine.web.MutationObserver;
import io.github.bulixengine.web.MutationObserverInit;
import io.github.bulixengine.web.MutationRecord;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.NodeList;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Queue;
import java.util.Set;
import java.util.IdentityHashMap;

/**
 * MutationObserver の通知管理と配信キュー。
 *
 * <p>DOM Standard §4.3 に準拠し、DOM変異（childList, attributes, characterData）を
 * 監視中の各 {@link MutationObserver} へ振り分ける。</p>
 *
 * <p>通知は文書の Window のマイクロタスク（{@link Microtasks}。M6f-3B）: 記録が入ると通知のマイクロタスクを 1 つ入れ（DOM §4.3.2
 * queue a mutation observer microtask）、利用者のコールバックの終わりかフレームの初めの checkpoint で {@link #notifyObservers} が渡す。
 * 知らせの中の変更は、同じ checkpoint の次のマイクロタスクで渡す。</p>
 */
public final class MutationObserverManager {

    /** 節が属する文書。文書に繋がっていない節は null。 */
    @Nullable
    private static HtmlDocument documentOf(@Nullable Node node) {
        if (node instanceof HtmlDocument doc) return doc;
        return node != null && node.getOwnerDocument() instanceof HtmlDocument doc ? doc : null;
    }

    /**
     * 対象の節が属する文書を監視中の observer へ通知キューイングする。
     */
    public static void queue(MutationRecord record) {
        if (record == null) return;
        HtmlDocument doc = documentOf(record.getTarget());
        if (doc == null) return;
        boolean queued = false;
        for (HtmlMutationObserver obs : doc.mutationObservers()) {
            queued |= obs.tryEnqueue(record);
        }
        if (queued) doc.window().microtasks().queueMutationObserverMicrotask();
    }

    /**
     * childList 変異レコードを作成してキューイングする。
     */
    public static void queueChildList(Node target, List<Node> addedNodes, List<Node> removedNodes,
                                      @Nullable Node previousSibling, @Nullable Node nextSibling) {
        HtmlDocument doc = documentOf(target);
        if (doc == null || doc.mutationObservers().isEmpty()) return;
        MutationRecord record = new HtmlMutationRecord(
                "childList",
                target,
                new HtmlCollections.StaticNodeList(addedNodes),
                new HtmlCollections.StaticNodeList(removedNodes),
                previousSibling,
                nextSibling,
                null,
                null
        );
        queue(record);
    }

    /**
     * attributes 変異レコードを作成してキューイングする。
     */
    public static void queueAttributes(Node target, String attributeName, @Nullable String oldValue) {
        HtmlDocument doc = documentOf(target);
        if (doc == null || doc.mutationObservers().isEmpty()) return;
        MutationRecord record = new HtmlMutationRecord(
                "attributes",
                target,
                new HtmlCollections.StaticNodeList(Collections.emptyList()),
                new HtmlCollections.StaticNodeList(Collections.emptyList()),
                null,
                null,
                attributeName,
                oldValue
        );
        queue(record);
    }

    /**
     * characterData 変異レコードを作成してキューイングする。
     */
    public static void queueCharacterData(Node target, @Nullable String oldValue) {
        HtmlDocument doc = documentOf(target);
        if (doc == null || doc.mutationObservers().isEmpty()) return;
        MutationRecord record = new HtmlMutationRecord(
                "characterData",
                target,
                new HtmlCollections.StaticNodeList(Collections.emptyList()),
                new HtmlCollections.StaticNodeList(Collections.emptyList()),
                null,
                null,
                null,
                oldValue
        );
        queue(record);
    }

    /** DOM §4.3.2 notify mutation observers の 1 回: 記録を持つ観測者へ、観測を始めた順に 1 回ずつ渡す（{@link Microtasks} が呼ぶ）。 */
    static void notifyObservers(HtmlDocument doc) {
        for (HtmlMutationObserver obs : doc.mutationObservers()) {
            obs.deliver(doc.window().errors());
        }
    }

    /**
     * 文書の observer を切断し、キューをクリアする（テスト用／セッション破棄用）。
     */
    public static void clearAll(HtmlDocument doc) {
        for (HtmlMutationObserver obs : doc.mutationObservers()) {
            obs.disconnect();
        }
        doc.mutationObservers().clear();
    }

    // ==========================================
    // HtmlMutationRecord
    // ==========================================

    public static final class HtmlMutationRecord implements MutationRecord {
        private final String type;
        private final Node target;
        private final NodeList addedNodes;
        private final NodeList removedNodes;
        private final Node previousSibling;
        private final Node nextSibling;
        private final String attributeName;
        private final String oldValue;

        public HtmlMutationRecord(String type, Node target, NodeList addedNodes, NodeList removedNodes,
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

    public static final class HtmlMutationObserver implements MutationObserver {

        private record TargetRegistration(Node target, MutationObserverInit options) {}

        private final MutationCallback callback;
        private final List<TargetRegistration> registrations = new ArrayList<>();
        private final Queue<MutationRecord> queue = new ArrayDeque<>();
        private final Set<HtmlDocument> documents = Collections.newSetFromMap(new IdentityHashMap<>());
        private boolean disconnected = false;

        public HtmlMutationObserver(MutationCallback callback) {
            if (callback == null) {
                throw new IllegalArgumentException("Callback must not be null");
            }
            this.callback = callback;
        }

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

            disconnected = false;
            // 既存の同一ターゲットの登録を置き換え
            registrations.removeIf(reg -> reg.target() == target);
            registrations.add(new TargetRegistration(target, options));
            HtmlDocument doc = documentOf(target);
            if (doc != null && documents.add(doc)) {
                doc.mutationObservers().add(this);
            }
        }

        @Override
        public void disconnect() {
            disconnected = true;
            registrations.clear();
            queue.clear();
            for (HtmlDocument doc : documents) {
                doc.mutationObservers().remove(this);
            }
            documents.clear();
        }

        @Override
        public List<MutationRecord> takeRecords() {
            List<MutationRecord> snapshot = new ArrayList<>(queue);
            queue.clear();
            return snapshot;
        }

        /** 記録を観測の条件で絞って自分の列へ入れる。入れたら true。 */
        boolean tryEnqueue(MutationRecord record) {
            if (disconnected || registrations.isEmpty()) return false;

            for (TargetRegistration reg : registrations) {
                Node regTarget = reg.target();
                MutationObserverInit opts = reg.options();

                boolean isTarget = (regTarget == record.getTarget());
                boolean inSubtree = opts.isSubtree() && regTarget.contains(record.getTarget());

                if (!isTarget && !inSubtree) continue;

                String type = record.getType();
                if ("childList".equals(type) && opts.isChildList()) {
                    queue.add(record);
                    return true;
                } else if ("attributes".equals(type) && opts.isAttributes()) {
                    if (opts.getAttributeFilter() != null && !opts.getAttributeFilter().contains(record.getAttributeName())) {
                        continue;
                    }
                    String oldVal = opts.isAttributeOldValue() ? record.getOldValue() : null;
                    queue.add(new HtmlMutationRecord(
                            "attributes",
                            record.getTarget(),
                            record.getAddedNodes(),
                            record.getRemovedNodes(),
                            null,
                            null,
                            record.getAttributeName(),
                            oldVal
                    ));
                    return true;
                } else if ("characterData".equals(type) && opts.isCharacterData()) {
                    String oldVal = opts.isCharacterDataOldValue() ? record.getOldValue() : null;
                    queue.add(new HtmlMutationRecord(
                            "characterData",
                            record.getTarget(),
                            record.getAddedNodes(),
                            record.getRemovedNodes(),
                            null,
                            null,
                            null,
                            oldVal
                    ));
                    return true;
                }
            }
            return false;
        }

        void deliver(UserErrors errors) {
            if (disconnected || queue.isEmpty()) return;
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
