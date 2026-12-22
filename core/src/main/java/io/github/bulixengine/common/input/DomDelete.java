package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.common.input.DomSelectionNav.Flattened;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.HtmlText;
import io.github.bulixengine.core.dom.node.NodeType;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code contenteditable} の編集の根に対する削除・切り取り・ブロック結合の部品（M6f-3E）。
 *
 * <p>{@link DomMutations} から削除の規則を分離し、両者で {@code beforeinput} → 履歴 → DOM 更新 → {@code input} の
 * 順序を共有する。</p>
 */
final class DomDelete {
    private DomDelete() {}

    static boolean deleteBackward(HtmlNode host, EditHistory history) {
        return deleteSingle(host, history, true, "deleteContentBackward");
    }

    static boolean deleteForward(HtmlNode host, EditHistory history) {
        return deleteSingle(host, history, false, "deleteContentForward");
    }

    static boolean deleteWordBackward(HtmlNode host, EditHistory history) {
        return deleteWord(host, history, true);
    }

    static boolean deleteWordForward(HtmlNode host, EditHistory history) {
        return deleteWord(host, history, false);
    }

    static boolean cut(HtmlNode host, EditHistory history) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        if (sel == null || sel.isCollapsed()) return false;
        DomPoint s = DomSelectionNav.startPoint(sel);
        DomPoint e = DomSelectionNav.endPoint(sel);
        if (!DomInputEvents.fireBeforeInput(host, sel, "deleteByCut", null, false, DomInputEvents.targetRange(host, s, e))) {
            return false;
        }
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        DomPoint caret = deleteSpan(host, doc, s, e);
        sel.collapse(caret.node(), caret.offset());
        DomInputEvents.fireInput(host, sel, "deleteByCut", null, false);
        return true;
    }

    /** ドラッグ移動による元範囲の削除（{@code beforeinput("deleteByDrag")} → 履歴 → DOM → {@code input}。M6f-3F）。 */
    static boolean deleteByDrag(HtmlNode host, EditHistory history, DomPoint s, DomPoint e) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        HtmlSelection sel = DomInputEvents.ensureSelection(host, doc);
        if (DomSelectionNav.compare(s, e) == 0) return false;
        if (!DomInputEvents.fireBeforeInput(host, sel, "deleteByDrag", null, false, DomInputEvents.targetRange(host, s, e))) {
            return false;
        }
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        DomPoint caret = deleteSpan(host, doc, s, e);
        sel.collapse(caret.node(), caret.offset());
        DomInputEvents.fireInput(host, sel, "deleteByDrag", null, false);
        return true;
    }

    private static boolean deleteSingle(HtmlNode host, EditHistory history, boolean back, String inputType) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        HtmlSelection sel = DomInputEvents.ensureSelection(host, doc);
        DomPoint s = DomSelectionNav.startPoint(sel);
        DomPoint e = DomSelectionNav.endPoint(sel);
        if (!sel.isCollapsed()) {
            if (!DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, s, e))) {
                return false;
            }
            history.recordBefore(EditHistory.DomEntry.capture(host, sel));
            DomPoint caret = deleteSpan(host, doc, s, e);
            sel.collapse(caret.node(), caret.offset());
            DomInputEvents.fireInput(host, sel, inputType, null, false);
            return true;
        }
        DomPoint[] range = singleDeleteRange(host, s, back);
        if (range == null) {
            // 境界で消すものが無くても beforeinput は送る（input は送らない。Chrome 実測）
            DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, s, s));
            return true;
        }
        if (!DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, range[0], range[1]))) {
            return false;
        }
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        DomPoint caret = deleteSpan(host, doc, range[0], range[1]);
        sel.collapse(caret.node(), caret.offset());
        DomInputEvents.fireInput(host, sel, inputType, null, false);
        return true;
    }

    private static boolean deleteWord(HtmlNode host, EditHistory history, boolean back) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        HtmlSelection sel = DomInputEvents.ensureSelection(host, doc);
        String inputType = back ? "deleteWordBackward" : "deleteWordForward";
        DomPoint s = DomSelectionNav.startPoint(sel);
        DomPoint e = DomSelectionNav.endPoint(sel);
        if (!sel.isCollapsed()) {
            if (!DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, s, e))) {
                return false;
            }
            history.recordBefore(EditHistory.DomEntry.capture(host, sel));
            DomPoint caret = deleteSpan(host, doc, s, e);
            sel.collapse(caret.node(), caret.offset());
            DomInputEvents.fireInput(host, sel, inputType, null, false);
            return true;
        }
        Flattened flat = DomSelectionNav.flatten(host, sel);
        int cur = flat.flatOffsetOf(host, s);
        int target = back ? TextEditing.wordStart(flat.text(), cur) : wordDeleteForwardEnd(flat.text(), cur);
        if (target == cur) {
            DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, s, s));
            return true;
        }
        DomPoint lo = flat.pointAt(host, Math.min(cur, target), false);
        DomPoint hi = flat.pointAt(host, Math.max(cur, target), true);
        if (!DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, lo, hi))) {
            return false;
        }
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        DomPoint caret = deleteSpan(host, doc, lo, hi);
        if (!EditableDom.isPlaintextOnly(host) && caret.node().nodeType == NodeType.TEXT) {
            protectTrailingSpace((HtmlText) caret.node());
        }
        sel.collapse(caret.node(), caret.offset());
        DomInputEvents.fireInput(host, sel, inputType, null, false);
        return true;
    }

    /** Ctrl+Delete（Windows Chrome）: 語に加えて直後の同じ行の空白まで消す。 */
    private static int wordDeleteForwardEnd(String text, int at) {
        int i = TextEditing.wordEnd(text, at);
        while (i < text.length() && (text.charAt(i) == ' ' || text.charAt(i) == '\t')) i++;
        return i;
    }

    @Nullable
    private static DomPoint[] singleDeleteRange(HtmlNode host, DomPoint at, boolean back) {
        if (at.node().nodeType == NodeType.TEXT) {
            HtmlText t = (HtmlText) at.node();
            int off = at.offset();
            if (back && off > 0) {
                return new DomPoint[]{new DomPoint(t, TextEditing.step(t.getData(), off, -1)), new DomPoint(t, off)};
            }
            if (!back && off < t.getLength()) {
                return new DomPoint[]{new DomPoint(t, off), new DomPoint(t, TextEditing.step(t.getData(), off, 1))};
            }
        }
        // ブロックの本当の先頭／末尾でのみ兄弟ブロックを結合する
        HtmlNode block = DomSelectionNav.nearestBlock(host, at.node());
        if (block != host && isAtBlockEdge(block, at, back)) {
            if (back) {
                HtmlNode prev = prevSiblingBlock(block);
                if (prev != null) {
                    return new DomPoint[]{endInside(prev), new DomPoint(block, 0)};
                }
            } else {
                HtmlNode next = nextSiblingBlock(block);
                if (next != null) {
                    return new DomPoint[]{endInside(block), new DomPoint(next, 0)};
                }
            }
        }
        // <br> や同じブロック内の隣接テキスト節
        Flattened flat = DomSelectionNav.flatten(host, null);
        int cur = flat.flatOffsetOf(host, at);
        int target = TextEditing.step(flat.text(), cur, back ? -1 : 1);
        if (target == cur) return null;
        int lo = Math.min(cur, target), hi = Math.max(cur, target);
        return new DomPoint[]{flat.pointAt(host, lo, false), flat.pointAt(host, hi, true)};
    }

    /** {@code at} が {@code block} の先頭（{@code back == true}）または末尾（{@code back == false}）にあるか。 */
    private static boolean isAtBlockEdge(HtmlNode block, DomPoint at, boolean back) {
        if (at.node() == block) {
            return back ? at.offset() == 0 : at.offset() == block.children().size();
        }
        if (at.node() instanceof HtmlText t) {
            int off = at.offset();
            if (back && off != 0) return false;
            if (!back && off != t.getLength()) return false;
        } else {
            if (back && at.offset() != 0) return false;
            if (!back && at.offset() != at.node().children().size()) return false;
        }
        HtmlNode cur = at.node();
        while (cur != null && cur != block) {
            HtmlNode parent = cur.parent();
            if (parent == null) return false;
            int idx = parent.children().indexOf(cur);
            if (back ? idx != 0 : idx != parent.children().size() - 1) return false;
            cur = parent;
        }
        return cur == block;
    }

    @Nullable
    private static HtmlNode prevSiblingBlock(HtmlNode block) {
        HtmlNode parent = block.parent();
        if (parent == null) return null;
        int idx = parent.children().indexOf(block);
        return idx > 0 && DomSelectionNav.isBlock(parent.children().get(idx - 1)) ? parent.children().get(idx - 1) : null;
    }

    @Nullable
    private static HtmlNode nextSiblingBlock(HtmlNode block) {
        HtmlNode parent = block.parent();
        if (parent == null) return null;
        int idx = parent.children().indexOf(block);
        return idx >= 0 && idx + 1 < parent.children().size() && DomSelectionNav.isBlock(parent.children().get(idx + 1))
                ? parent.children().get(idx + 1) : null;
    }

    private static DomPoint endInside(HtmlNode block) {
        HtmlNode cur = block;
        while (!cur.children().isEmpty()) {
            HtmlNode last = cur.children().get(cur.children().size() - 1);
            if (last instanceof HtmlText t) return new DomPoint(t, t.getLength());
            if (DomSelectionNav.isBr(last)) return DomSelectionNav.beforeNode(last);
            cur = last;
        }
        return new DomPoint(cur, cur.children().size());
    }

    /** 2 点 {@code s..e} の間を削除し、ブロックを跨ぐ場合は後ろのブロックを前のブロックへ結合する。 */
    static DomPoint deleteSpan(HtmlNode host, HtmlDocument doc, DomPoint s, DomPoint e) {
        if (DomSelectionNav.compare(s, e) > 0) {
            DomPoint tmp = s;
            s = e;
            e = tmp;
        }
        if (s.node() == e.node() && s.node().nodeType == NodeType.TEXT) {
            HtmlText t = (HtmlText) s.node();
            t.replaceData(s.offset(), e.offset() - s.offset(), "");
            return new DomPoint(t, s.offset());
        }
        HtmlNode startBlock = DomSelectionNav.nearestBlock(host, s.node());
        HtmlNode endBlock = DomSelectionNav.nearestBlock(host, e.node());

        if (startBlock != endBlock && startBlock != host && endBlock != host
                && startBlock.parent() == endBlock.parent()) {
            return deleteAcrossBlocks(startBlock, endBlock, s, e);
        }

        // 同じブロック内（インライン要素を跨ぐ削除: <b>foo</b><i>bar</i> -> <b>f</b><i>r</i>）
        HtmlNode startNode = s.node();
        int startOff = s.offset();
        HtmlNode endNode = e.node();
        int endOff = e.offset();
        if (startNode instanceof HtmlText st) {
            st.replaceData(startOff, st.getLength() - startOff, "");
        }
        if (endNode.nodeType == NodeType.TEXT && endNode != startNode) {
            HtmlText et = (HtmlText) endNode;
            et.replaceData(0, endOff, "");
        }
        removeNodesBetween(host, startNode, endNode);
        return new DomPoint(startNode, startOff);
    }

    private static DomPoint deleteAcrossBlocks(HtmlNode startBlock, HtmlNode endBlock, DomPoint s, DomPoint e) {
        HtmlNode parent = startBlock.parent();
        int sIdx = parent.children().indexOf(startBlock);
        int eIdx = parent.children().indexOf(endBlock);
        for (int i = eIdx - 1; i > sIdx; i--) {
            parent.removeChild(parent.children().get(i));
        }
        HtmlNode sNode = s.node();
        int sOff = s.offset();
        if (sNode instanceof HtmlText st) {
            st.replaceData(sOff, st.getLength() - sOff, "");
        }
        trimTrailingAfter(startBlock, sNode);
        HtmlNode eNode = e.node();
        int eOff = e.offset();
        if (eNode.nodeType == NodeType.TEXT) {
            HtmlText et = (HtmlText) eNode;
            et.replaceData(0, eOff, "");
        }
        trimLeadingBefore(endBlock, eNode);
        List<HtmlNode> move = new ArrayList<>(endBlock.children());
        for (HtmlNode child : move) {
            endBlock.removeChild(child);
            if (child instanceof HtmlText ct && !startBlock.children().isEmpty()
                    && startBlock.children().get(startBlock.children().size() - 1) instanceof HtmlText tail) {
                int caretAt = tail.getLength();
                tail.replaceData(caretAt, 0, ct.getData());
                if (sNode == tail && sOff > caretAt) sOff = caretAt;
            } else {
                startBlock.appendChild(child);
            }
        }
        parent.removeChild(endBlock);
        if (sNode instanceof HtmlText st && DomSelectionNav.isInside(startBlock, sNode)) {
            return new DomPoint(st, Math.min(sOff, st.getLength()));
        }
        return endInside(startBlock);
    }

    private static void trimTrailingAfter(HtmlNode block, HtmlNode keep) {
        if (keep == block) return;
        HtmlNode cur = keep;
        while (cur != null && cur != block) {
            HtmlNode p = cur.parent();
            if (p == null) break;
            int idx = p.children().indexOf(cur);
            while (p.children().size() > idx + 1) {
                p.removeChild(p.children().get(p.children().size() - 1));
            }
            cur = p;
        }
    }

    private static void trimLeadingBefore(HtmlNode block, HtmlNode keep) {
        if (keep == block) return;
        HtmlNode cur = keep;
        while (cur != null && cur != block) {
            HtmlNode p = cur.parent();
            if (p == null) break;
            int idx = p.children().indexOf(cur);
            for (int i = idx - 1; i >= 0; i--) {
                p.removeChild(p.children().get(i));
            }
            cur = p;
        }
    }

    private static void removeNodesBetween(HtmlNode host, HtmlNode start, HtmlNode end) {
        List<HtmlNode> all = new ArrayList<>();
        collectPreorder(host, all);
        boolean inside = false;
        List<HtmlNode> toRemove = new ArrayList<>();
        for (HtmlNode n : all) {
            if (n == start) { inside = true; continue; }
            if (n == end) break;
            if (!inside || n == host) continue;
            if (DomSelectionNav.isAncestor(n, end)) continue;
            if (n.nodeType == NodeType.TEXT && !DomSelectionNav.isAncestor(n, start)) {
                toRemove.add(n);
            } else if (DomSelectionNav.isBr(n)) {
                toRemove.add(n);
            }
        }
        for (HtmlNode n : toRemove) {
            if (n.parent() != null) n.parent().removeChild(n);
        }
    }

    private static void collectPreorder(HtmlNode node, List<HtmlNode> out) {
        out.add(node);
        for (HtmlNode c : node.children()) collectPreorder(c, out);
    }

    static void protectTrailingSpace(HtmlText node) {
        String s = node.getData();
        if (!s.isEmpty() && s.charAt(s.length() - 1) == ' ') {
            node.replaceData(s.length() - 1, 1, "\u00A0");
        }
    }

    static void protectLeadingSpace(HtmlText node) {
        String s = node.getData();
        if (!s.isEmpty() && s.charAt(0) == ' ') {
            node.replaceData(0, 1, "\u00A0");
        }
    }
}
