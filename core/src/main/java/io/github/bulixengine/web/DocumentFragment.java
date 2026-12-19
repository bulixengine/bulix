package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;

/** 親を持たない軽い文書（DOM Standard §4.7 DocumentFragment）。 */
@ApiStatus.AvailableSince("1.0")
public interface DocumentFragment extends Node, NonElementParentNode, ParentNode {
}
