package io.github.bulixengine.api.observer;

import io.github.bulixengine.api.dom.Node;
import io.github.bulixengine.api.dom.NodeList;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * Represents an individual DOM mutation observed by a {@link MutationObserver}.
 *
 * <p>Conforms to WHATWG DOM Standard §4.3 Record.</p>
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface MutationRecord {

    /**
     * Returns "attributes" if it was an attribute mutation, "characterData" if it was a mutation to a CharacterData node,
     * and "childList" if it was a mutation to the tree of nodes.
     */
    String getType();

    /**
     * Returns the node the mutation affected, depending on the {@link #getType()}.
     */
    Node getTarget();

    /**
     * Return the nodes added and removed.
     */
    NodeList getAddedNodes();

    /**
     * Return the nodes removed.
     */
    NodeList getRemovedNodes();

    /**
     * Return the previous and next siblings of the added or removed nodes, or {@code null}.
     */
    @Nullable
    Node getPreviousSibling();

    /**
     * Return the next sibling of the added or removed nodes, or {@code null}.
     */
    @Nullable
    Node getNextSibling();

    /**
     * Returns the local name of the changed attribute, or {@code null}.
     */
    @Nullable
    String getAttributeName();

    /**
     * The return value depends on type. For "attributes", it is the value of the changed attribute before the change.
     * For "characterData", it is the data of the changed node before the change. For "childList", it is {@code null}.
     */
    @Nullable
    String getOldValue();
}
