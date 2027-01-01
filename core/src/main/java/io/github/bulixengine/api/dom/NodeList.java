package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * An ordered collection of {@link Node} elements, conforming to the DOM Standard.
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface NodeList extends Iterable<Node> {

    /**
     * Returns the number of nodes in the collection.
     */
    int getLength();

    /**
     * Returns the node at the specified index in the collection, or {@code null} if index is out of bounds.
     */
    @Nullable
    Node item(int index);
}
