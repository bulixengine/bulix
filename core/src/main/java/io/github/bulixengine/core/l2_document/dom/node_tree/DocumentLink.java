package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;
import io.github.bulixengine.web.Document;
import org.jetbrains.annotations.Nullable;

/**
 * 節とつながっている文書の間の手入れ（BX-164B で上位の {@code NodeState} から出した部品。計画書 §1.4 決定 L）: 節が属する文書を結ぶ・引く、
 * DOM の操作による変化を文書へ知らせる、子の部分木の付け外しで文書の id 索引・番号・セレクタの索引を保つ、id 属性の付け替え。
 *
 * <p>子の並びに載った節の文書は、いつも親の文書と同じ（{@link #attached} が結ぶ。解析・バインディング・複製・DOM の操作のどれで載せても同じ）。外した後も
 * 残る（DOM Standard §4.4 の node document）ので、範囲と選択は、どう作った節の変更にも付いて動く。</p>
 *
 * <p>サーバーの変異もクライアントのスクリプトも同じ入口を通るので、どちらから変えても同じ無効化になる。切り離された木（根が文書でない）
 * では何もしない。</p>
 */
final class DocumentLink {

    private DocumentLink() {}

    /** 節が属する木の根が {@link HtmlDocument} ならそれ。切り離された木では null。 */
    static HtmlDocument connected(HtmlNode n) {
        return TreeOps.root(n) instanceof HtmlDocument doc ? doc : null;
    }

    /** 節の文書: 自分が文書ならそれ、無ければ自分か祖先に結んだ文書（{@code createElement} の持ち主）か、祖先の文書。 */
    static HtmlDocument find(HtmlNode n) {
        if (n instanceof HtmlDocument doc) return doc;
        if (n.ownerDocument != null) return n.ownerDocument;
        for (HtmlNode cur = n; cur != null; cur = cur.parent) {
            if (cur instanceof HtmlDocument doc) return doc;
            if (cur.ownerDocument != null) return cur.ownerDocument;
        }
        return null;
    }

    /** DOM の {@code ownerDocument}: 文書そのものは null、それ以外は自分か祖先に結んだ文書か祖先の文書。 */
    @Nullable
    static Document ownerDocument(HtmlNode n) {
        if (n instanceof Document) return null;
        if (n.ownerDocument != null) return n.ownerDocument;
        for (HtmlNode cur = n.parent; cur != null; cur = cur.parent) {
            if (cur instanceof Document doc) return doc;
            if (cur.ownerDocument != null) return cur.ownerDocument;
        }
        return null;
    }

    /** 祖先（自分を含む）に文書があるか（DOM の {@code isConnected}）。 */
    static boolean isConnected(HtmlNode n) {
        for (HtmlNode cur = n; cur != null; cur = cur.parent) {
            if (cur instanceof Document || cur.nodeType == NodeType.ROOT) return true;
        }
        return false;
    }

    /**
     * DOM の操作（{@code setAttribute}・{@code textContent} など）で節が変わったことを、つながっている文書に知らせる。文書は対話状態に
     * 汚れの印を付け、持ち主のセッションに再描画を求める。
     *
     * @param attributeName 属性の変化ならその名前、子の並び・文字の変化なら null
     */
    static void nodeChanged(HtmlNode n, @Nullable String attributeName) {
        HtmlDocument doc = connected(n);
        if (doc != null) doc.nodeChanged(n, attributeName);
    }

    /** 子の挿入・削除を知らせる。断片の挿入は子の数に依らず 1 回で知らせる（BX-239）。 */
    static void childListChanged(HtmlNode parent) {
        HtmlDocument doc = connected(parent);
        if (doc != null) doc.childListChanged(parent);
    }

    static void attributeChanged(HtmlNode n, String name, @Nullable String oldValue, @Nullable String newValue) {
        HtmlDocument doc = connected(n);
        if (doc != null) doc.attributeChanged(n, name, oldValue, newValue);
    }

    /** 部分木（{@code <template>} の中身も）の節の文書を {@code doc} にする。{@code node} の文書がもう {@code doc} なら、下の節も済んでいる。 */
    static void bind(HtmlNode node, HtmlDocument doc) {
        if (node.ownerDocument == doc) return;
        if (node.ownerDocument != null) node.ownerDocument.live.left(node);
        node.ownerDocument = doc;
        if (node.rare != null) node.rare.entered(doc);
        if (node instanceof ImageElement img) img.entered(doc);
        for (HtmlNode c : node.children) bind(c, doc);
        HtmlNode content = node instanceof HtmlElement el ? el.peekTemplateContent() : null;
        if (content != null) bind(content, doc);
    }

    /** {@code child} の部分木が {@code parent} の子として加わった。親の文書へ結び、接続中なら id 索引に載せ、番号とセレクタの索引を保つ。 */
    static void attached(HtmlNode parent, HtmlNode child) {
        if (child == null) return;
        child.listed = true;
        if (parent.ownerDocument != null) bind(child, parent.ownerDocument);
        if (child.rare != null && child.rare.template) { // 雛形の中身の複製を挿し込んだ
            child.rare.template = false;
            if (parent.ownerDocument != null) parent.ownerDocument.loads().leftTemplate();
        }
        HtmlDocument doc = connected(parent);
        if (doc != null) doc.indexSubtree(child);
        SelectorIndex.attached(parent, child);
        NodeBinding.attached(parent, child);
        if (NodeNumbering.attached(parent, child) && doc != null) doc.returned(child);
        if (doc != null) controlsMoved(doc, parent, child);
    }

    /** 部品を含む部分木か {@code legend} の出入り（{@code child} が null なら、残る子の並べ替え）を、文書の状態へ知らせる（BX-388）。 */
    private static void controlsMoved(HtmlDocument doc, HtmlNode parent, @Nullable HtmlNode child) {
        DocumentState st = doc.interactionState();
        if (st != null && (child == null || FormRules.mayHoldControls(child))) st.invalidateMoved(parent, child);
    }

    /** {@code parent} に残る子の順が替わった。 */
    static void reordered(HtmlNode parent) {
        HtmlDocument doc = connected(parent);
        if (doc != null) controlsMoved(doc, parent, null);
    }

    /**
     * {@code child} の部分木が {@code parent} の子から外れた。文書につながった節が文書を離れるのはここだけで（BX-386）、文書とビューが節のために
     * 持つもの（id 索引・対話の状態・スクロール量・捕捉・途中の操作）を、後から見つけて捨てるのではなくここで外す。
     */
    static void detached(HtmlNode parent, HtmlNode child) {
        if (child == null) return;
        child.listed = false;
        MutationObserverManager.detached(parent, child);
        if (parent.ownerDocument != null && NodeRare.inTemplate(parent)) parent.ownerDocument.loads().leftTemplate();
        HtmlDocument doc = connected(parent);
        if (doc != null) {
            doc.unindexSubtree(child);
            if (doc.windowIfCreated() != null) doc.window().pointerLock.removed(child);
            DocumentState st = doc.interactionState();
            if (st != null) st.removed(parent, child);
            NodeSlot.dropAll(child);
            controlsMoved(doc, parent, child);
        }
        NodeBinding.detached(parent, child);
        NodeNumbering.detached(child);
    }

    /** 節の {@code id} 属性が変わった。接続中なら id 索引を付け替える。 */
    static void idChanged(HtmlNode n, String oldId, String newId) {
        HtmlDocument doc = connected(n);
        if (doc != null && n != doc) doc.reindexNode(n, oldId, newId);
    }
}
