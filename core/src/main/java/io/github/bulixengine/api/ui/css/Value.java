package io.github.bulixengine.api.ui.css;

import org.jetbrains.annotations.ApiStatus;

/**
 * 型 {@code T} の値として使えるもの: {@code T} そのもの（{@link Length}・{@link Color}・{@link Time}）か、
 * {@code T} を取るカスタムプロパティ（{@link CustomProperty}。{@code var(--name)}）。プロパティ関数はこれを受けるので、値とカスタムプロパティを
 * 同じ引数に渡せる。
 *
 * @param <T> 値の型
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Value<T extends CssValue> extends CssValue {
}
