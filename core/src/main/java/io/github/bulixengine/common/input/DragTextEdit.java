package io.github.bulixengine.common.input;

import io.github.bulixengine.common.view.EngineView;
import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import org.jetbrains.annotations.Nullable;

/**
 * 入力欄（{@code <input>}/{@code <textarea>}）と {@code contenteditable}（M6f-3E）の間で
 * ドラッグ＆ドロップによる文字移動・コピーを行う部品（M6f-3F）。
 *
 * <p>すべての変更は既存の {@code beforeinput}（{@code insertFromDrop} / {@code deleteByDrag}）→ 履歴 → DOM/値 → {@code input}
 * の順を使う。</p>
 */
final class DragTextEdit {
    private DragTextEdit() {}

    /** ドラッグ元の選択文字と、元の編集対象での範囲。 */
    record SourceSelection(String text, @Nullable HtmlNode owner, boolean isTextField,
                           int fieldStart, int fieldEnd,
                           @Nullable DomPoint domStart, @Nullable DomPoint domEnd) {
        boolean isEditableSource() {
            return owner != null && (isTextField ? fieldEnd > fieldStart : domStart != null && domEnd != null);
        }
    }

    /** 編集可能なドロップ先（書込可能な入力欄または {@code contenteditable} の編集の根）。無ければ null。 */
    @Nullable
    static HtmlNode editableDropTarget(@Nullable HtmlNode node) {
        if (node == null) return null;
        if (TextEditController.isTextField(node)) {
            return node.hasAttribute("readonly") || node.hasAttribute("disabled") ? null : node;
        }
        if (EditableDom.isContentEditable(node)) {
            return editingHostOf(node);
        }
        return null;
    }

    /** {@code node} が属する編集の根（editing host）。 */
    @Nullable
    static HtmlNode editingHostOf(@Nullable HtmlNode node) {
        for (HtmlNode cur = node; cur != null; cur = cur.parent()) {
            if (EditableDom.isEditingHost(cur)) return cur;
        }
        return null;
    }

    /** 押下した点が既存の非折りたたみ選択の上にあるか調べ、ドラッグ候補の {@link SourceSelection} を返す。 */
    @Nullable
    static SourceSelection selectionAtPress(EngineView view, TextEditController edit,
                                              @Nullable HtmlNode pressed, double x, double y) {
        if (pressed == null) return null;
        if (TextEditController.isTextField(pressed)) {
            TextEditing.State st = edit.state(pressed);
            String val = TextEditController.valueOf(pressed);
            st.clampTo(val);
            if (!st.hasSelection()) return null;
            int at = edit.caretAt(pressed, x, y);
            if (at >= st.start() && at <= st.end()) {
                return new SourceSelection(st.selected(val), pressed, true, st.start(), st.end(), null, null);
            }
            return null;
        }
        HtmlNode host = editingHostOf(pressed);
        if (host != null && host.getOwnerDocument() instanceof HtmlDocument doc) {
            HtmlSelection sel = DomSelectionNav.selectionInside(host);
            if (sel == null || sel.isCollapsed()) return null;
            DomPoint pt = DomCaretGeometry.pointToDom(view, host, x, y);
            if (pt == null) return null;
            DomPoint s = DomSelectionNav.startPoint(sel);
            DomPoint e = DomSelectionNav.endPoint(sel);
            if (DomSelectionNav.compare(pt, s) >= 0 && DomSelectionNav.compare(pt, e) <= 0) {
                String text = DomSelectionNav.flatten(host, sel).selectedText();
                if (!text.isEmpty()) {
                    return new SourceSelection(text, host, false, 0, 0, s, e);
                }
            }
        }
        return null;
    }

