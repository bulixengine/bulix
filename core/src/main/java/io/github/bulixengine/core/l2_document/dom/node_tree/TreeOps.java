package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import org.jetbrains.annotations.Nullable;

import io.github.bulixengine.web.DOMException;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlDocument.HtmlDocumentFragment;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 木の変更と形の規則（挿入・削除・置き換えと事前検証・ChildNode ミックスイン・文書順の比較・複製）。
 * {@link HtmlNode} から分けた（BX-198）。子の並びへの反映（id 索引・番号・セレクタの索引・位置）は {@link ChildList} が受け持つ。
 */
final class TreeOps {
    private TreeOps() {}

    static Node insertBefore(HtmlNode parent, Node node, Node child) {
        if (!(node instanceof HtmlNode newChild)) {
            throw new IllegalArgumentException("Node must be an instance of HtmlNode");
        }
        HtmlNode refChild = (HtmlNode) child;
        ensureCanInsert(parent, newChild, refChild);

        if (newChild.nodeType == NodeType.DOCUMENT_FRAGMENT) return insertFragment(parent, newChild, refChild);
        // 自分の前へ入れるなら、外した後に残る次の兄弟の前（DOM §4.2.3 pre-insert の 2・3）
        if (refChild == newChild) refChild = (HtmlNode) newChild.getNextSibling();

        Node prevSibling = refChild != null ? refChild.getPreviousSibling() : parent.getLastChild();
        takeOut(newChild, parent);
        attach(parent, List.of(newChild), refChild, prevSibling);
        return newChild;
    }

    /** {@code parent} の下へ移す節を、今の親（あれば）から外す（同じ木の中で移るなら番号を保つ）。 */
    private static void takeOut(HtmlNode node, HtmlNode parent) {
        if (node.parent == null) return;
        node.movingInTree = NodeNumbering.numberedIn(node, NodeNumbering.treeIds(parent, false));
        try {
            node.parent.removeChild(node);
        } finally {
            node.movingInTree = false;
        }
    }

    /**
     * 断片の子をまとめて挿入する（DOM Standard §4.2.3 insert の 4: 断片の子を観測を抑えて外し、断片に 1 つの記録を積み、
     * 子をまとめて足す）。台帳の記録・無効化・{@code MutationRecord}・範囲の更新は子の数に依らず 1 組（BX-239。以前は子ごとに
     * {@link #insertBefore} を通り、1 万個の子で台帳が上限をあふれて全体の作り直しへ退いた）。
     */
    private static HtmlNode insertFragment(HtmlNode parent, HtmlNode fragment, HtmlNode refChild) {
        if (fragment.children.isEmpty()) return fragment;
        List<HtmlNode> nodes = takeChildren(fragment);
        attach(parent, nodes, refChild, refChild != null ? refChild.getPreviousSibling() : parent.getLastChild());
        return fragment;
    }

    /** 断片の子を全て外して返す（記録・知らせは 1 組）。 */
    private static List<HtmlNode> takeChildren(HtmlNode fragment) {
        List<HtmlNode> nodes = new ArrayList<>(fragment.children);
        if (nodes.isEmpty()) return nodes;
        // 範囲の境界は 1 つずつ先頭から外したのと同じに動かす（外す前の木で、外す子の中の境界を断片の先頭へ寄せる）
        HtmlDocument fragmentDocument = fragment.ownerDocument;
        if (fragmentDocument != null) for (HtmlNode c : nodes) fragmentDocument.live.removing(c, fragment, 0);
        fragment.childList().removeEvery();
        for (HtmlNode c : nodes) c.parent = null;
        MutationObserverManager.queueChildList(fragment, List.of(), List.copyOf(nodes), null, null);
        DocumentLink.childListChanged(fragment);
        return nodes;
    }

