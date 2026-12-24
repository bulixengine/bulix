package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.TargetEditor.SourceSelection;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlNode;
import org.jetbrains.annotations.Nullable;

/**
 * 編集の対象（入力欄と {@code contenteditable} の編集の根）の間の、ドラッグ＆ドロップによる文字の移動とコピー（M6f-3F）。位置はどちらの種類でも
 * 文字の添字なので、手順は 1 つだけ。移動（{@code deleteByDrag} と {@code insertFromDrop} の 2 つの編集）は、履歴の 1 つの操作になる（M6a-9）。
 */
final class DragTextEdit {
    private DragTextEdit() {}

    /** 編集可能なドロップ先（書込可能な入力欄または {@code contenteditable} の編集の根）。無ければ null。 */
    @Nullable
    static HtmlNode editableDropTarget(TextEditController edit, @Nullable HtmlNode node) {
        if (TextEditController.isTextField(node)) return edit.editor(node).writable(node) ? node : null;
        return node != null && EditableDom.isContentEditable(node) ? editingHostOf(node) : null;
    }

    /** {@code node} が属する編集の根（editing host）。 */
    @Nullable
    private static HtmlNode editingHostOf(@Nullable HtmlNode node) {
        for (HtmlNode cur = node; cur != null; cur = cur.parent()) if (EditableDom.isEditingHost(cur)) return cur;
        return null;
    }

    /** 押下した点が空でない選択の上にあれば、ドラッグの元の {@link SourceSelection}。 */
    @Nullable
    static SourceSelection selectionAtPress(TextEditController edit, @Nullable HtmlNode pressed, double x, double y) {
        HtmlNode target = TextEditController.isTextField(pressed) ? pressed : editingHostOf(pressed);
        return target == null ? null : edit.editor(target).selectionAt(target, x, y);
    }

    /**
     * 編集の対象 {@code target} へ文字列を落とし、入れた文字を選ぶ。{@code dropEffect} が {@code "move"} で、元が書き込める編集の対象なら、先に元の文字を
     * 消す（それを止められたら、消さずに写す）。同じ対象の中でも別の対象の間でも、手順とイベントの順は同じ（Chrome と同じ）。入れるのを止められたら、消した
     * 文字を戻す（Chrome は消えたままにする）。
     */
    static boolean performDrop(TextEditController edit, InputFocus focus, HtmlNode target, double x, double y, String text, String dropEffect,
                               @Nullable SourceSelection source) {
        if (text == null || text.isEmpty()) return false;
        TargetEditor to = edit.editor(target);
        HtmlNode owner = source != null ? source.owner() : target;
        int hit = to.hit(target, x, y), length = to.length(target), at = hit < 0 ? length : hit;
        boolean within = source != null && owner == target;
        if (within && at >= source.from() && at <= source.to()) return false; // 自分の選択の中には落とせない
        boolean move = "move".equals(dropEffect) && source != null && source.isEditableSource() && edit.editor(owner).writable(owner);
        return edit.edit(owner, () -> { // 取り消すと、引く前の元の選択へ戻る
            boolean cut = move && edit.editor(owner).delete(owner, source.from(), source.to(), "deleteByDrag");
            if (focus.focused() != target) focus.focus(target, false);
            int place = within && at > source.to() ? at - length + to.length(target) : at;
            if (to.insert(target, place, text, "insertFromDrop")) return true;
            if (cut) edit.abandon();
            return false;
        });
    }
}
