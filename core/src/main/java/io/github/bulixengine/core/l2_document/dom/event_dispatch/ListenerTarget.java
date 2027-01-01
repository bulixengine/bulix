package io.github.bulixengine.core.l2_document.dom.event_dispatch;

import io.github.bulixengine.api.event.Event;
import org.jetbrains.annotations.Nullable;
import io.github.bulixengine.core.l2_document.dom.event_dispatch.EventDispatcher.EventListenerEntry;
import io.github.bulixengine.api.event.EventTarget;

import java.util.List;

/**
 * 配送の経路に立つ EventTarget の内部の口（節 {@code HtmlNode}・{@code DomWindow}・{@link DomAbortSignal}）。{@link EventDispatcher} は
 * 経路の各点のリスナーをこの口で読む（BX-361A。節でない的にも同じ規則で配る）。
 */
public interface ListenerTarget extends EventTarget {

    /** 今のリスナーの写し（配送の途中の増減は次の配送から効く。DOM Standard §2.10 の「リスナーの複製」）。 */
    List<EventListenerEntry> getEventListenersSnapshot();

    /** {@code event} が次に伝わる的（DOM §2.9 の「親を得る」。節なら親の節、文書なら Window）。無ければ null。 */
    @Nullable
    default ListenerTarget eventParent(Event event) { return null; }

    /** 種類 {@code type} の事象の {@code on*} 属性に書いた動作（無ければ null）。 */
    @Nullable
    default String inlineAction(String type) { return null; }
}
