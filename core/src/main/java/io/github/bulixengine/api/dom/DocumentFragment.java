package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;

/** 親を持たない軽い文書（DOM Standard §4.7 DocumentFragment）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface DocumentFragment extends Node, NonElementParentNode, ParentNode {
}
