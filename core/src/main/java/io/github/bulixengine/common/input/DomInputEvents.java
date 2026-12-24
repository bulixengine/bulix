package io.github.bulixengine.common.input;

import io.github.bulixengine.common.input.DomSelectionNav.DomPoint;
import io.github.bulixengine.core.dom.node.CoreEvent;
import io.github.bulixengine.core.dom.node.EditableDom;
import io.github.bulixengine.core.dom.node.HtmlNode;
import io.github.bulixengine.core.dom.node.HtmlStaticRange;
import io.github.bulixengine.web.InputEvent;
import org.jetbrains.annotations.Nullable;

import java.util.List;

/**
 * 編集の根へ送る編集のイベント（{@link HostEditor} が使う）。送り先は、キャレットがどの要素の中にあっても編集の根（Input Events の Trusted Targets。変換の
 * イベントは、フォーカスのある要素）。
 */
final class DomInputEvents {
    private DomInputEvents() {}

    /** {@code beforeinput}。{@code start}〜{@code end} は変える範囲（無ければ null）。続けてよいか。 */
    static boolean before(HtmlNode host, String inputType, @Nullable String data, boolean composing, @Nullable DomPoint start, @Nullable DomPoint end) {
        boolean ranged = start != null && !EditableDom.isPlaintextOnly(host);
        InputEvent ev = CoreEvent.input("beforeinput", data, composing, inputType,
                ranged ? List.of(new HtmlStaticRange(start.node(), start.offset(), end.node(), end.offset())) : List.of());
        host.dispatchEvent(ev);
        return !ev.isDefaultPrevented();
    }

    static void after(HtmlNode host, String inputType, @Nullable String data, boolean composing) {
        host.dispatchEvent(CoreEvent.input("input", data, composing, inputType, List.of()));
    }

    static void composition(HtmlNode host, String type, String data) {
        host.dispatchEvent(CoreEvent.composition(type, data));
    }
}
