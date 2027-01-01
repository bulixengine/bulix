/**
 * {@code api} と {@code core} をつなぐ橋。公開の型（{@code BulixEngine}・{@code View} ほか）は {@code core} を名指さず、ここの口を通して中の実装を呼ぶ。
 *
 * <p><b>主な型</b>: {@link EnginePlatform}（実装は {@code core} の {@code BuiltInEnginePlatform} 1 つ）。利用者は使わない。モジュールの外へ出さず、
 * 互換も約束しない。</p>
 */
package io.github.bulixengine.api_bridge;
