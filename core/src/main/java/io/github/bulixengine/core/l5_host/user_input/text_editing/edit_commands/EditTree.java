package io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands;

import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditHistory;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditTrial;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditStep.Placed;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditStep.Replaced;
import io.github.bulixengine.core.l5_host.user_input.text_editing.undo_history.EditStep.Spot;
import io.github.bulixengine.core.l2_document.dom.document_object.HtmlDocument;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 編集 1 回の DOM の書き手（BX-381）。編集が編集の根の中の DOM を変える口はここだけで、変更を {@link EditHistory.Unit} へ 1 つずつ記録する。取り消しは
 * その記録を逆に辿るだけなので、挿入・削除・分割の規則ごとに戻し方を書かない。
 */
public final class EditTree {
    private final HtmlDocument doc;
    private final EditHistory.Unit unit;

    public EditTree(HtmlDocument doc, EditHistory.Unit unit) {
        this.doc = doc;
        this.unit = unit;
    }

    // ---- 作る ----

    HtmlNode element(String tag) {
        return (HtmlNode) doc.createElement(tag);
    }

    HtmlText text(String data) {
        return (HtmlText) doc.createTextNode(data);
    }

    /** 要素 {@code e} と同じ、中身の無い要素（{@code id} は文書に 1 つなので写さない）。 */
    static HtmlNode shell(HtmlNode e) {
        HtmlNode copy = e.cloneNode(false);
        copy.removeAttribute("id");
        return copy;
    }

    // ---- 変える ----

    /** {@code node} を {@code parent} の {@code next} の前（null なら末尾）へ入れる。別の所にあれば、そこから動かす。 */
    void insert(HtmlNode parent, HtmlNode node, @Nullable HtmlNode next) {
        Spot from = Spot.of(node);
        if (from != null) from.parent().removeChild(node);
        Spot to = new Spot(parent, next != null ? (HtmlNode) next.getPreviousSibling() : (HtmlNode) parent.getLastChild(), next);
        unit.add(new Placed(node, from, to, from != null ? 0 : EditTrial.content(node)));
        parent.insertBefore(node, next);
    }

    void insert(DomPoint at, HtmlNode node) {
        insert(at.node(), node, childAt(at));
    }

    void remove(HtmlNode node) {
        Spot from = Spot.of(node);
        if (from == null) return;
        unit.add(new Placed(node, from, null, EditTrial.content(node)));
        node.taken();
        from.parent().removeChild(node);
    }

    /** 文字の節の {@code at} から {@code count} 文字を {@code s} に替える。 */
    void replace(HtmlText node, int at, int count, String s) {
        String all = node.getData(), was = all.substring(at, at + count);
        if (was.equals(s)) return;
        node.edit(at, count, s);
        unit.add(new Replaced(node, at, was, s, all.hashCode(), node.getData().hashCode()));
    }

    /** 文字の節の {@code [from, to)} を {@code s} に替える。前後の同じ文字には触らない。 */
    void rewrite(HtmlText node, int from, int to, String s) {
        String was = node.getData();
        int head = 0, tail = 0, n = Math.min(to - from, s.length());
        while (head < n && was.charAt(from + head) == s.charAt(head)) head++;
        while (tail < n - head && was.charAt(to - 1 - tail) == s.charAt(s.length() - 1 - tail)) tail++;
        replace(node, from + head, to - from - head - tail, s.substring(head, s.length() - tail));
    }

    /** 文字の節 {@code node} の後ろへ、隣の節 {@code next} の文字をまとめる。 */
    void join(HtmlText node, HtmlText next) {
        int at = node.getLength();
        replace(node, at, 0, next.getData());
        next.joined(node, at);
        remove(next);
    }

    /** 描かれない空白を消す（{@code kept} の節の中は、呼び手が書き直す）。 */
    void drop(List<EditSpaces.Hidden> hidden, @Nullable HtmlText kept) {
        for (EditSpaces.Hidden h : hidden) {
            if (h.node() == kept) continue;
            if (h.count() == h.node().getLength()) remove(h.node());
            else replace(h.node(), 0, h.count(), "");
        }
    }

    // ---- 割る ----

    /** 境界点 {@code at} の後ろの子（無ければ null）。 */
    @Nullable
    public static HtmlNode childAt(DomPoint at) {
        return at.offset() < at.node().children().size() ? at.node().children().get(at.offset()) : null;
    }

    /**
     * 境界点 {@code at} を、祖先 {@code container} の子の間の境界点まで持ち上げる。途中の節は、始めか終わりの点ならそのまま、間の点ならそこで割る
     * （元の節が前の半分。後ろの半分は同じ属性の新しい節）。
     */
    DomPoint lift(DomPoint at, HtmlNode container) {
        HtmlNode n = at.node();
        int k = at.offset();
        while (n != container) {
            HtmlNode parent = n.parent();
            boolean start = k == 0, end = k >= DomSelectionNav.size(n);
            if (!start && !end) {
                HtmlNode next = (HtmlNode) n.getNextSibling();
                if (n instanceof HtmlText t) {
                    HtmlText half = text(t.getData().substring(k));
                    t.moved(k, half, 0);
                    replace(t, k, half.getLength(), "");
                    insert(parent, half, next);
                } else {
                    HtmlNode half = shell(n);
                    insert(parent, half, next);
                    while (n.children().size() > k) insert(half, n.children().get(k), null);
                }
            }
            k = n.indexInParent() + (start ? 0 : 1);
            n = parent;
        }
        return new DomPoint(n, k);
    }
}
