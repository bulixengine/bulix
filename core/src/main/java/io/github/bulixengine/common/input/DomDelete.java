package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.HtmlText;
import io.github.bulixengine.core.dom.node.NodeType;
import org.jetbrains.annotations.Nullable;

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
        DomPoint[] r = EditText.editRange(host, sel);
        if (r == null) return false;
        if (!DomInputEvents.fireBeforeInput(host, sel, "deleteByCut", null, false, DomInputEvents.targetRange(host, r[0], r[1]))) {
            return false;
        }
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        deleteSelected(host, doc, sel, r);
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
        DomPoint[] r = EditText.editRange(host, sel);
        if (r == null) return false;
        if (!sel.isCollapsed()) {
            if (!DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, r[0], r[1]))) {
                return false;
            }
            history.recordBefore(EditHistory.DomEntry.capture(host, sel));
            deleteSelected(host, doc, sel, r);
            DomInputEvents.fireInput(host, sel, inputType, null, false);
            return true;
        }
        DomPoint s = r[0];
        HtmlNode atom = atomBeside(host, s, back);
        if (atom != null) return deleteAtom(host, doc, history, sel, atom, back, inputType);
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
        DomPoint[] r = EditText.editRange(host, sel);
        if (r == null) return false;
        if (!sel.isCollapsed()) {
            if (!DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, r[0], r[1]))) {
                return false;
            }
            history.recordBefore(EditHistory.DomEntry.capture(host, sel));
            deleteSelected(host, doc, sel, r);
            DomInputEvents.fireInput(host, sel, inputType, null, false);
            return true;
        }
        DomPoint s = r[0];
        HtmlNode atom = atomBeside(host, s, back);
        if (atom != null) return deleteAtom(host, doc, history, sel, atom, back, inputType);
        EditText flat = EditText.of(host);
        int cur = flat.offsetOf(s);
        int target = flat.stepWord(cur, back ? -1 : 1);
        if (target == cur) {
            DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, s, s));
            return true;
        }
        DomPoint lo = flat.pointAt(Math.min(cur, target), false);
        DomPoint hi = flat.caretAt(Math.max(cur, target));
        if (!DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, lo, hi))) {
            return false;
        }
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        DomPoint caret = deleteSpan(host, doc, lo, hi);
        sel.collapse(caret.node(), caret.offset());
        DomInputEvents.fireInput(host, sel, inputType, null, false);
        return true;
    }

    @Nullable
    private static DomPoint[] singleDeleteRange(HtmlNode host, DomPoint at, boolean back) {
        EditText flat = EditText.of(host);
        if (at.node().nodeType == NodeType.TEXT) {
            HtmlText t = (HtmlText) at.node();
            int off = at.offset();
            if (back && off > 0) {
                return new DomPoint[]{new DomPoint(t, TextEditing.step(t.getData(), off, -1)), new DomPoint(t, off)};
            }
            if (!back && off < flat.shownLength(t)) {
                return new DomPoint[]{new DomPoint(t, off), new DomPoint(t, TextEditing.step(t.getData(), off, 1))};
            }
        }
        // ブロックの本当の先頭／末尾でのみ兄弟ブロックを結合する
        HtmlNode block = DomSelectionNav.nearestBlock(host, at.node());
        if (block != host && isAtBlockEdge(block, at, back)) {
            if (back) {
                HtmlNode prev = prevSiblingBlock(block);
                if (prev != null && DomSelectionNav.editable(host, prev)) {
                    return new DomPoint[]{endInside(flat, prev), new DomPoint(block, 0)};
                }
            } else {
                HtmlNode next = nextSiblingBlock(block);
                if (next != null && DomSelectionNav.editable(host, next)) {
                    return new DomPoint[]{endInside(flat, block), new DomPoint(next, 0)};
                }
            }
        }
        // <br> や同じブロック内の隣接テキスト節
        int cur = flat.offsetOf(at);
        int target = flat.deleteStep(cur, back ? -1 : 1);
        if (target == cur) return null;
        int lo = Math.min(cur, target), hi = Math.max(cur, target);
        return new DomPoint[]{flat.pointAt(lo, false), flat.caretAt(hi)};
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

    private static DomPoint endInside(EditText flat, HtmlNode block) {
        HtmlNode cur = block;
        while (!cur.children().isEmpty()) {
            HtmlNode last = cur.children().get(cur.children().size() - 1);
            if (last instanceof HtmlText t) return new DomPoint(t, flat.shownLength(t));
            if (DomSelectionNav.isBr(last)) return DomSelectionNav.beforeNode(last);
            if (DomSelectionNav.isAtom(last)) return new DomPoint(cur, cur.children().size()); // 物の中へは入らない
            cur = last;
        }
        return new DomPoint(cur, cur.children().size());
    }

    /**
     * キャレット {@code at} のすぐ隣（{@code back} なら前）にある、1 つの物として消す節: 画像ほかの中身の無い要素・編集できない行内の要素・
     * 隣の行の {@code <hr>}（文字・{@code <br>}・ほかのブロックなら null）。
     */
    @Nullable
    private static HtmlNode atomBeside(HtmlNode host, DomPoint at, boolean back) {
        HtmlNode up, n; // これから見る節 n と、その親
        if (at.node() instanceof HtmlText t) {
            if (back ? at.offset() > 0 : at.offset() < t.getLength()) return null;
            up = t.parent();
            n = beside(t, back);
        } else {
            up = at.node();
            int i = back ? at.offset() - 1 : at.offset();
            n = i >= 0 && i < up.children().size() ? up.children().get(i) : null;
        }
        boolean crossed = false;
        while (true) {
            while (n == null) { // この親の中は終わり: 親の隣へ
                if (up == host) return null;
                crossed |= DomSelectionNav.isBlock(up);
                n = beside(up, back);
                up = up.parent();
            }
            if (n instanceof HtmlText t) {
                if (t.getLength() > 0 && !(crossed && t.getData().isBlank())) return null;
            } else if (n.nodeType == NodeType.ELEMENT) {
                if ("hr".equals(n.tag)) return n;
                if (crossed || DomSelectionNav.isBlock(n) || DomSelectionNav.isBr(n)) return null;
                if (n.children().isEmpty() || !DomSelectionNav.editable(host, n)) return n;
                up = n;
                n = n.children().get(back ? n.children().size() - 1 : 0);
                continue;
            }
            n = beside(n, back);
        }
    }

    @Nullable
    private static HtmlNode beside(HtmlNode n, boolean back) {
        return (HtmlNode) (back ? n.getPreviousSibling() : n.getNextSibling());
    }

    private static boolean deleteAtom(HtmlNode host, HtmlDocument doc, EditHistory history, HtmlSelection sel, HtmlNode atom, boolean back, String inputType) {
        DomPoint before = DomSelectionNav.beforeNode(atom), after = new DomPoint(before.node(), before.offset() + 1);
        if (!DomInputEvents.fireBeforeInput(host, sel, inputType, null, false, DomInputEvents.targetRange(host, before, after))) return false;
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        EditText was = EditText.of(host);
        int at = was.offsetOf(DomSelectionNav.startPoint(sel)), rest = was.text().length() - at;
        deleteSpan(host, doc, before, after);
        EditText now = EditText.of(host);
        DomPoint caret = now.caretAt(back ? now.text().length() - rest : at); // 消した物と反対の側にある中身は変わらない
        sel.collapse(caret.node(), caret.offset());
        DomInputEvents.fireInput(host, sel, inputType, null, false);
        return true;
    }

    /** 選択の範囲 {@code r}（{@link EditText#editRange}）を消し、選択をそこへ畳む。 */
    static void deleteSelected(HtmlNode host, HtmlDocument doc, HtmlSelection sel, DomPoint[] r) {
        DomPoint at = DomSelectionNav.compare(r[0], r[1]) == 0 ? r[0] : deleteSpan(host, doc, r[0], r[1]);
        sel.collapse(at.node(), at.offset());
    }

    /** 2 点 {@code s..e} の間を削除し、ブロックを跨ぐ場合は後ろの行を前の行へつなぐ（{@link DomSpanDelete}）。削除した後のキャレットを返す。 */
    static DomPoint deleteSpan(HtmlNode host, HtmlDocument doc, DomPoint s, DomPoint e) {
        return DomSelectionNav.compare(s, e) > 0 ? DomSpanDelete.delete(host, doc, e, s) : DomSpanDelete.delete(host, doc, s, e);
    }

    static void protectLeadingSpace(HtmlText node) {
        String s = node.getData();
        if (!s.isEmpty() && s.charAt(0) == ' ') {
            node.replaceData(0, 1, "\u00A0");
        }
    }
}
