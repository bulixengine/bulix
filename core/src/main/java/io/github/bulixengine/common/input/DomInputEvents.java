package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlDocument;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlSelection;
import io.github.bulixengine.core.dom.node.HtmlStaticRange;
import io.github.bulixengine.core.dom.node.NodeType;
import io.github.bulixengine.web.InputEvent;
import io.github.bulixengine.web.StaticRange;
import org.jetbrains.annotations.Nullable;
import java.util.List;

/** 編集できる要素の {@code beforeinput}・{@code input} の送り先と範囲、編集の始めの選択（挿入 {@link DomMutations} と削除 {@link DomDelete} が使う）。 */
final class DomInputEvents {
    private DomInputEvents() {}

    static HtmlNode eventTarget(HtmlNode host, @Nullable HtmlSelection sel) {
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
}
