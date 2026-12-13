package com.nishiyu.enderframelib.api.ui;

import com.nishiyu.enderframelib.api.dom.Document;
import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.api.dom.Node;
import com.nishiyu.enderframelib.api.event.AbortSignal;
import com.nishiyu.enderframelib.api.event.EventListener;

import java.util.stream.Stream;

/**
 * Mounting within a scope (plan M6a-0): the {@link AbortSignal} a subtree is mounted in owns the subscriptions made for it.
 * {@link UI#mount} and {@link UI#render} without a scope use the document's lifetime; {@link UI#watch} gives each render a child
 * scope ({@link RenderScope}).
 */
final class Mounts {

    private Mounts() {}

    /** The document's lifetime: bindings made outside a mount (imperative {@code bind*}, {@link UI#render}) last until the view closes or loads another document. */
    static AbortSignal lifetimeOf(Node node) {
        Document doc = node instanceof Document d ? d : node.getOwnerDocument();
        if (doc == null) throw new IllegalArgumentException("Node has no owner document: " + node);
        return doc.getLifetimeSignal();
    }

    static void mountIn(Node parent, AbortSignal signal, Object items) {
        Document doc = parent instanceof Document d ? d : parent.getOwnerDocument();
        if (doc == null) {
            throw new IllegalArgumentException("Parent node has no ownerDocument");
        }
        var frag = doc.createDocumentFragment();
        mountIntoContainer(doc, frag, items, signal);
        parent.appendChild(frag);
    }

    /** {@link UI#render(Node, Object...)} within the scope {@code signal} (the subscriptions of the rendered nodes go when it aborts). */
    static void renderIn(Node parent, AbortSignal signal, Object items) {
        if (parent instanceof Element el) {
            el.replaceChildren();
        } else {
            while (parent.hasChildNodes()) {
                parent.removeChild(parent.getFirstChild());
            }
        }
        if (items != null) mountIn(parent, signal, items);
    }

    private static void mountIntoContainer(Document doc, Node container, Object item, AbortSignal signal) {
        if (item == null || item instanceof Boolean) return;
        if (item instanceof VNode vnode) {
            Node child = vnode.mount(doc, signal);
            if (child != null) container.appendChild(child);
        } else if (item instanceof Node node) {
            container.appendChild(node);
        } else if (item instanceof Iterable<?> iter) {
            for (Object child : iter) mountIntoContainer(doc, container, child, signal);
        } else if (item instanceof Object[] arr) {
            for (Object child : arr) mountIntoContainer(doc, container, child, signal);
        } else if (item instanceof Stream<?> stream) {
            stream.forEach(child -> mountIntoContainer(doc, container, child, signal));
        } else {
            container.appendChild(doc.createTextNode(String.valueOf(item)));
        }
    }

    /** One slot's current render: a child scope of the slot's scope, aborted before the next render or with the slot's scope. */
    static final class RenderScope {
        private final Element slot;
        private final AbortSignal parent;
        private AbortSignal.Controller current;
        private EventListener link;

        RenderScope(Element slot, AbortSignal parent) {
            this.slot = slot;
            this.parent = parent;
        }

        void render(Object content) {
            if (current != null) {
                parent.removeEventListener("abort", link);
                current.abort();
            }
            if (parent.isAborted()) {
                current = null;
                return;
            }
            AbortSignal.Controller next = com.nishiyu.enderframelib.api.EnderEngine.createAbortController();
            current = next;
            link = e -> next.abort();
            parent.addEventListener("abort", link);
            renderIn(slot, next.getSignal(), content);
        }
    }
}