    /**
     * 子の全てを {@code nodes}（{@code parent} の子のほかは、どこにも付いていない節）に替える（DOM §4.2.3 の replace all。BX-370）: 記録（外した子の全てと
     * 加えた子の全てを 1 つに）と知らせは子の数に依らず 1 組。以前は子を先頭から 1 つずつ外し、外すたびに残りの全ての位置を付け直して知らせた
     * （64,000 個の子の {@code innerHTML = ""} が 6.5 秒）。
     */
    static void replaceAll(HtmlNode parent, List<HtmlNode> nodes) {
        List<HtmlNode> removed = List.copyOf(parent.children);
        if (removed.isEmpty() && nodes.isEmpty()) return;
        HtmlDocument doc = parent.ownerDocument;
        if (doc != null) for (int i = removed.size() - 1; i >= 0; i--) doc.live.removing(removed.get(i), parent, i);
        parent.childList().removeEvery();
        for (HtmlNode c : removed) c.parent = null;
        for (HtmlNode c : nodes) c.parent = parent;
        parent.childList().insertAll(0, nodes);
        if (doc != null && !nodes.isEmpty()) doc.live.inserted(parent, 0, nodes.size());
        MutationObserverManager.queueChildList(parent, List.copyOf(nodes), List.copyOf(removed), null, null);
        DocumentLink.childListChanged(parent);
    }

    /** 外し終えた節の並びを {@code refChild} の前（null なら末尾）へまとめて足し、知らせを 1 組にする。 */
    private static void attach(HtmlNode parent, List<HtmlNode> nodes, HtmlNode refChild, Node prevSibling) {
        int insertIndex = refChild != null ? parent.children.indexOf(refChild) : parent.children.size();
        if (insertIndex < 0) insertIndex = parent.children.size();
        int count = nodes.size();
        for (HtmlNode c : nodes) c.parent = parent;
        parent.childList().insertAll(insertIndex, nodes);
        if (parent.ownerDocument != null) parent.ownerDocument.live.inserted(parent, insertIndex, count);

        MutationObserverManager.queueChildList(parent, List.copyOf(nodes), List.of(), prevSibling, refChild);
        DocumentLink.childListChanged(parent);
    }

    static Node removeChild(HtmlNode parent, Node child) {
        if (!(child instanceof HtmlNode target)) {
            throw new IllegalArgumentException("Node must be an instance of HtmlNode");
        }
        int removedIndex = target.parent == parent ? parent.children.indexOf(target) : -1;
        if (removedIndex < 0) {
            throw new DOMException("The node to be removed is not a child of this node.", "NotFoundError");
        }
        Node prevSibling = target.getPreviousSibling();
        Node nextSibling = target.getNextSibling();
        if (parent.ownerDocument != null) parent.ownerDocument.live.removing(target, parent, removedIndex);
        parent.childList().removeAt(removedIndex);
        target.parent = null;

        MutationObserverManager.queueChildList(parent, List.of(), List.of(target), prevSibling, nextSibling);
        DocumentLink.childListChanged(parent);
        return target;
    }

    static Node replaceChild(HtmlNode parent, Node node, Node child) {
        if (!(node instanceof HtmlNode newChild) || !(child instanceof HtmlNode oldChild)) {
            throw new IllegalArgumentException("Nodes must be instances of HtmlNode");
        }
        if (oldChild.parent != parent || !parent.children.contains(oldChild)) {
            throw new DOMException("The node to be replaced is not a child of this node.", "NotFoundError");
        }
        Node next = oldChild.getNextSibling();
        if (next == newChild) next = newChild.getNextSibling(); // 入れる節は先に外れる（DOM §4.2.3 replace の 8）
        ensureCanInsert(parent, newChild, oldChild);
        parent.removeChild(oldChild);
        parent.insertBefore(newChild, next);
        return oldChild;
    }

    // ---- ParentNode ミックスイン（要素と文書の断片が共有する。BX-357 B1） ----

    static Element firstElementChild(HtmlNode parent) {
        for (HtmlNode child : parent.children) {
            if (child instanceof Element el) return el;
        }
        return null;
    }

