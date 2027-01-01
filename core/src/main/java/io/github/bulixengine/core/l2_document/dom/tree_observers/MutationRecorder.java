package io.github.bulixengine.core.l2_document.dom.tree_observers;

import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.observer.MutationObserverInit;
import io.github.bulixengine.core.l2_document.dom.document_context.DocumentContext;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.NodeSlot;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/**
 * 文書 1 つの変更の記録（DOM Standard §4.3）。この文書の節に {@code MutationObserver} が初めて付いたときに作る。
 *
 * <p>登録（registered observer）は対象の節が持ち（{@link #ON}）、記録は対象の節から根までの登録へ配る。文書の側に観測者の列は無い。
 * 観測者は、登録した節を弱く指す（やめるときに外すため）ので、観測をやめずに捨てた要素は残らない（BX-386）。{@code subtree} の登録の下から外れた部分木には、
 * 次の知らせまでの登録（transient registered observer）を付ける: 外した後に中で起きた変化も、同じ知らせで届く。</p>
 *
 * <p>通知は文書の Window のマイクロタスク（{@code Microtasks}。BX-361B）: 記録が入ると通知のマイクロタスクを 1 つ入れ（DOM §4.3.2
 * queue a mutation observer microtask）、利用者のコールバックの終わりかフレームの初めの checkpoint で渡す。知らせの中の変更は、同じ checkpoint の
 * 次のマイクロタスクで渡す。</p>
 */
public final class MutationRecorder implements NodeDocument.Mutations {
    /** 節に付いた登録（付いていなければ無い）。 */
    static final NodeSlot<List<Registration>> ON = NodeSlot.lasting();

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

    private final DocumentContext document;

    public MutationRecorder(DocumentContext document) {
        this.document = document;
    }

    /** {@code node} に登録が付いているか。 */
    static boolean watches(HtmlNode node) { return ON.get(node) != null; }

    @Override
    public void childList(HtmlNode target, List<? extends Node> added, List<? extends Node> removed, @Nullable Node before, @Nullable Node after) {
        Map<HtmlMutationObserver, Boolean> to = interested(target, "childList", null);
        if (to != null) queue(to, HtmlMutationRecord.childList(target, added, removed, before, after));
    }

    @Override
    public void attributes(HtmlNode target, String name, @Nullable String oldValue) {
        Map<HtmlMutationObserver, Boolean> to = interested(target, "attributes", name);
        if (to != null) queue(to, HtmlMutationRecord.value("attributes", target, name, oldValue));
    }

    @Override
    public void characterData(HtmlNode target, @Nullable String oldValue) {
        Map<HtmlMutationObserver, Boolean> to = interested(target, "characterData", null);
        if (to != null) queue(to, HtmlMutationRecord.value("characterData", target, null, oldValue));
    }

    /** 種類 {@code type} の変化を記録する、対象の節から根までの登録の観測者（前の値も要るか）。居なければ null。 */
    @Nullable
    private static Map<HtmlMutationObserver, Boolean> interested(HtmlNode target, String type, @Nullable String attribute) {
        Map<HtmlMutationObserver, Boolean> to = null;
        for (HtmlNode n = target; n != null; n = n.parent()) {
            List<Registration> on = ON.get(n);
            if (on == null) continue;
            for (Registration r : on) {
                if (!r.wants(type, attribute, n == target)) continue;
                if (to == null) to = new LinkedHashMap<>();
                to.merge(r.observer, r.wantsOld(type), Boolean::logicalOr);
            }
        }
        return to;
    }

    /** 変化 {@code record} を、観測者へ 1 件ずつ配る（DOM §4.3.2 queue a mutation record）。 */
    private void queue(Map<HtmlMutationObserver, Boolean> to, HtmlMutationRecord record) {
        to.forEach((observer, old) -> {
            observer.queue(old || record.oldValue() == null ? record : record.withoutOldValue());
            document.microtasks().queueMutationObserver(observer);
        });
    }

    @Override
    public void detached(HtmlNode parent, HtmlNode child) {
        for (HtmlNode n = parent; n != null; n = n.parent()) {
            List<Registration> on = ON.get(n);
            if (on == null) continue;
            for (Registration r : on) {
                if (!r.options.isSubtree()) continue;
                register(child, new Registration(r.observer, r.options, r));
                r.observer.follows(child);
                document.microtasks().queueMutationObserver(r.observer);
            }
        }
    }

    static void register(HtmlNode node, Registration r) { ON.getOrCreate(node, () -> new ArrayList<>(1)).add(r); }

    static void unregister(HtmlNode node, Predicate<Registration> which) {
        List<Registration> on = ON.get(node);
        if (on == null) return;
        on.removeIf(which);
        if (on.isEmpty()) ON.remove(node);
    }
}
