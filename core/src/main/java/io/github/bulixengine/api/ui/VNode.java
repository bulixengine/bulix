package io.github.bulixengine.api.ui;

import io.github.bulixengine.web.Document;
import io.github.bulixengine.web.Element;
import io.github.bulixengine.web.Node;
import io.github.bulixengine.web.AbortSignal;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * A virtual node representing a declarative element, text fragment, or subtree in the UI DSL.
 *
 * <p>A node is mounted within a scope, an {@link AbortSignal}: the subscriptions it makes ({@link State#onChange(java.util.function.Consumer, AbortSignal)})
 * are removed when the signal aborts. {@link UI#watch} gives each render its own signal and aborts it before the next render;
 * mounting without a signal uses the document's lifetime (until the document's {@code Window} receives {@code pagehide}).</p>
 */
@ApiStatus.AvailableSince("1.0")
public interface VNode {

    /**
     * Instantiates this virtual node into a real DOM {@link Node} belonging to the given {@link Document}.
     *
     * @param doc    the owner document
     * @param signal the scope: subscriptions made for this node are removed when it aborts
     * @return the created DOM node, or {@code null} if empty
     */
    @Nullable
    Node mount(Document doc, AbortSignal signal);

    /**
     * Instantiates this virtual node within the document's lifetime (subscriptions go when the view closes or loads another document).
     */
    @Nullable
    default Node mount(Document doc) {
        return mount(doc, Mounts.lifetimeOf(doc));
    }

    /**
     * Instantiates and appends this virtual node into the specified parent {@link Node}.
     *
     * @param parent the parent node (typically an {@link Element} or {@link Document})
     * @return the mounted child {@link Node}, or {@code null} if empty
     */
    @Nullable
    default Node mountInto(Node parent) {
        Document doc = parent instanceof Document d ? d : parent.getOwnerDocument();
        if (doc == null) {
            throw new IllegalStateException("Parent node has no owner document");
        }
        return mountInto(parent, Mounts.lifetimeOf(doc));
    }

    /**
     * Instantiates and appends this virtual node into {@code parent} within the scope {@code signal}.
     */
    @Nullable
    default Node mountInto(Node parent, AbortSignal signal) {
        Document doc = parent instanceof Document d ? d : parent.getOwnerDocument();
        if (doc == null) {
            throw new IllegalStateException("Parent node has no owner document");
        }
        Node child = mount(doc, signal);
        if (child != null) {
            parent.appendChild(child);
        }
        return child;
    }
}