    static Element lastElementChild(HtmlNode parent) {
        for (int i = parent.children.size() - 1; i >= 0; i--) {
            if (parent.children.get(i) instanceof Element el) return el;
        }
        return null;
    }

    static int childElementCount(HtmlNode parent) {
        int count = 0;
        for (HtmlNode child : parent.children) {
            if (child instanceof Element) count++;
        }
        return count;
    }

    /** 中身を {@code html} を読んだ節に替える（{@code <template>} は content の中身）。読めない・深すぎるなら、今の子を残して断る。 */
    static void setInnerHTML(HtmlNode target, @Nullable String html) {
        HtmlNode container = target instanceof HtmlElement el && el.isTemplateElement() ? el.getContent() : target;
        HtmlNode parsed = html == null || html.trim().isEmpty() ? null : DomUtils.parseFragment(target, html, target.tag);
        if (parsed != null) ensureEachCanInsert(container, parsed.children.toArray(Node[]::new), container.children); // 先に確かめる（BX-351）
        replaceAll(container, parsed != null ? takeChildren(parsed) : List.of());
    }

    /**
     * 子の並びを {@code next}（今の子と、どこにも付いていない節）にする（一覧の行。BX-382）: 残る子は付いたまま（番号・フォーカス・スクロール量を
     * 失わない）順だけが替わり、消えた子だけが外れ、増えた子だけが加わる。ほかの木の操作と同じに、範囲の境界を直し、{@code MutationRecord} を積み、
     * 文書へ知らせる（知らせは子の数に依らず 1 度）。並びが同じなら何もしない。
     */
    static void arrange(HtmlNode parent, List<HtmlNode> next) {
        List<HtmlNode> now = parent.children;
        int from = 0, end = now.size(), nextEnd = next.size();
        while (from < end && from < nextEnd && now.get(from) == next.get(from)) from++;
        while (end > from && nextEnd > from && now.get(end - 1) == next.get(nextEnd - 1)) {
            end--;
            nextEnd--;
        }
        if (from == end && from == nextEnd) return;
        // 変わる所の、残る子（並びは変わり得る）
        Set<HtmlNode> stay = Collections.newSetFromMap(new IdentityHashMap<>());
        for (int i = from; i < nextEnd; i++) if (next.get(i).parent == parent) stay.add(next.get(i));
        boolean ordered = keepsOrder(next, from, nextEnd, stay);
        List<Runnable> records = recordsOf(parent, now, from, end, next, nextEnd, stay, ordered);
        HtmlDocument doc = parent.ownerDocument;
        if (doc != null) { // 外れる子 → 残る子の並べ替え → 加わる子の順に直す
            for (int i = end - 1; i >= from; i--) if (!stay.contains(now.get(i))) doc.live.removing(now.get(i), parent, i);
            if (!ordered) ChildMoves.update(doc, parent, now, from, end, next, nextEnd, stay);
        }
        parent.childList().arrange(next);
        if (doc != null) for (int i = from; i < nextEnd; i++) if (!stay.contains(next.get(i))) doc.live.inserted(parent, i, 1);
        records.forEach(Runnable::run);
        if (!ordered) DocumentLink.reordered(parent);
        DocumentLink.childListChanged(parent);
    }

    /** 残る子 {@code stay} が、新しい並びの {@code [from, to)} でも前と同じ順か。 */
    private static boolean keepsOrder(List<HtmlNode> next, int from, int to, Set<HtmlNode> stay) {
        int last = -1;
        for (int i = from; i < to; i++) {
            HtmlNode c = next.get(i);
            if (!stay.contains(c)) continue;
            if (c.siblingIndex < last) return false;
            last = c.siblingIndex;
        }
        return true;
    }

