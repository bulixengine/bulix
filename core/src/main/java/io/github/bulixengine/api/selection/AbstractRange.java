package io.github.bulixengine.api.selection;

import io.github.bulixengine.api.dom.Node;
import org.jetbrains.annotations.ApiStatus;

/**
 * 始点と終点の境界点（節とオフセット）を持つ範囲の共通の型（WHATWG DOM Standard §5.3 {@code AbstractRange}）。
 * 生きた範囲（{@link Range}）と静的な範囲（{@link StaticRange}）が継承する。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface AbstractRange {

    Node getStartContainer();

    int getStartOffset();

    Node getEndContainer();

    int getEndOffset();

    boolean isCollapsed();
}
