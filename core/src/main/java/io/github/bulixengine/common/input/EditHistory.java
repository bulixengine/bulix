package io.github.bulixengine.common.input;

import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * 編集対象（テキスト欄・{@code contenteditable} の編集の根）ごとの取り消し／やり直しの履歴（M6f-3E）。
 *
 * <p>入力欄は文字列と選択の添字、{@code contenteditable} は子の部分の複製と根からの子の添字の道で保存する。
 * 上限（{@value #MAX_ENTRIES} 件）を超えた古い記録から捨てる。</p>
 */
final class EditHistory {
    static final int MAX_ENTRIES = 100;

    /** 編集の根から節への子の添字の道（空配列は根自身）。 */
    record NodePath(int[] indices, int offset) {
        static NodePath capture(HtmlNode host, @Nullable HtmlNode node, int offset) {
            if (node == null) return new NodePath(new int[0], 0);
            if (node == host) return new NodePath(new int[0], offset);
            List<Integer> rev = new ArrayList<>();
            HtmlNode cur = node;
            while (cur != null && cur != host) {
                HtmlNode parent = cur.parent();
                if (parent == null) return new NodePath(new int[0], 0);
                int idx = parent.children().indexOf(cur);
                if (idx < 0) return new NodePath(new int[0], 0);
                rev.add(idx);
                cur = parent;
            }
            if (cur != host) return new NodePath(new int[0], 0);
            int[] arr = new int[rev.size()];
            for (int i = 0; i < arr.length; i++) arr[i] = rev.get(arr.length - 1 - i);
            return new NodePath(arr, offset);
        }

        @Nullable
        DomSelectionNav.DomPoint resolve(HtmlNode host) {
            HtmlNode cur = host;
            for (int idx : indices) {
                if (idx < 0 || idx >= cur.children().size()) return null;
                cur = cur.children().get(idx);
            }
            int max = cur instanceof io.github.bulixengine.core.dom.node.HtmlText t ? t.getLength() : cur.children().size();
            return new DomSelectionNav.DomPoint(cur, Math.max(0, Math.min(offset, max)));
        }
    }

    sealed interface Entry permits ValueEntry, DomEntry {}

    /** 入力欄（{@code <input>} / {@code <textarea>}）のスナップショット。 */
    record ValueEntry(String value, int anchor, int caret) implements Entry {}

    /** {@code contenteditable} の編集の根のスナップショット。 */
    record DomEntry(List<HtmlNode> children, NodePath anchor, NodePath focus) implements Entry {
        static DomEntry capture(HtmlNode host, @Nullable HtmlSelection sel) {
            List<HtmlNode> cloned = new ArrayList<>(host.children().size());
            for (HtmlNode child : host.children()) {
                cloned.add(child.cloneNode(true));
            }
            if (sel != null && sel.getRangeCount() > 0) {
                HtmlNode an = sel.getAnchorNode() instanceof HtmlNode n ? n : null;
                HtmlNode fn = sel.getFocusNode() instanceof HtmlNode n ? n : null;
                return new DomEntry(cloned,
                        NodePath.capture(host, an, sel.getAnchorOffset()),
                        NodePath.capture(host, fn, sel.getFocusOffset()));
            }
            NodePath root = new NodePath(new int[0], 0);
            return new DomEntry(cloned, root, root);
        }

        void apply(HtmlNode host, HtmlDocument doc) {
            while (!host.children().isEmpty()) {
                host.removeChild(host.children().get(host.children().size() - 1));
            }
            for (HtmlNode snap : children) {
                host.appendChild(snap.cloneNode(true));
            }
            HtmlSelection sel = (HtmlSelection) doc.getSelection();
            DomSelectionNav.DomPoint a = anchor.resolve(host);
            DomSelectionNav.DomPoint f = focus.resolve(host);
            if (a != null && f != null) {
                sel.setBaseAndExtent(a.node(), a.offset(), f.node(), f.offset());
            } else {
                sel.collapse(host, 0);
            }
        }
    }

    private final Deque<Entry> undoStack = new ArrayDeque<>();
    private final Deque<Entry> redoStack = new ArrayDeque<>();

    /** 編集の前の状態を積み、やり直しを空にする。 */
    void recordBefore(Entry before) {
        undoStack.push(before);
        while (undoStack.size() > MAX_ENTRIES) undoStack.removeLast();
        redoStack.clear();
    }

    boolean canUndo() {
        return !undoStack.isEmpty();
    }

    boolean canRedo() {
        return !redoStack.isEmpty();
    }

    @Nullable
    Entry peekUndo() {
        return undoStack.peek();
    }

    @Nullable
    Entry peekRedo() {
        return redoStack.peek();
    }

    /** 取り消し: 今の状態をやり直しへ積み、1 つ前の状態を返す。空なら null。 */
    @Nullable
    Entry undo(Entry current) {
        if (undoStack.isEmpty()) return null;
        Entry prev = undoStack.pop();
        redoStack.push(current);
        return prev;
    }

    /** やり直し: 今の状態を取り消しへ積み、1 つ先の状態を返す。空なら null。 */
    @Nullable
    Entry redo(Entry current) {
        if (redoStack.isEmpty()) return null;
        Entry next = redoStack.pop();
        undoStack.push(current);
        return next;
    }
}
