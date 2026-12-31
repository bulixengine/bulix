package io.github.bulixengine.core.l5_host.user_input.text_editing.edit_commands;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditParagraph.Item;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Ends;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Hidden;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditSpaces.Run;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText;
import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.EditText.Level;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlText;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * Enter による段落の分割（BX-381）。
 *
 * <p>約束は 1 つ: 分けた後の平文は、前の平文のその位置に改行を 1 つ挟んだもの（空のリスト項目からの抜け出しだけは、平文が変わらない）。どこで割るかを
 * 平文の側で決め、割るのは {@link EditTree#lift} だけなので、行内の要素の中でも表のセルの中でも同じ手順になる。残る形は Chrome の実測どおり。平文と箱は
 * 構築子が読み終え、その後は DOM を変えるだけ。</p>
 */
public final class EditSplit {
    private final EditTree tree;
    private final HtmlNode root;
    private final int at;
    /** 段落を直に持つブロックと、2 つに分けるブロック（リスト項目の中なら項目。編集の根なら、段落だけを新しい {@code div} へ分ける）。 */
    private final Level own, split;
    private final EditParagraph line;
    /** 段落の中の位置と、同じ行のそのすぐ前とすぐ後ろの物（行の端なら null）。 */
    private final int in;
    @Nullable
    private final Item prior, next;
    /** 分ける位置で中身の終わる塊・始まる塊と、段落の終わりで中身の終わる塊（どれも一番外の行内の塊。無ければ null。割るのは塊の外: 空の塊を残さない）。 */
    @Nullable
    private final HtmlNode ended, begun, closed;
    /** すぐ前とすぐ後ろの空白（無ければ null）、それがふつうの空白の消える端まで続くか、後ろの空白の後ろの描かれない空白。 */
    @Nullable
    private final Run left, right;
    private final boolean leftStart, rightEnd;
    private final List<Hidden> beyond;
    /** 新しい空の段落にも作る、分ける位置を囲む要素（内側から、分けるブロックの手前まで。リンクと行内の塊は引き継がない）。 */
    private final List<HtmlNode> nest = new ArrayList<>();

    /** 位置 {@code at} で段落を分け、分けた後のキャレットの平文の位置を返す。 */
    public static int run(EditTree tree, EditText text, int at) {
        List<Level> levels = text.levels(at);
        Level own = levels.getLast();
        if (keepsBlock(text, own)) {
            EditInsert.newline(tree, text, at);
            return at + 1;
        }
        int i = levels.size() - 1;
        while (i > 0 && !levels.get(i).isCell() && !"li".equals(levels.get(i).node().tag)) i--;
        boolean item = i > 0 && !levels.get(i).isCell();
        if (item && levels.get(i).block().length() == 0 && levels.get(i).node().parent() != text.host()) {
            new EditSplit(tree, text, at, own, levels.get(i)).leaveList();
            return at;
        }
        new EditSplit(tree, text, at, own, item ? levels.get(i) : own).split();
        return at + 1;
    }

    /** 中で段落を分けず、行だけを割るブロックか: 表のセル・{@code pre}・{@code form}・行の中に並ぶ編集の根（Chrome と同じ）。 */
    private static boolean keepsBlock(EditText text, Level own) {
        BoxNode b = own.block().box;
        return own.isCell() || "pre".equals(b.node.tag) || "form".equals(b.node.tag)
                || b.node == text.host() && (b.kind == BoxKind.INLINE || b.kind.atomicInline());
    }

    private EditSplit(EditTree tree, EditText text, int at, Level own, Level split) {
        this.tree = tree;
        root = text.host();
        this.at = at;
        this.own = own;
        this.split = split;
        line = (EditParagraph) own.part();
        in = at - own.partBase();
        prior = in > line.lineStart(in) ? line.item(in - 1) : null;
        next = in < line.lineEnd(in) ? line.item(in) : null;
        ended = text.clusterAt(at, -1);
        begun = text.clusterAt(at, 1);
        closed = text.clusterAt(own.partBase() + line.length(), -1);
        left = prior == null ? null : EditSpaces.beside(line, in, -1);
        right = next == null ? null : EditSpaces.beside(line, in, 1);
        leftStart = left != null && line.edge(in - left.count(), -1, prior.box());
        rightEnd = right != null && line.edge(in + right.count(), 1, next.box());
        beyond = EditSpaces.after(text, line, in, right);
        for (HtmlNode n = text.caretAt(at).node(); n != split.node(); n = n.parent()) {
            if (!(n instanceof HtmlText) && !"a".equals(n.tag) && !text.box(n).kind.atomicInline()) nest.add(n);
        }
    }

    private void split() {
        HtmlNode block = split.node();
        boolean host = block == root;
        if (!host && at == split.end()) {
            HtmlNode last = outermost(block);
            tree.insert(last.parent(), empty(shell(block, true), true), (HtmlNode) last.getNextSibling());
        } else if (!host && at == split.base()) {
            tree.insert(block.parent(), empty(shell(block, false), false), block);
        } else if (host && in == line.length()) {
            seal();
            if (line.item(0).kind() == EditParagraph.EMPTY) tree.insert(block, empty(tree.element("div"), false), null); // 空の編集の根: 抜ける行も段落にする
            tree.insert(block, empty(tree.element("div"), true), past());
        } else if (in == 0 && own == split) {
            tree.insert(tree.lift(opening(), block), empty(tree.element("div"), false));
        } else {
            divide(host);
        }
    }

    /** {@code block} で終わる、属性の無い {@code div} のうち一番外のもの（無ければ {@code block}。次の段落は入れ子の外に作る。Chrome と同じ）。 */
    private HtmlNode outermost(HtmlNode block) {
        HtmlNode n = block;
        while (n.getNextSibling() == null && n.parent() != root && "div".equals(n.parent().tag) && !n.parent().hasAttributes()) n = n.parent();
        return n;
    }

    // ---- 新しい空の段落 ----

    /** {@code block} と同じ種類の空の要素（{@code after} なら、見出しの次は普通の段落になる）。 */
    private HtmlNode shell(HtmlNode block, boolean after) {
        String tag = block.tag;
        return after && tag.length() == 2 && tag.charAt(0) == 'h' && tag.charAt(1) >= '1' && tag.charAt(1) <= '6' ? tree.element("div") : EditTree.shell(block);
    }

    /** 空のブロック {@code top} の中に、分けた所を囲む要素と同じ入れ子と、置き場の {@code <br>} を作る。 */
    private HtmlNode empty(HtmlNode top, boolean after) {
        HtmlNode inner = top;
        for (int i = nest.size() - 1; i >= 0; i--) {
            HtmlNode copy = shell(nest.get(i), after);
            inner.appendChild(copy);
            inner = copy;
        }
        inner.appendChild(tree.element("br"));
        return top;
    }

    /** 編集の根に直に並ぶ段落の後ろの、最初の節（段落を終える {@code <br>} と、描かれない空白の後ろ）。 */
    @Nullable
    private HtmlNode past() {
        Item last = line.item(line.length());
        if (last != null && last.kind() == EditParagraph.EMPTY) return null;
        DomPoint end = closed != null ? DomSelectionNav.afterNode(closed) : last != null ? EditParagraph.end(last) : line.closing(line.length() - 1);
        HtmlNode n = EditTree.childAt(tree.lift(end, root));
        while (n != null && EditParagraph.blank(n)) n = (HtmlNode) n.getNextSibling();
        return n;
    }

    // ---- 途中で分ける ----

    private void divide(boolean host) {
        HtmlNode block = split.node(), stop = host ? past() : null;
        if (host && in + EditSpaces.count(right) < line.length()) seal();
        DomPoint point = protect();
        if (prior == null && in > 0) { // 改行のすぐ後ろ: 前の半分の最後の改行は行を割らなくなるので、空の行の置き場を足す
            HtmlNode br = tree.element("br");
            tree.insert(point.node() instanceof HtmlText t ? tree.lift(point, t.parent()) : point, br);
            point = DomSelectionNav.afterNode(br);
        } else if (prior == null) { // 項目の 2 つ目からの段落の始め: 前の半分に、空の段落を残す
            boolean first = at == own.base();
            HtmlNode kept = empty(first ? shell(own.node(), false) : tree.element("div"));
            tree.insert(first ? DomSelectionNav.beforeNode(own.node()) : tree.lift(opening(), own.node()), kept);
            point = DomSelectionNav.afterNode(kept);
        }
        DomPoint cut = tree.lift(point, host ? block : block.parent());
        HtmlNode half = host ? tree.element("div") : EditTree.childAt(cut);
        if (host) {
            HtmlNode from = EditTree.childAt(cut);
            tree.insert(block, half, from);
            for (HtmlNode n = from, after; n != stop; n = after) {
                after = (HtmlNode) n.getNextSibling();
                tree.insert(half, n, null);
            }
        }
        if (next == null && line.item(in) == null) { // 段落の終わり: 後ろの半分は、空の行から始まる
            HtmlNode top = empty(tree.element("div"), false);
            HtmlNode ref = half.children().isEmpty() ? null : half.children().getFirst();
            for (HtmlNode n : List.copyOf(top.children())) {
                top.removeChild(n);
                tree.insert(half, n, ref);
            }
        }
    }

    /** 行の端に来る空白を消えない書き方にして、割る点を返す。 */
    private DomPoint protect() {
        if (right != null) {
            String s = EditSpaces.join(null, "", right, Ends.LINE, Ends.of(rightEnd)).text();
            if (EditSpaces.hard(s)) tree.drop(beyond, null);
            tree.rewrite(right.node(), right.raw(), right.rawEnd(), s);
        }
        String s = left == null ? "" : EditSpaces.join(left, "", null, Ends.of(leftStart), Ends.LINE).text();
        if (left != null) tree.rewrite(left.node(), left.raw(), left.rawEnd(), s);
        if (ended != null) return DomSelectionNav.afterNode(ended);
        if (left != null) return new DomPoint(left.node(), left.raw() + s.length());
        if (prior != null) return EditParagraph.end(prior);
        return begun != null ? DomSelectionNav.beforeNode(begun) : line.point(in, true);
    }

    /** 後ろの塊と分かれる段落の、終わりの空白を消えない書き方にする。 */
    private void seal() {
        Item last = line.trailing();
        if (last != null) tree.replace((HtmlText) last.node(), last.raw(), last.rawEnd() - last.raw(), EditSpaces.HARD);
    }

    /** 段落の始めで割る点。 */
    private DomPoint opening() {
        return begun != null ? DomSelectionNav.beforeNode(begun) : line.opening(0);
    }

    // ---- リストから抜ける ----

    /**
     * 空の項目での Enter: 項目を 1 段外へ出す。ほかの項目の中のリストの最後の部分なら外のリストの項目に、でなければリストの外の段落になる。後ろの項目は
     * 同じ種類のリストのまま、その後ろに残る。
     */
    private void leaveList() {
        HtmlNode item = split.node(), list = item.parent(), outer = list.parent();
        boolean nested = "li".equals(outer.tag) && outer != root && endsWith(outer, list);
        DomPoint cut = tree.lift(DomSelectionNav.beforeNode(item), nested ? outer.parent() : outer);
        if (nested) {
            HtmlNode half = EditTree.childAt(cut);
            tree.insert(half, tree.element("br"), half.children().getFirst());
        } else {
            tree.insert(cut, empty(tree.element("div")));
        }
        HtmlNode rest = item.parent();
        tree.remove(item);
        for (HtmlNode c : rest.children()) if (!(c instanceof HtmlText)) return;
        tree.remove(rest);
    }

    private HtmlNode empty(HtmlNode block) {
        block.appendChild(tree.element("br"));
        return block;
    }

    /** 項目 {@code outer} の見える中身が、リスト {@code list} で終わるか。 */
    private static boolean endsWith(HtmlNode outer, HtmlNode list) {
        for (HtmlNode n = (HtmlNode) list.getNextSibling(); n != null; n = (HtmlNode) n.getNextSibling()) if (!EditParagraph.blank(n)) return false;
        return DomSelectionNav.isInside(outer, list);
    }
}
