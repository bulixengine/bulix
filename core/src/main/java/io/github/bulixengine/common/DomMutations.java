package io.github.bulixengine.common;

import io.github.bulixengine.common.DomSelectionNav.DomPoint;
import io.github.bulixengine.common.DomSelectionNav.Flattened;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.HtmlStaticRange;
import io.github.bulixengine.core.dom.node.HtmlText;
import io.github.bulixengine.core.dom.node.NodeType;
import io.github.bulixengine.web.InputEvent;
import io.github.bulixengine.web.StaticRange;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code contenteditable} の編集の根に対する DOM の書き換え（M6f-3E）。
 *
 * <p>全ての変更は {@code beforeinput}（{@code plaintext-only} 以外では {@code StaticRange} を添え、
 * 変換中以外は取り消せる）→ 履歴の記録 → DOM と {@link HtmlSelection} の更新 → {@code input} の順で進める。
 * {@code beforeinput} が {@code preventDefault()} されたら DOM も選択も変えない。</p>
 *
 * <p>Chrome の実測表（{@code core/src/test/resources/contenteditable/chrome-reference.txt}）に合わせる。</p>
 */
final class DomMutations {
    private DomMutations() {}

    /** 編集の根の中の IME 変換中の状態。 */
    static final class Composition {
        @Nullable HtmlNode textNode;
        int start;
        int end;
        int cursor;
        String text = "";
        @Nullable EditHistory.DomEntry beforeEntry;

        boolean active() {
            return textNode != null;
        }

        void reset() {
            textNode = null;
            start = end = cursor = 0;
            text = "";
            beforeEntry = null;
        }
    }

    // ------------------------------------------------------------------
    // イベント配送
    // ------------------------------------------------------------------

    private static HtmlNode eventTarget(HtmlNode host, @Nullable HtmlSelection sel) {
        if (sel != null && sel.getRangeCount() > 0 && sel.getFocusNode() instanceof HtmlNode f) {
            for (HtmlNode cur = f; cur != null; cur = cur.parent()) {
                if (cur.nodeType == NodeType.ELEMENT && DomSelectionNav.isInside(host, cur)) return cur;
                if (cur == host) break;
            }
        }
        return host;
    }

    static List<StaticRange> targetRange(HtmlNode host, DomPoint s, DomPoint e) {
        if (EditableDom.isPlaintextOnly(host)) return List.of();
        return List.of(new HtmlStaticRange(s.node(), s.offset(), e.node(), e.offset()));
    }

    static boolean fireBeforeInput(HtmlNode host, HtmlSelection sel, String inputType,
                                   @Nullable String data, boolean composing, List<StaticRange> ranges) {
        InputEvent ev = CoreEvent.input("beforeinput", data, composing, inputType, ranges);
        eventTarget(host, sel).dispatchEvent(ev);
        return !ev.isDefaultPrevented();
    }

    static void fireInput(HtmlNode host, HtmlSelection sel, String inputType,
                          @Nullable String data, boolean composing) {
        InputEvent ev = CoreEvent.input("input", data, composing, inputType, List.of());
        eventTarget(host, sel).dispatchEvent(ev);
    }

    static HtmlSelection ensureSelection(HtmlNode host, HtmlDocument doc) {
        HtmlSelection sel = DomSelectionNav.selectionInside(host);
        if (sel != null) return sel;
        sel = (HtmlSelection) doc.getSelection();
        DomPoint p = DomSelectionNav.initialPoint(host);
        sel.collapse(p.node(), p.offset());
        return sel;
    }

    // ------------------------------------------------------------------
    // 文字の挿入・貼り付け
    // ------------------------------------------------------------------