    /**
     * {@link #arrange} の {@code childList} の記録（積む仕事。並べ替える前に求める）。残る子の順が同じなら、続けて外れる子・続けて加わる子の 1 かたまりに
     * 1 つ。残る子の順も替わるなら、変わる所の全てを入れ替えた 1 つ。観測者が居なければ空。
     */
    private static List<Runnable> recordsOf(HtmlNode parent, List<HtmlNode> now, int from, int end, List<HtmlNode> next, int nextEnd, Set<HtmlNode> stay,
                                            boolean ordered) {
        HtmlDocument doc = parent.ownerDocument;
        if (doc == null || !doc.mutationObserved) return List.of();
        List<Runnable> out = new ArrayList<>();
        if (!ordered) {
            List<Node> removed = List.copyOf(now.subList(from, end)), added = List.copyOf(next.subList(from, nextEnd));
            Node before = at(now, from - 1), after = at(now, end);
            out.add(() -> MutationObserverManager.queueChildList(parent, added, removed, before, after));
            return out;
        }
        for (int side = 0; side < 2; side++) { // 外れるかたまりの後に、加わるかたまり
            List<HtmlNode> list = side == 0 ? now : next;
            for (int i = from, to = side == 0 ? end : nextEnd; i < to; i++) {
                if (stay.contains(list.get(i))) continue;
                int j = i + 1;
                while (j < to && !stay.contains(list.get(j))) j++;
                List<Node> run = List.copyOf(list.subList(i, j));
                Node before = at(list, i - 1), after = at(list, j);
                boolean adds = side == 1;
                out.add(() -> MutationObserverManager.queueChildList(parent, adds ? run : List.of(), adds ? List.of() : run, before, after));
                i = j;
            }
        }
        return out;
    }

    @Nullable
    private static Node at(List<HtmlNode> list, int i) { return i >= 0 && i < list.size() ? list.get(i) : null; }

    /** 先頭の子の前へ順に入れる（渡した節でない最初の子を基準にするので、並びは引数の順）。 */
    static void prepend(HtmlNode parent, Node... nodes) {
        if (nodes == null) return;
        Node first = firstOutside(parent.getFirstChild(), nodes);
        for (Node n : nodes) parent.insertBefore(n, first);
    }

    static void append(HtmlNode parent, Node... nodes) {
        if (nodes == null) return;
        for (Node n : nodes) parent.appendChild(n);
    }

    /** 子の全てを {@code nodes}（断片は中身）に替える。入れられない節があれば外す前に断る。 */
    static void replaceChildren(HtmlNode parent, Node... nodes) {
        ensureEachCanInsert(parent, nodes, parent.children);
        if (nodes == null) nodes = new Node[0];
        Set<HtmlNode> next = new LinkedHashSet<>(); // 同じ節を 2 度渡されたら後の方（2 つ以上は断片へ順に移してから入れる。DOM §4.2.6）
        for (Node x : nodes) {
            HtmlNode n = (HtmlNode) x;
            if (n.nodeType == NodeType.DOCUMENT_FRAGMENT) {
                next.addAll(takeChildren(n));
                continue;
            }
            if (nodes.length > 1 || n.parent != parent) takeOut(n, parent); // 1 つだけの今の子は、ほかの子と一緒に外す
            next.remove(n);
            next.add(n);
        }
        replaceAll(parent, List.copyOf(next));
    }

    // ---- ChildNode ミックスイン ----

    // 渡した節が兄弟でも並びが狂わないよう、渡した節に含まれない兄弟を基準にする（DOM §4.2.8 の viable next / previous sibling）

    static void before(HtmlNode self, Node... nodes) {
        if (self.parent == null || nodes == null) return;
        HtmlNode p = self.parent;
        Node ref = firstOutside(self, nodes);
        for (Node n : nodes) p.insertBefore(n, ref);
    }

    static void after(HtmlNode self, Node... nodes) {
        if (self.parent == null || nodes == null) return;
        HtmlNode p = self.parent;
        Node ref = firstOutside(self.getNextSibling(), nodes);
        for (Node n : nodes) p.insertBefore(n, ref);
    }