    /**
     * 編集可能な対象へドロップを実行する。{@code dropEffect} が {@code "move"} かつ {@code source} が編集元なら
     * {@code deleteByDrag} と {@code insertFromDrop} の両方を行う。
     */
    static boolean performDrop(EngineView view, TextEditController edit, InputFocus focus,
                               HtmlNode targetHost, double x, double y,
                               String text, String dropEffect, @Nullable SourceSelection source) {
        if (text == null || text.isEmpty()) return false;
        boolean move = "move".equals(dropEffect) && source != null && source.isEditableSource()
                && !source.owner().hasAttribute("readonly") && !source.owner().hasAttribute("disabled");
        boolean targetIsField = TextEditController.isTextField(targetHost);

        if (move && source.owner() == targetHost) {
            if (targetIsField) return moveWithinField(edit, targetHost, x, y, text, source);
            return moveWithinDom(view, edit, targetHost, x, y, text, source);
        }

        // 別対象間（またはコピー）: まずドロップ先へ insertFromDrop
        focus.focus(targetHost, false);
        boolean inserted = targetIsField
                ? insertIntoField(edit, targetHost, x, y, text)
                : insertIntoDom(view, edit, targetHost, x, y, text);
        if (!inserted) return false;

        if (move) {
            deleteFromSource(edit, source);
        }
        return true;
    }

    private static boolean moveWithinField(TextEditController edit, HtmlNode field,
                                           double x, double y, String text, SourceSelection source) {
        int dropAt = edit.caretAt(field, x, y);
        if (dropAt < 0) dropAt = TextEditController.valueOf(field).length();
        int s = source.fieldStart(), e = source.fieldEnd();
        if (dropAt >= s && dropAt <= e) return false; // 自分の選択範囲の中への移動は何もしない
        if (!edit.deleteRange(field, s, e, "deleteByDrag")) return false;
        int adjusted = dropAt > e ? dropAt - (e - s) : dropAt;
        return edit.insertAt(field, adjusted, text, "insertFromDrop");
    }

    private static boolean moveWithinDom(EngineView view, TextEditController edit, HtmlNode host,
                                         double x, double y, String text, SourceSelection source) {
        DomPoint dropPt = DomCaretGeometry.pointToDom(view, host, x, y);
        if (dropPt == null) dropPt = DomSelectionNav.edgePoint(host, true);
        DomPoint s = source.domStart(), e = source.domEnd();
        if (DomSelectionNav.compare(dropPt, s) >= 0 && DomSelectionNav.compare(dropPt, e) <= 0) {
            return false;
        }
        int flatDrop = DomSelectionNav.flatten(host, null).flatOffsetOf(host, dropPt);
        int flatEnd = DomSelectionNav.flatten(host, null).flatOffsetOf(host, e);
        int flatStart = DomSelectionNav.flatten(host, null).flatOffsetOf(host, s);
        if (!DomDelete.deleteByDrag(host, edit.historyOf(host), s, e)) return false;
        int adjusted = flatDrop > flatEnd ? flatDrop - (flatEnd - flatStart) : flatDrop;
        DomPoint afterPt = DomSelectionNav.flatten(host, null).pointAt(host, Math.max(0, adjusted), false);
        boolean ok = DomMutations.insertFromDrop(host, edit.historyOf(host), afterPt, text);
        if (ok) edit.notifyMutation(host);
        return ok;
    }

    private static boolean insertIntoField(TextEditController edit, HtmlNode field, double x, double y, String text) {
        int at = edit.caretAt(field, x, y);
        if (at < 0) at = TextEditController.valueOf(field).length();
        return edit.insertAt(field, at, text, "insertFromDrop");
    }

    private static boolean insertIntoDom(EngineView view, TextEditController edit, HtmlNode host, double x, double y, String text) {
        DomPoint at = DomCaretGeometry.pointToDom(view, host, x, y);
        if (at == null) at = DomSelectionNav.edgePoint(host, true);
        boolean ok = DomMutations.insertFromDrop(host, edit.historyOf(host), at, text);
        if (ok) edit.notifyMutation(host);
        return ok;
    }

    private static void deleteFromSource(TextEditController edit, SourceSelection source) {
        HtmlNode owner = source.owner();
        if (owner == null) return;
        if (source.isTextField()) {
            edit.deleteRange(owner, source.fieldStart(), source.fieldEnd(), "deleteByDrag");
        } else if (source.domStart() != null && source.domEnd() != null) {
            if (DomDelete.deleteByDrag(owner, edit.historyOf(owner), source.domStart(), source.domEnd())) {
                edit.notifyMutation(owner);
            }
        }
    }
}