    static boolean insertText(HtmlNode host, EditHistory history, String text) {
        if (text == null || text.isEmpty() || !(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        HtmlSelection sel = ensureSelection(host, doc);
        DomPoint s = DomSelectionNav.startPoint(sel);
        DomPoint e = DomSelectionNav.endPoint(sel);
        if (!fireBeforeInput(host, sel, "insertText", text, false, targetRange(host, s, e))) return false;
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        if (!sel.isCollapsed()) {
            DomPoint at = DomDelete.deleteSpan(host, doc, s, e);
            sel.collapse(at.node(), at.offset());
        }
        DomPoint caret = insertPlainAt(host, doc, DomSelectionNav.startPoint(sel), text);
        sel.collapse(caret.node(), caret.offset());
        fireInput(host, sel, "insertText", text, false);
        return true;
    }

    static boolean pastePlain(HtmlNode host, EditHistory history, String raw) {
        if (raw == null || raw.isEmpty() || !(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        boolean plain = EditableDom.isPlaintextOnly(host);
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        HtmlSelection sel = ensureSelection(host, doc);
        DomPoint s = DomSelectionNav.startPoint(sel);
        DomPoint e = DomSelectionNav.endPoint(sel);
        String eventData = plain ? normalized : null;
        if (!fireBeforeInput(host, sel, "insertFromPaste", eventData, false, targetRange(host, s, e))) return false;
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        if (!sel.isCollapsed()) {
            DomPoint at = DomDelete.deleteSpan(host, doc, s, e);
            sel.collapse(at.node(), at.offset());
        }
        DomPoint cur = DomSelectionNav.startPoint(sel);
        if (plain) {
            cur = insertPlainAt(host, doc, cur, normalized);
        } else {
            String[] lines = normalized.split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                if (!lines[i].isEmpty()) cur = insertPlainAt(host, doc, cur, lines[i]);
                if (i < lines.length - 1) {
                    DomPoint afterBr = insertBrElement(host, doc, cur, false);
                    cur = afterBr;
                }
            }
        }
        sel.collapse(cur.node(), cur.offset());
        fireInput(host, sel, "insertFromPaste", eventData, false);
        return true;
    }

    /** ドロップによる文字の挿入（{@code beforeinput("insertFromDrop")} → 履歴 → DOM → {@code input}。M6f-3F）。 */
    static boolean insertFromDrop(HtmlNode host, EditHistory history, DomPoint at, String raw) {
        if (raw == null || raw.isEmpty() || !(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        boolean plain = EditableDom.isPlaintextOnly(host);
        String normalized = raw.replace("\r\n", "\n").replace('\r', '\n');
        HtmlSelection sel = ensureSelection(host, doc);
        String eventData = plain ? normalized : null;
        if (!fireBeforeInput(host, sel, "insertFromDrop", eventData, false, targetRange(host, at, at))) return false;
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        DomPoint cur = at;
        if (plain) {
            cur = insertPlainAt(host, doc, cur, normalized);
        } else {
            String[] lines = normalized.split("\n", -1);
            for (int i = 0; i < lines.length; i++) {
                if (!lines[i].isEmpty()) cur = insertPlainAt(host, doc, cur, lines[i]);
                if (i < lines.length - 1) cur = insertBrElement(host, doc, cur, false);
            }
        }
        sel.collapse(cur.node(), cur.offset());
        fireInput(host, sel, "insertFromDrop", eventData, false);
        return true;
    }

    private static DomPoint insertPlainAt(HtmlNode host, HtmlDocument doc, DomPoint at, String text) {
        if (at.node() instanceof HtmlText t) {
            int off = Math.max(0, Math.min(at.offset(), t.getLength()));
            t.replaceData(off, 0, text);
            return new DomPoint(t, off + text.length());
        }
        HtmlNode container = at.node();
        int idx = Math.max(0, Math.min(at.offset(), container.children().size()));
        if (idx > 0 && container.children().get(idx - 1) instanceof HtmlText prev) {
            int off = prev.getLength();
            prev.replaceData(off, 0, text);
            return new DomPoint(prev, off + text.length());
        }
        if (idx < container.children().size() && container.children().get(idx) instanceof HtmlText next) {
            next.replaceData(0, 0, text);
            return new DomPoint(next, text.length());
        }
        HtmlText created = (HtmlText) doc.createTextNode(text);
        HtmlNode ref = idx < container.children().size() ? container.children().get(idx) : null;
        container.insertBefore(created, ref);
        return new DomPoint(created, text.length());
    }

    // ------------------------------------------------------------------
    // キー入力（contenteditable）
    // ------------------------------------------------------------------

    static boolean handleKey(EngineView view, HtmlNode host, EditHistory history,
                             io.github.bulixengine.platform.window.Clipboard clipboard,
                             int key, int mods, float[] desiredX) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        boolean shift = (mods & io.github.bulixengine.platform.window.KeyCodes.MOD_SHIFT) != 0;
        boolean word = (mods & (io.github.bulixengine.platform.window.KeyCodes.MOD_CONTROL
                | io.github.bulixengine.platform.window.KeyCodes.MOD_ALT)) != 0;
        boolean ctrl = (mods & (io.github.bulixengine.platform.window.KeyCodes.MOD_CONTROL
                | io.github.bulixengine.platform.window.KeyCodes.MOD_SUPER)) != 0;
        HtmlSelection sel = ensureSelection(host, doc);

        if (ctrl) {
            switch (key) {
                case io.github.bulixengine.platform.window.KeyCodes.A -> {
                    sel.selectAllChildren(host);
                    desiredX[0] = Float.NaN;
                    return true;
                }
                case io.github.bulixengine.platform.window.KeyCodes.C -> {
                    if (!sel.isCollapsed()) clipboard.set(DomSelectionNav.flatten(host, sel).selectedText());
                    return true;
                }
                case io.github.bulixengine.platform.window.KeyCodes.X -> {
                    if (sel.isCollapsed()) return true;
                    clipboard.set(DomSelectionNav.flatten(host, sel).selectedText());
                    return DomDelete.cut(host, history);
                }
                case io.github.bulixengine.platform.window.KeyCodes.V -> {
                    String clip = clipboard.get();
                    if (clip == null || clip.isEmpty()) return true;
                    return pastePlain(host, history, clip);
                }
                default -> {}
            }
        }

        switch (key) {
            case io.github.bulixengine.platform.window.KeyCodes.LEFT,
                 io.github.bulixengine.platform.window.KeyCodes.RIGHT -> {
                int dir = key == io.github.bulixengine.platform.window.KeyCodes.LEFT ? -1 : 1;
                if (!sel.isCollapsed() && !shift) {
                    DomPoint pt = dir < 0 ? DomSelectionNav.startPoint(sel) : DomSelectionNav.endPoint(sel);
                    sel.collapse(pt.node(), pt.offset());
                } else {
                    DomPoint cur = DomSelectionNav.focusPoint(sel);
                    DomPoint next = word
                            ? DomSelectionNav.stepWord(host, sel, cur, dir)
                            : DomSelectionNav.stepChar(host, sel, cur, dir);
                    if (shift) sel.extend(next.node(), next.offset());
                    else sel.collapse(next.node(), next.offset());
                }
                desiredX[0] = Float.NaN;
                return true;
            }
            case io.github.bulixengine.platform.window.KeyCodes.UP,
                 io.github.bulixengine.platform.window.KeyCodes.DOWN -> {
                int dir = key == io.github.bulixengine.platform.window.KeyCodes.UP ? -1 : 1;
                DomPoint cur = DomSelectionNav.focusPoint(sel);
                if (Float.isNaN(desiredX[0])) {
                    float[] r = DomCaretGeometry.caretRect(view, host, cur.node(), cur.offset());
                    if (r != null) desiredX[0] = r[0];
                }
                DomPoint next = DomCaretGeometry.verticalMove(view, host, cur, desiredX[0], dir);
                if (shift) sel.extend(next.node(), next.offset());
                else sel.collapse(next.node(), next.offset());
                return true;
            }
            case io.github.bulixengine.platform.window.KeyCodes.HOME,
                 io.github.bulixengine.platform.window.KeyCodes.END -> {
                boolean toEnd = key == io.github.bulixengine.platform.window.KeyCodes.END;
                DomPoint next = word
                        ? DomSelectionNav.edgePoint(host, toEnd)
                        : DomCaretGeometry.visualLineEdge(view, host, DomSelectionNav.focusPoint(sel), toEnd);
                if (shift) sel.extend(next.node(), next.offset());
                else sel.collapse(next.node(), next.offset());
                desiredX[0] = Float.NaN;
                return true;
            }
            case io.github.bulixengine.platform.window.KeyCodes.BACKSPACE -> {
                desiredX[0] = Float.NaN;
                return word ? DomDelete.deleteWordBackward(host, history) : DomDelete.deleteBackward(host, history);
            }
            case io.github.bulixengine.platform.window.KeyCodes.DELETE -> {
                desiredX[0] = Float.NaN;
                return word ? DomDelete.deleteWordForward(host, history) : DomDelete.deleteForward(host, history);
            }
            case io.github.bulixengine.platform.window.KeyCodes.ENTER,
                 io.github.bulixengine.platform.window.KeyCodes.KP_ENTER -> {
                desiredX[0] = Float.NaN;
                if (shift || EditableDom.isPlaintextOnly(host)) return insertLineBreak(host, history);
                return insertParagraph(host, history);
            }
            default -> {
                return false;
            }
        }
    }

    // ------------------------------------------------------------------
    // Enter / Shift+Enter
    // ------------------------------------------------------------------

    static boolean insertLineBreak(HtmlNode host, EditHistory history) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        HtmlSelection sel = ensureSelection(host, doc);
        DomPoint s = DomSelectionNav.startPoint(sel);
        DomPoint e = DomSelectionNav.endPoint(sel);
        if (!fireBeforeInput(host, sel, "insertLineBreak", null, false, targetRange(host, s, e))) return false;
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        if (!sel.isCollapsed()) {
            DomPoint at = DomDelete.deleteSpan(host, doc, s, e);
            sel.collapse(at.node(), at.offset());
        }
        DomPoint cur = DomSelectionNav.startPoint(sel);
        DomPoint caret = EditableDom.isPlaintextOnly(host)
                ? insertPlaintextNewline(host, doc, cur)
                : insertBrElement(host, doc, cur, true);
        sel.collapse(caret.node(), caret.offset());
        fireInput(host, sel, "insertLineBreak", null, false);
        return true;
    }

    /** {@code plaintext-only} の改行（Chrome 実測どおり {@code \n} のテキスト節を差し込み、末尾なら予備の {@code \n} を足す）。 */
    private static DomPoint insertPlaintextNewline(HtmlNode host, HtmlDocument doc, DomPoint at) {
        HtmlNode block = DomSelectionNav.nearestBlock(host, at.node());
        HtmlNode container;
        HtmlNode afterRef;
        if (at.node() instanceof HtmlText t) {
            container = t.parent();
            if (at.offset() == 0) {
                afterRef = t;
            } else if (at.offset() < t.getLength()) {
                afterRef = (HtmlNode) t.splitText(at.offset());
            } else {
                afterRef = (HtmlNode) t.getNextSibling();
            }
        } else {
            container = at.node();
            afterRef = at.offset() < container.children().size() ? container.children().get(at.offset()) : null;
        }
        HtmlText nl = (HtmlText) doc.createTextNode("\n");
        container.insertBefore(nl, afterRef);
        if (afterRef == null && container == block) {
            HtmlText placeholder = (HtmlText) doc.createTextNode("\n");
            container.appendChild(placeholder);
            return new DomPoint(placeholder, 0);
        }
        if (afterRef != null) return new DomPoint(afterRef, 0);
        return new DomPoint(container, container.children().indexOf(nl) + 1);
    }

    /** {@code true} モードの {@code <br>} 挿入（Chrome 実測どおり、ブロック末尾の Shift+Enter では予備の {@code <br>} も足す）。 */
    private static DomPoint insertBrElement(HtmlNode host, HtmlDocument doc, DomPoint at, boolean addTrailingPlaceholder) {
        HtmlNode container;
        HtmlNode afterRef;
        if (at.node() instanceof HtmlText t) {
            container = t.parent();
            if (at.offset() == 0) {
                afterRef = t;
            } else if (at.offset() < t.getLength()) {
                afterRef = (HtmlNode) t.splitText(at.offset());
            } else {
                afterRef = (HtmlNode) t.getNextSibling();
            }
        } else {
            container = at.node();
            afterRef = at.offset() < container.children().size() ? container.children().get(at.offset()) : null;
        }
        HtmlNode br = (HtmlNode) doc.createElement("br");
        container.insertBefore(br, afterRef);
        if (addTrailingPlaceholder && afterRef == null) {
            HtmlNode placeholder = (HtmlNode) doc.createElement("br");
            container.appendChild(placeholder);
            int idx = container.children().indexOf(placeholder);
            return new DomPoint(container, idx);
        }
        if (afterRef != null) return new DomPoint(afterRef, 0);
        return new DomPoint(container, container.children().indexOf(br) + 1);
    }

    static boolean insertParagraph(HtmlNode host, EditHistory history) {
        if (EditableDom.isPlaintextOnly(host)) return insertLineBreak(host, history);
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        HtmlSelection sel = ensureSelection(host, doc);
        DomPoint s = DomSelectionNav.startPoint(sel);
        DomPoint e = DomSelectionNav.endPoint(sel);
        if (!fireBeforeInput(host, sel, "insertParagraph", null, false, targetRange(host, s, e))) return false;
        history.recordBefore(EditHistory.DomEntry.capture(host, sel));
        if (!sel.isCollapsed()) {
            DomPoint at = DomDelete.deleteSpan(host, doc, s, e);
            sel.collapse(at.node(), at.offset());
        }
        DomPoint caret = splitParagraph(host, doc, DomSelectionNav.startPoint(sel));
        sel.collapse(caret.node(), caret.offset());
        fireInput(host, sel, "insertParagraph", null, false);
        return true;
    }

    /** Chrome 実測どおりの Enter による段落分割（既定は {@code div}）。 */
    private static DomPoint splitParagraph(HtmlNode host, HtmlDocument doc, DomPoint at) {
        if (host.children().isEmpty()) {
            HtmlNode d1 = (HtmlNode) doc.createElement("div");
            d1.appendChild((HtmlNode) doc.createElement("br"));
            HtmlNode d2 = (HtmlNode) doc.createElement("div");
            d2.appendChild((HtmlNode) doc.createElement("br"));
            host.appendChild(d1);
            host.appendChild(d2);
            return new DomPoint(d2, 0);
        }
        HtmlNode block = DomSelectionNav.nearestBlock(host, at.node());
        if (block == host) {
            return splitHostDirect(host, doc, at);
        }
        // <div>hello</div> の中を割る
        HtmlNode newDiv = (HtmlNode) doc.createElement(block.tag);
        HtmlNode afterRef = splitPointToChild(block, at);
        List<HtmlNode> tail = new ArrayList<>();
        if (afterRef != null) {
            int idx = block.children().indexOf(afterRef);
            for (int i = idx; i < block.children().size(); i++) tail.add(block.children().get(i));
            for (HtmlNode n : tail) {
                block.removeChild(n);
                newDiv.appendChild(n);
            }
        }
        if (block.children().isEmpty()) block.appendChild((HtmlNode) doc.createElement("br"));
        if (newDiv.children().isEmpty()) newDiv.appendChild((HtmlNode) doc.createElement("br"));
        HtmlNode parent = block.parent();
        parent.insertBefore(newDiv, (HtmlNode) block.getNextSibling());
        if (!newDiv.children().isEmpty() && newDiv.children().get(0) instanceof HtmlText nt) {
            DomDelete.protectLeadingSpace(nt);
            return new DomPoint(nt, 0);
        }
        return new DomPoint(newDiv, 0);
    }

    private static DomPoint splitHostDirect(HtmlNode host, HtmlDocument doc, DomPoint at) {
        // 先頭（hello の 0:0）→ <div><br></div>hello（キャレットは hello の 0）
        if (at.node().nodeType == NodeType.TEXT && at.offset() == 0 && host.children().indexOf(at.node()) == 0) {
            HtmlNode div = (HtmlNode) doc.createElement("div");
            div.appendChild((HtmlNode) doc.createElement("br"));
            host.insertBefore(div, at.node());
            return new DomPoint(at.node(), 0);
        }
        HtmlNode afterRef = splitPointToChild(host, at);
        HtmlNode newDiv = (HtmlNode) doc.createElement("div");
        if (afterRef == null) {
            newDiv.appendChild((HtmlNode) doc.createElement("br"));
            host.appendChild(newDiv);
            return new DomPoint(newDiv, 0);
        }
        List<HtmlNode> tail = new ArrayList<>();
        int idx = host.children().indexOf(afterRef);
        for (int i = idx; i < host.children().size(); i++) {
            HtmlNode c = host.children().get(i);
            if (DomSelectionNav.isBlock(c)) break;
            tail.add(c);
        }
        for (HtmlNode c : tail) {
            host.removeChild(c);
            newDiv.appendChild(c);
        }
        if (newDiv.children().isEmpty()) newDiv.appendChild((HtmlNode) doc.createElement("br"));
        HtmlNode before = idx < host.children().size() ? host.children().get(idx) : null;
        host.insertBefore(newDiv, before);
        if (!newDiv.children().isEmpty() && newDiv.children().get(0) instanceof HtmlText nt) {
            DomDelete.protectLeadingSpace(nt);
            return new DomPoint(nt, 0);
        }
        return new DomPoint(newDiv, 0);
    }

    /** {@code container} の中で {@code at} で分割し、後半の先頭の子（末尾なら null）を返す。 */
    @Nullable
    private static HtmlNode splitPointToChild(HtmlNode container, DomPoint at) {
        if (at.node() instanceof HtmlText t) {
            if (at.offset() == 0) return t;
            if (at.offset() < t.getLength()) return (HtmlNode) t.splitText(at.offset());
            return (HtmlNode) t.getNextSibling();
        }
        return at.offset() < container.children().size() ? container.children().get(at.offset()) : null;
    }

    // ------------------------------------------------------------------
    // 履歴（Undo / Redo）
    // ------------------------------------------------------------------

    static boolean undo(HtmlNode host, EditHistory history) {
        if (!history.canUndo() || !(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        HtmlSelection sel = ensureSelection(host, doc);
        DomPoint s = DomSelectionNav.startPoint(sel);
        DomPoint e = DomSelectionNav.endPoint(sel);
        if (!fireBeforeInput(host, sel, "historyUndo", null, false, targetRange(host, s, e))) return false;
        EditHistory.DomEntry cur = EditHistory.DomEntry.capture(host, sel);
        EditHistory.Entry prev = history.undo(cur);
        if (!(prev instanceof EditHistory.DomEntry d)) return false;
        d.apply(host, doc);
        fireInput(host, sel, "historyUndo", null, false);
        return true;
    }

    static boolean redo(HtmlNode host, EditHistory history) {
        if (!history.canRedo() || !(host.getOwnerDocument() instanceof HtmlDocument doc)) return false;
        HtmlSelection sel = ensureSelection(host, doc);
        DomPoint s = DomSelectionNav.startPoint(sel);
        DomPoint e = DomSelectionNav.endPoint(sel);
        if (!fireBeforeInput(host, sel, "historyRedo", null, false, targetRange(host, s, e))) return false;
        EditHistory.DomEntry cur = EditHistory.DomEntry.capture(host, sel);
        EditHistory.Entry next = history.redo(cur);
        if (!(next instanceof EditHistory.DomEntry d)) return false;
        d.apply(host, doc);
        fireInput(host, sel, "historyRedo", null, false);
        return true;
    }

    // ------------------------------------------------------------------
    // IME 変換（DOM テキスト節の中で行う）
    // ------------------------------------------------------------------

    static void compositionStart(HtmlNode host, Composition comp) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return;
        HtmlSelection sel = ensureSelection(host, doc);
        comp.beforeEntry = EditHistory.DomEntry.capture(host, sel);
        eventTarget(host, sel).dispatchEvent(CoreEvent.composition("compositionstart", ""));
    }

    static void compositionUpdate(HtmlNode host, Composition comp, String data, int cursor) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) return;
        HtmlSelection sel = ensureSelection(host, doc);
        String safe = data != null ? data : "";
        eventTarget(host, sel).dispatchEvent(CoreEvent.composition("compositionupdate", safe));

        DomPoint rangeStart;
        DomPoint rangeEnd;
        if (comp.active() && comp.textNode != null && DomSelectionNav.isInside(host, comp.textNode)) {
            rangeStart = new DomPoint(comp.textNode, comp.start);
            rangeEnd = new DomPoint(comp.textNode, comp.end);
        } else {
            rangeStart = DomSelectionNav.startPoint(sel);
            rangeEnd = DomSelectionNav.endPoint(sel);
        }
        fireBeforeInput(host, sel, "insertCompositionText", safe, true, targetRange(host, rangeStart, rangeEnd));

        if (!comp.active() || comp.textNode == null || !DomSelectionNav.isInside(host, comp.textNode)) {
            if (!sel.isCollapsed()) {
                DomPoint at = DomDelete.deleteSpan(host, doc, rangeStart, rangeEnd);
                sel.collapse(at.node(), at.offset());
            }
            DomPoint p = DomSelectionNav.startPoint(sel);
            DomPoint inserted = insertPlainAt(host, doc, p, safe);
            comp.textNode = inserted.node();
            comp.start = inserted.offset() - safe.length();
            comp.end = inserted.offset();
        } else {
            HtmlText t = (HtmlText) comp.textNode;
            int s = Math.max(0, Math.min(comp.start, t.getLength()));
            int e = Math.max(s, Math.min(comp.end, t.getLength()));
            t.replaceData(s, e - s, safe);
            comp.start = s;
            comp.end = s + safe.length();
        }
        comp.text = safe;
        comp.cursor = Math.max(0, Math.min(cursor, safe.length()));
        sel.collapse(comp.textNode, comp.start + comp.cursor);
        fireInput(host, sel, "insertCompositionText", safe, true);
    }

    static void compositionEnd(HtmlNode host, EditHistory history, Composition comp, String data) {
        if (!(host.getOwnerDocument() instanceof HtmlDocument doc)) {
            comp.reset();
            return;
        }
        HtmlSelection sel = ensureSelection(host, doc);
        String committed = data != null ? data : comp.text;
        if (comp.active() || !committed.isEmpty()) {
            compositionUpdate(host, comp, committed, committed.length());
        }
        if (comp.beforeEntry != null && !committed.isEmpty()) {
            history.recordBefore(comp.beforeEntry);
        }
        eventTarget(host, sel).dispatchEvent(CoreEvent.composition("compositionend", committed));
        comp.reset();
    }
}
