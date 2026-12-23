package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlText;
import io.github.bulixengine.core.dom.node.NodeType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * 編集の根の中の範囲の削除 1 回（M6f-11。Chrome の実測表 {@code contenteditable/chrome-navigation.txt} に合わせる）。
 *
 * <ol>
 *   <li>範囲の中身を外す（端の文字の節は残りを残す）。</li>
 *   <li>行をまたいだら、終わりの行の残りを始めの行へつなぎ、空になったブロックを外す。始めの行が編集の根の直の行で空になったなら、つながずに
 *       終わりのブロックを残す。</li>
 *   <li>行が空になったら、キャレットを置ける {@code <br>} を置く。残ったのが属性の無い {@code div} 1 つだけなら、その {@code div} も外す。</li>
 * </ol>
 */
final class DomSpanDelete {
    private final HtmlNode host;
    private final HtmlDocument doc;
    private final DomPoint s, e;
    private boolean inside, done;
    private final List<HtmlNode> removed = new ArrayList<>();

    private DomSpanDelete(HtmlNode host, HtmlDocument doc, DomPoint s, DomPoint e) {
        this.host = host;
        this.doc = doc;
        this.s = s;
        this.e = e;
    }

    /** {@code s..e}（文書順）を外し、キャレットの境界点を返す。 */
    static DomPoint delete(HtmlNode host, HtmlDocument doc, DomPoint s, DomPoint e) {
        if (s.node() == e.node() && s.node() instanceof HtmlText t && s.offset() > 0 && e.offset() < t.getLength()) {
            t.replaceData(s.offset(), e.offset() - s.offset(), ""); // 1 つの節の途中だけ: 行の形は変わらない
            return s;
        }
        return new DomSpanDelete(host, doc, s, e).run();
    }

    private DomPoint run() {
        EditText before = EditText.of(host);
        int from = before.offsetOf(s), to = before.offsetOf(e);
        DomPoint first = before.pointAt(from, false), last = before.caretAt(to); // 端が要素の境目でも、行の中の点で考える
        HtmlNode startBlock = DomSelectionNav.nearestBlock(host, first.node());
        HtmlNode endBlock = DomSelectionNav.nearestBlock(host, last.node());
        boolean acrossBlocks = from < to && startBlock != endBlock;
        boolean startsLine = before.lineStart(from) == from;
        boolean endsOnEmptyLine = to > from && before.isEmptyLineHolderAt(to);
        List<HtmlNode> head = childrenThrough(startBlock, first);
        List<HtmlNode> tail = acrossBlocks ? lineFrom(endBlock, e.node() == endBlock ? e : last) : List.of(); // 要素の点なら、すぐ後ろの文字でない物から

        collect(host);
        trim();
        HtmlNode keep = anchor(startBlock, head);
        boolean joined = true;
        if (acrossBlocks) {
            tail = tail.stream().filter(n -> n.parent() != null && !isEmptyText(n) && !removed.contains(n)).toList();
            if (startBlock == host && startsLine && tail.stream().anyMatch(n -> !DomSelectionNav.isBr(n))) {
                joined = false; // 根の直の行が無くなった: 終わりのブロックをそのまま残す
            } else {
                moveAfter(startBlock, keep, tail, startsLine);
            }
        }
        for (HtmlNode n : removed) detach(n, startBlock);
        if (joined && endBlock != startBlock) removeIfEmpty(endBlock, startBlock);
        if (joined && acrossBlocks) keepNextLine(startBlock, head, tail);
        if (joined) {
            keep = anchor(startBlock, head);
            joinText(keep);
            if (!before.isWholeRule(from, to) && lineNeedsHolder(startBlock, keep, first)) {
                startBlock.insertBefore((HtmlNode) doc.createElement("br"), after(startBlock, keep));
                if (!endsOnEmptyLine) unwrap(startBlock);
            }
        }
        DomPoint caret = EditText.of(host).caretAt(from);
        if (!EditableDom.isPlaintextOnly(host) && caret.node() instanceof HtmlText t && !EditText.preservesSpace(t)) protectSpaces(t, caret.offset());
        return caret;
    }