    static void replaceWith(HtmlNode self, Node... nodes) {
        if (self.parent == null) return;
        HtmlNode p = self.parent;
        ensureEachCanInsert(p, nodes, List.of(self));
        Node next = firstOutside(self.getNextSibling(), nodes);
        p.removeChild(self);
        if (nodes != null) {
            for (Node n : nodes) p.insertBefore(n, next);
        }
    }

    /** {@code from} から後ろの兄弟で、{@code nodes} に含まれない最初の節（無ければ null = 末尾）。 */
    @Nullable
    private static Node firstOutside(@Nullable Node from, @Nullable Node[] nodes) {
        if (from == null || nodes == null || nodes.length == 0) return from;
        Set<Node> moved = Collections.newSetFromMap(new IdentityHashMap<>());
        Collections.addAll(moved, nodes);
        Node n = from;
        while (n != null && moved.contains(n)) n = n.getNextSibling();
        return n;
    }

    /**
     * {@code nodes} を合わせて {@code parent} に入れられるか。だめなら木を変える前に断る。{@code removed} は入れ替わりに外す子で、文書の要素の数に
     * 数えない（DOM Standard §4.2.6 の replaceChildren は今の子の全て、§4.2.8 の replaceWith は自分）。
     */
    private static void ensureEachCanInsert(HtmlNode parent, @Nullable Node[] nodes, List<HtmlNode> removed) {
        if (nodes == null) return;
        int elements = 0;
        for (Node n : nodes) {
            if (!(n instanceof HtmlNode h)) throw new IllegalArgumentException("Node must be an instance of HtmlNode");
            elements += documentElementsOf(parent, h, null);
        }
        if (elements > 0) ensureOneDocumentElement(parent, elements, removed);
    }

    /** DOM Standard §4.2.3 事前検証アルゴリズム。 */
    static void ensureCanInsert(HtmlNode parent, HtmlNode newChild, HtmlNode refChild) {
        int elements = documentElementsOf(parent, newChild, refChild);
        if (elements > 0) ensureOneDocumentElement(parent, elements, refChild == null ? List.of() : List.of(refChild));
    }

    /** 文書に {@code elements} 個の要素を足しても、{@code removed} を除いた子と合わせて 1 つ以下か。 */
    private static void ensureOneDocumentElement(HtmlNode parent, int elements, List<HtmlNode> removed) {
        for (HtmlNode c : parent.children) if (c.nodeType == NodeType.ELEMENT && !removed.contains(c)) elements++;
        if (elements > 1) throw new DOMException("Document can have at most one Element child.", "HierarchyRequestError");
    }

    /** {@code newChild} だけで決まる検証。{@code parent} が文書なら、足すことになる要素の数を返す（文書でなければ 0）。 */
    private static int documentElementsOf(HtmlNode parent, HtmlNode newChild, @Nullable HtmlNode refChild) {
        if (parent.nodeType != NodeType.ELEMENT && parent.nodeType != NodeType.DOCUMENT_FRAGMENT
                && parent.nodeType != NodeType.ROOT) {
            throw new DOMException("This node cannot have children.", "HierarchyRequestError");
        }
        if (newChild == parent || newChild.contains(parent)) {
            throw new DOMException("The new child element contains the parent.", "HierarchyRequestError");
        }
        if (refChild != null && refChild.parent != parent) {
            throw new DOMException("The reference node is not a child of this node.", "NotFoundError");
        }
        if (newChild.nodeType == NodeType.ROOT) {
            throw new DOMException("Cannot insert a Document as a child.", "HierarchyRequestError");
        }
        ensureDepth(parent, newChild.nodeType == NodeType.DOCUMENT_FRAGMENT ? newChild.children : List.of(newChild));
        if (parent.nodeType != NodeType.ROOT && !(parent instanceof Document)) return 0;

        // Document への挿入規則
        if (newChild.nodeType == NodeType.TEXT) {
            throw new DOMException("Cannot insert Text node directly into Document.", "HierarchyRequestError");
        }
        int elements = 0;
        if (newChild.nodeType == NodeType.ELEMENT) {
            elements = 1;
        } else if (newChild.nodeType == NodeType.DOCUMENT_FRAGMENT) {
            for (HtmlNode fc : newChild.children) {
                if (fc.nodeType == NodeType.TEXT) {
                    throw new DOMException("Cannot insert DocumentFragment containing Text into Document.", "HierarchyRequestError");
                }
                if (fc.nodeType == NodeType.ELEMENT) elements++;
            }
            if (elements > 1) {
                throw new DOMException("DocumentFragment has multiple Element children.", "HierarchyRequestError");
            }
        }
        return elements;
    }

