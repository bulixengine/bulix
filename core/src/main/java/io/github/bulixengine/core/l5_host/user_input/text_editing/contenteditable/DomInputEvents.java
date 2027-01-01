package io.github.bulixengine.core.l5_host.user_input.text_editing.contenteditable;

import io.github.bulixengine.core.l5_host.user_input.text_editing.editable_text.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.l5_host.live_view.EngineView;
import io.github.bulixengine.core.l2_document.dom.event_objects.CoreEvent;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.EditableDom;
import io.github.bulixengine.core.l2_document.dom.node_tree.EventScope;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.ranges_and_selection.HtmlStaticRange;
import io.github.bulixengine.api.transfer.DataTransfer;
import io.github.bulixengine.api.transfer.InputEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * ビューの編集の根へ送る編集のイベント（{@link HostEditor} が使う）。送り先は、キャレットがどの要素の中にあっても編集の根（Input Events の Trusted Targets。変換の
 * イベントは、フォーカスのある要素）。
 */
final class DomInputEvents {
    private final EngineView view;

    DomInputEvents(EngineView view) {
        this.view = view;
    }

    private EventScope events() {
        return view.inputState().events;
    }

    /** {@code beforeinput}。{@code from} は貼るか落とす中身、{@code start}〜{@code end} は変える範囲（無ければ null）。続けてよいか。 */
    boolean before(HtmlNode host, String inputType, @Nullable String data, @Nullable DataTransfer from, boolean composing, @Nullable DomPoint start, @Nullable DomPoint end) {
        boolean ranged = start != null && !EditableDom.isPlaintextOnly(host);
        InputEvent ev = CoreEvent.input("beforeinput", data, from, composing, inputType,
                ranged ? List.of(new HtmlStaticRange(start.node(), start.offset(), end.node(), end.offset())) : List.of());
        return events().send(host, ev) && !ev.isDefaultPrevented();
    }

    void after(HtmlNode host, String inputType, @Nullable String data, @Nullable DataTransfer from, boolean composing) {
        events().tell(host, CoreEvent.input("input", data, from, composing, inputType, List.of()));
    }

    void composition(HtmlNode host, String type, String data) {
        events().send(host, CoreEvent.composition(type, data));
    }
}
