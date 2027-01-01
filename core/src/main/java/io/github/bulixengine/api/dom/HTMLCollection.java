package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * An ordered collection of {@link Element} objects, conforming to the DOM Standard.
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface HTMLCollection extends Iterable<Element> {

    /**
     * Returns the number of elements in the collection.
     */
    int getLength();

    /**
     * Returns the element at the specified index in the collection, or {@code null} if index is out of bounds.
     */
    @Nullable
    Element item(int index);

    /**
     * Returns the first element with the specified ID or name attribute, or {@code null} if no match is found.
     */
    @Nullable
    Element namedItem(String name);
}