    /**
     * {@code nodes} を {@code parent} の子にすると要素の入れ子が深さの上限（{@link NodeServices#maxDepth}。解析と同じ値）を超えるなら断る
     * （BX-351。DOM 標準に上限は無いが、解析の上限が DOM API に掛からず、深さ 1,000 の木でフレームが {@code StackOverflowError} になった）。
     * 深さは要素だけを数える（解析の開いた要素の積みと同じ）。外した木の中の挿入も、その木の根からの深さで断る。費用は親の深さと入れる木の大きさに比例。
     */
    static void ensureDepth(HtmlNode parent, List<HtmlNode> nodes) {
        int height = 0;
        for (HtmlNode n : nodes) height = Math.max(height, elementHeight(n));
        if (height == 0) return;
        int depth = 0;
        for (HtmlNode p = parent; p != null; p = p.parent) if (p.nodeType == NodeType.ELEMENT) depth++;
        int limit = NodeServices.get().maxDepth();
        if (depth + height > limit) {
            throw new DOMException("The element nesting depth would exceed the limit (" + limit + ").", "HierarchyRequestError");
        }
    }

    /** {@code n} を根とする木の要素の入れ子の高さ（要素でない節は 0。深い木でも積みを使わずに測る）。 */
    private static int elementHeight(HtmlNode n) {
        if (n.nodeType != NodeType.ELEMENT) return 0;
        boolean leaf = true;
        for (HtmlNode c : n.children) {
            if (c.nodeType == NodeType.ELEMENT) {
                leaf = false;
                break;
            }
        }
        if (leaf) return 1; // 多くの挿入（作ったばかりの要素）は積みを作らない
        int max = 0;
        java.util.ArrayDeque<HtmlNode> nodes = new java.util.ArrayDeque<>();
        java.util.ArrayDeque<Integer> depths = new java.util.ArrayDeque<>();
        nodes.push(n);
        depths.push(1);
        while (!nodes.isEmpty()) {
            HtmlNode cur = nodes.pop();
            int d = depths.pop();
            if (d > max) max = d;
            for (HtmlNode c : cur.children) {
                if (c.nodeType != NodeType.ELEMENT) continue;
                nodes.push(c);
                depths.push(d + 1);
            }
        }
        return max;
    }