    // ---- 範囲の中身 ----

    /** 範囲に丸ごと入る節を {@link #removed} へ集める（子を持つ要素は中の節だけ。空になれば後で外れる）。 */
    private void collect(HtmlNode node) {
        List<HtmlNode> children = node.children();
        for (int i = 0; i <= children.size() && !done; i++) {
            if (node == s.node() && i == s.offset()) inside = true;
            if (node == e.node() && i == e.offset()) {
                done = true;
                return;
            }
            if (i == children.size()) return;
            HtmlNode child = children.get(i);
            if (child.nodeType == NodeType.TEXT) {
                if (child == e.node()) done = true;
                else if (child == s.node()) inside = true;
                else if (inside) removed.add(child);
            } else if (child.children().isEmpty() || !EditableDom.isContentEditable(child)) {
                if (inside && child != e.node()) removed.add(child);
                if (child == s.node()) inside = true;
                if (child == e.node()) done = true;
            } else {
                collect(child);
            }
        }
    }

    /** 端の文字の節から範囲の分を消す（空になった節も外す）。 */
    private void trim() {
        if (s.node() instanceof HtmlText t) {
            int end = e.node() == t ? e.offset() : t.getLength();
            if (end > s.offset()) t.replaceData(s.offset(), end - s.offset(), "");
            if (t.getLength() == 0) removed.add(t);
        }
        if (e.node() instanceof HtmlText t && t != s.node()) {
            if (e.offset() > 0) t.replaceData(0, e.offset(), "");
            if (t.getLength() == 0) removed.add(t);
        }
    }

    /** 節を外し、空になった祖先も外す（始めの行のブロックと編集の根は残す）。 */
    private void detach(HtmlNode n, HtmlNode startBlock) {
        HtmlNode p = n.parent();
        if (p == null) return;
        p.removeChild(n);
        removeIfEmpty(p, startBlock);
    }

    private void removeIfEmpty(HtmlNode n, HtmlNode startBlock) {
        for (HtmlNode p = n; p != null && p != host && p != startBlock && p.children().isEmpty(); ) {
            HtmlNode up = p.parent();
            if (up == null) return;
            up.removeChild(p);
            p = up;
        }
    }

    // ---- 行をつなぐ ----

    /** {@code block} の子のうち、点 {@code pt} を含む（要素の点ならその手前の）子まで。 */
    private static List<HtmlNode> childrenThrough(HtmlNode block, DomPoint pt) {
        if (pt.node() == block) return List.copyOf(block.children().subList(0, Math.min(pt.offset(), block.children().size())));
        return List.copyOf(block.children().subList(0, block.children().indexOf(childOf(block, pt.node())) + 1));
    }

    /** {@code block} の子のうち、点 {@code pt} から行の終わり（次のブロックの手前か、行を終える {@code <br>}）まで。 */
    private static List<HtmlNode> lineFrom(HtmlNode block, DomPoint pt) {
        List<HtmlNode> children = block.children(), line = new ArrayList<>();
        for (int i = pt.node() == block ? pt.offset() : children.indexOf(childOf(block, pt.node())); i < children.size(); i++) {
            if (DomSelectionNav.isBlock(children.get(i))) break;
            line.add(children.get(i));
            if (DomSelectionNav.isBr(children.get(i))) break;
        }
        return line;
    }

    private static HtmlNode childOf(HtmlNode ancestor, HtmlNode node) {
        HtmlNode n = node;
        while (n.parent() != ancestor) n = n.parent();
        return n;
    }

    /** {@code head} のうち残っている最後の子（つなぐ・置く場所の手前。無ければ null で、ブロックの先頭）。 */
    @Nullable
    private HtmlNode anchor(HtmlNode block, List<HtmlNode> head) {
        for (int i = head.size() - 1; i >= 0; i--) {
            HtmlNode n = head.get(i);
            if (n.parent() == block && !removed.contains(n)) return n;
        }
        return null;
    }

    @Nullable
    private static HtmlNode after(HtmlNode block, @Nullable HtmlNode keep) {
        return keep != null ? (HtmlNode) keep.getNextSibling() : block.children().isEmpty() ? null : block.children().getFirst();
    }

