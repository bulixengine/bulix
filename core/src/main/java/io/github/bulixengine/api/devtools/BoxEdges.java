package io.github.bulixengine.api.devtools;

import org.jetbrains.annotations.ApiStatus;

/** 箱の四辺の幅（CSS px。margin・border・padding）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public record BoxEdges(double top, double right, double bottom, double left) {}