    static short compareDocumentPosition(HtmlNode self, Node other) {
        if (other == null) return Node.DOCUMENT_POSITION_DISCONNECTED;
        if (self == other) return 0;

        List<Node> thisChain = ancestorChain(self);
        List<Node> otherChain = ancestorChain(other);
        if (thisChain.get(0) != otherChain.get(0)) {
            // 異なるツリー
            short order = (short) (System.identityHashCode(self) < System.identityHashCode(other)
                    ? Node.DOCUMENT_POSITION_PRECEDING : Node.DOCUMENT_POSITION_FOLLOWING);
            return (short) (Node.DOCUMENT_POSITION_DISCONNECTED | Node.DOCUMENT_POSITION_IMPLEMENTATION_SPECIFIC | order);
        }
        if (self.contains(other)) {
            return (short) (Node.DOCUMENT_POSITION_CONTAINED_BY | Node.DOCUMENT_POSITION_FOLLOWING);
        }
        if (other.contains(self)) {
            return (short) (Node.DOCUMENT_POSITION_CONTAINS | Node.DOCUMENT_POSITION_PRECEDING);
        }
        // 共通の祖先を見つける
        int i = 0;
        while (i < thisChain.size() && i < otherChain.size() && thisChain.get(i) == otherChain.get(i)) i++;
        Node commonParent = thisChain.get(i - 1);
        if (commonParent instanceof HtmlNode parentHtml) {
            int thisIdx = parentHtml.children.indexOf(thisChain.get(i));
            int otherIdx = parentHtml.children.indexOf(otherChain.get(i));
            return thisIdx < otherIdx ? Node.DOCUMENT_POSITION_FOLLOWING : Node.DOCUMENT_POSITION_PRECEDING;
        }
        return Node.DOCUMENT_POSITION_DISCONNECTED;
    }

    private static List<Node> ancestorChain(Node node) {
        List<Node> chain = new ArrayList<>();
        for (Node cur = node; cur != null; cur = cur.getParentNode()) chain.add(cur);
        java.util.Collections.reverse(chain);
        return chain;
    }

    /** {@code id} 属性が {@code id} の要素の全て（文書順。文書の索引から）。切り離された木なら null（呼び手が走査する。BX-370）。 */
    @Nullable
    static List<HtmlNode> elementsById(HtmlNode scope, String id) {
        HtmlDocument doc = DocumentLink.connected(scope);
        if (doc == null) return null;
        List<HtmlNode> found = doc.indexedElements(id);
        if (found.size() > 1) found.sort((a, b) -> (a.compareDocumentPosition(b) & Node.DOCUMENT_POSITION_FOLLOWING) != 0 ? -1 : 1);
        return found;
    }

    /**
     * {@code id} 属性か派生鍵（{@code ~番号}）が {@code targetId} の節を {@code scope} の部分木から引く（{@code elementOnly} なら要素だけ）。
     * 文書に接続していれば索引から、切り離された木では部分木を走査する。
     */
    static HtmlNode lookupById(HtmlNode scope, String targetId, boolean elementOnly) {
        if (targetId == null || targetId.isEmpty()) return null;
        if (targetId.equals(scope.getId()) && (!elementOnly || scope instanceof Element)) return scope;
        HtmlNode derived = NodeNumbering.resolveDerivedKey(scope, targetId);
        if (derived != null && (!elementOnly || derived instanceof Element) && contains(scope, derived)) return derived;
        HtmlDocument doc = DocumentLink.connected(scope);
        return doc != null ? doc.lookupIndexed(targetId, elementOnly, scope) : scanById(scope, targetId, elementOnly);
    }

    /** {@code other} が {@code self} か、その子孫か（DOM の {@code contains}）。 */
    static boolean contains(HtmlNode self, Node other) {
        for (Node cur = other; cur != null; cur = cur.getParentNode()) {
            if (cur == self) return true;
        }
        return false;
    }

    /**
     * 親を辿った根（DOM の {@code getRootNode}）。木が文書につながっていれば文書、切り離した部分木ならその頂点（所有文書は見ない）。
     * 根の探索はここだけ（文書につながっているかは {@link DocumentLink#connected}。BX-357 A4）。
     */
    static HtmlNode root(HtmlNode n) {
        HtmlNode cur = n;
        while (cur.parent != null) cur = cur.parent;
        return cur;
    }

