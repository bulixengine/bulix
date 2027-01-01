package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** 前後の兄弟の要素（DOM Standard §4.2.7 {@code interface mixin NonDocumentTypeChildNode}。Java では上位のインターフェース）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface NonDocumentTypeChildNode {

    @Nullable
    Element getPreviousElementSibling();

    @Nullable
    Element getNextElementSibling();
}
