package io.github.bulixengine.core.l2_document.dom.node_tree;

import io.github.bulixengine.core.l2_document.dom.node_tree.EventDispatcher.EventListenerEntry;
import io.github.bulixengine.web.EventTarget;

import java.util.List;

/**
 * 配送の経路に立つ EventTarget の内部の口（節 {@link HtmlNode}・{@link DomWindow}・{@link DomAbortSignal}）。{@link EventDispatcher} は
 * 経路の各点のリスナーをこの口で読む（BX-361A。節でない的にも同じ規則で配る）。
 */
public interface ListenerTarget extends EventTarget {

    /** 今のリスナーの写し（配送の途中の増減は次の配送から効く。DOM Standard §2.10 の「リスナーの複製」）。 */
    List<EventListenerEntry> getEventListenersSnapshot();
}