    /** {@code source} と同じ種類・タグ（文字・コメントは中身も）の、子と属性の無い節（複製の始まり）。 */
    private static HtmlNode blankCopy(HtmlNode source) {
        if (source instanceof HtmlElement) return HtmlElement.create(source.tag);
        if (source instanceof HtmlText) return new HtmlText(source.text);
        if (source instanceof HtmlDocument.HtmlComment) return new HtmlDocument.HtmlComment(source.text);
        if (source instanceof HtmlDocument) return new HtmlDocument();
        if (source instanceof HtmlDocument.HtmlDocumentFragment) return new HtmlDocument.HtmlDocumentFragment();
        return new HtmlNode(source.nodeType, source.tag);
    }

    /** 前（{@code step} が -1）か後（1）の兄弟の要素（{@code previousElementSibling}・{@code nextElementSibling}）。 */
    @Nullable
    static io.github.bulixengine.web.Element siblingElement(HtmlNode n, int step) {
        HtmlNode p = n.parent;
        if (p == null) return null;
        int idx = n.indexInParent();
        if (idx < 0) return null;
        for (int i = idx + step; i >= 0 && i < p.children.size(); i += step) {
            if (p.children.get(i) instanceof io.github.bulixengine.web.Element el) return el;
        }
        return null;
    }

    static HtmlNode scanById(HtmlNode scope, String targetId, boolean elementOnly) {
        for (HtmlNode child : scope.children) {
            if (targetId.equals(child.getId()) && (!elementOnly || child instanceof io.github.bulixengine.web.Element)) {
                return child;
            }
            HtmlNode found = scanById(child, targetId, elementOnly);
            if (found != null) return found;
        }
        return null;
    }

    static HtmlNode cloneNode(HtmlNode source, boolean deep) {
        // 複製の節の文書（DOM §4.4 clone a node の document）: 文書の複製なら複製した文書、ほかは元の節の文書
        HtmlNode copy = cloneInto(source, deep, source instanceof HtmlDocument ? null : DocumentLink.find(source), false);
        if (NodeRare.inTemplate(source)) copy.rare().template = true; // 雛形の中身の複製も、文書へ挿し込むまで画像を読まない
        return copy;
    }

    /** 一覧の行の雛形 {@code template} の深い複製（{@link NodeBinding#copy}）。 */
    static HtmlNode cloneForRow(HtmlNode template) {
        return cloneInto(template, true, DocumentLink.find(template), true);
    }

    /**
     * {@code document} を節の文書にした複製。文書の複製では {@code document} を渡さず、複製した文書そのものを子孫の文書にする。文書に
     * 属さない節の複製（{@code document} が null）は文書を結ばない。{@code forRow} は {@link NodeBinding#copy}。
     */
    private static HtmlNode cloneInto(HtmlNode source, boolean deep, @Nullable HtmlDocument document, boolean forRow) {
        HtmlNode copy = blankCopy(source);
        if (!source.attrs.isEmpty()) copy.attrsForWrite().putAll(source.attrs);
        copy.text = source.text;
        copy.isPseudoNode = source.isPseudoNode;
        HtmlDocument doc = copy instanceof HtmlDocument copiedDocument ? copiedDocument : document;
        if (copy != doc) copy.ownerDocument = doc;
        if (copy instanceof ImageElement img) img.entered(doc);
        NodeBinding.copy(source, copy, forRow);
        if (!deep) return copy;
        cloneChildren(source, copy, doc, forRow);
        // template の中身は子ではなく content にある
        if (source instanceof HtmlElement el && el.isTemplateElement()) {
            HtmlDocumentFragment content = el.peekTemplateContent();
            if (content != null) cloneChildren(content, ((HtmlElement) copy).getContent(), doc, forRow);
        }
        return copy;
    }

    private static void cloneChildren(HtmlNode from, HtmlNode to, @Nullable HtmlDocument document, boolean forRow) {
        for (HtmlNode child : from.children) {
            HtmlNode copy = cloneInto(child, true, document, forRow);
            BoundRow row = child.binding != null ? child.binding.row() : null;
            if (row != null && row.list == from) NodeBinding.inRow(copy, BoundRow.copied(to, copy));
            NodeBuild.appendChild(to, copy);
        }
    }
}