    private void moveAfter(HtmlNode block, @Nullable HtmlNode keep, List<HtmlNode> tail, boolean startsLine) {
        HtmlNode ref = after(block, keep);
        for (HtmlNode n : tail) {
            n.parent().removeChild(n);
            // 行を終える <br> は、中身のある行へは移さない（つないだ行はブロックの端で終わる）
            if (!DomSelectionNav.isBr(n) || startsLine && tail.size() == 1) block.insertBefore(n, ref);
        }
    }

    /** つないだ行（{@code head} と {@code tail}）の後ろに別の行が直に続くなら（間にあったブロックの端が無くなった）、境目の {@code <br>} を置く。 */
    private void keepNextLine(HtmlNode block, List<HtmlNode> head, List<HtmlNode> tail) {
        HtmlNode moved = anchor(block, tail);
        if (DomSelectionNav.isBr(moved)) return; // 移した空の行の置き場が、そのまま行を割る
        HtmlNode next = after(block, moved != null ? moved : anchor(block, head)), n = next;
        while (n != null && n instanceof HtmlText t && t.getData().isBlank() && !EditText.preservesSpace(t)) n = (HtmlNode) n.getNextSibling();
        if (n == null || DomSelectionNav.isBlock(n)) return;
        block.insertBefore((HtmlNode) doc.createElement("br"), next);
    }

    private static void joinText(@Nullable HtmlNode keep) {
        if (keep instanceof HtmlText a && a.getNextSibling() instanceof HtmlText b) {
            a.replaceData(a.getLength(), 0, b.getData());
            b.parent().removeChild(b);
        }
    }

    // ---- 空の行 ----

    /** {@code keep} の後ろの行が空で、キャレットを置く物が無いか。 */
    private static boolean lineNeedsHolder(HtmlNode block, @Nullable HtmlNode keep, DomPoint at) {
        HtmlNode next = after(block, keep);
        while (next != null && isEmptyText(next)) next = (HtmlNode) next.getNextSibling();
        if (next != null && !DomSelectionNav.isBlock(next)) return false;
        return keep == null || DomSelectionNav.isBlock(keep) || DomSelectionNav.isBr(keep)
                || keep instanceof HtmlText t && t.getData().endsWith("\n") && (at.node() != t || at.offset() == t.getLength()) && EditText.preservesSpace(t);
    }

    private static boolean isEmptyText(HtmlNode n) {
        return n instanceof HtmlText t && t.getLength() == 0;
    }

    /** 空の行だけになった、属性の無い {@code div} を外す（親にほかの中身が無い間、外側へ続ける）。 */
    private void unwrap(HtmlNode block) {
        HtmlNode b = block;
        while (b != host && "div".equals(b.tag) && !b.hasAttributes() && b.children().size() == 1 && onlyContent(b)) {
            HtmlNode br = b.children().getFirst(), up = b.parent();
            b.removeChild(br);
            up.insertBefore(br, b);
            up.removeChild(b);
            for (HtmlNode n : List.copyOf(up.children())) if (n != br) up.removeChild(n); // 残りは字下げの空白だけ
            b = up;
        }
    }

    private static boolean onlyContent(HtmlNode n) {
        for (HtmlNode c : n.parent().children()) {
            if (c != n && !(c instanceof HtmlText t && t.getData().isBlank())) return false;
        }
        return true;
    }

    /** 行の端に来てまとめられる空白を、改行しない空白にして残す。 */
    private void protectSpaces(HtmlText t, int at) {
        EditText now = EditText.of(host);
        int flat = now.offsetOf(new DomPoint(t, at));
        String d = t.getData();
        if (at < d.length() && d.charAt(at) == ' ' && now.lineStart(flat) == flat) t.replaceData(at, 1, "\u00A0");
        if (at > 0 && d.charAt(at - 1) == ' ' && (now.lineEnd(flat) == flat || at < d.length() && d.charAt(at) == ' ')) t.replaceData(at - 1, 1, "\u00A0");
    }
}
