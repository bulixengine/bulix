package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** id による照会（DOM Standard §4.2.4 {@code interface mixin NonElementParentNode}。Java では上位のインターフェース）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface NonElementParentNode {

    /** {@code id} が一致する最初の子孫の要素（{@code getElementById}）。 */
    @Nullable
    Element getElementById(String elementId);
}
