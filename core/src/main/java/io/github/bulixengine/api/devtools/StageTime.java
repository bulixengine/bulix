package io.github.bulixengine.api.devtools;

import org.jetbrains.annotations.ApiStatus;

/**
 * 1 つの段の時間（{@link Inspector#stages}。ミリ秒）。中央値と 95 パーセンタイルは直近の 1024 回から。
 *
 * @param stage 段の名前（{@code box-tree}・{@code layout}・{@code paint-tree}・{@code paint(cpu)}・{@code gpu} ほか）
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.Experimental
public record StageTime(String stage, long count, double meanMs, double p50Ms, double p95Ms, double maxMs, double totalMs) {}
