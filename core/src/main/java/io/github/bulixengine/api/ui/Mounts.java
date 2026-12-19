package io.github.bulixengine.api.ui;

import io.github.bulixengine.web.AbortController;
import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.AbortSignal;
import io.github.bulixengine.web.Text;
import io.github.bulixengine.web.CharacterData;
import io.github.bulixengine.web.AddEventListenerOptions;
import io.github.bulixengine.web.Window;
import io.github.bulixengine.web.EventListener;

import java.util.stream.Stream;

/**
 * Mounting within a scope (plan M6a-0): the {@link AbortSignal} a subtree is mounted in owns the subscriptions made for it.
 * {@link UI#mount} and {@link UI#render} without a scope use the document's lifetime; {@link UI#watch} gives each render a child
 * scope ({@link RenderScope}).
 */
final class Mounts {

    private Mounts() {}

    /**
     * The document's lifetime: bindings made outside a mount (imperative {@code bind*}, {@link UI#render}) last until the view closes or
     * loads another document, which fires {@code pagehide} at the document's {@link Window}.
     */
    static AbortSignal lifetimeOf(Node node) {
        Document doc = node instanceof Document d ? d : node.getOwnerDocument();
        if (doc == null) throw new IllegalArgumentException("Node has no owner document: " + node);
        Window window = doc.getDefaultView();
        AbortController lifetime = window.newAbortController();
        window.addEventListener("pagehide", e -> lifetime.abort(),
                AddEventListenerOptions.builder().once(true).signal(lifetime.getSignal()).build());
        return lifetime.getSignal();
    }

    /**
     * Sets the text of {@code node}, reusing its only child when that is a non-empty {@link Text} (only the character data changes, so the
     * layout patches the line in place). Otherwise the same as {@link Node#setTextContent}.
     */
    static void updateText(Node node, String text) {
        String next = text != null ? text : "";
        if (node instanceof CharacterData data) {
            if (!next.equals(data.getData())) data.setData(next);
            return;
        }
        if (node.getFirstChild() instanceof Text t && t == node.getLastChild() && !t.getData().isEmpty()
                && text != null && !text.isEmpty()) {
            if (!t.getData().equals(text)) t.setData(text);
            return;
        }
        node.setTextContent(text);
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
        private AbortController current;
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
            Document doc = slot.getOwnerDocument();
            AbortController next = doc.getDefaultView().newAbortController();
            current = next;
            link = e -> next.abort();
            parent.addEventListener("abort", link);
            renderIn(slot, next.getSignal(), content);
        }
    }
}
