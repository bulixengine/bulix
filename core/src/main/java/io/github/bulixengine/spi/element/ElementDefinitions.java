package io.github.bulixengine.spi.element;

import org.jetbrains.annotations.ApiStatus;

/** 独自要素の定義の口（{@link io.github.bulixengine.spi.ExtensionContext#elements ExtensionContext#elements}）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ElementDefinitions {

    /**
     * タグ {@code tag} の定義を始める（{@link ElementSpec#register} で確定する）。名前は HTML の独自要素の名前の規則に従う: ASCII の
     * 小文字で始まり、{@code -} を含み、大文字を含まない（{@code game-avatar}）。{@code font-face} などの予約された名前とエンジンの標準の
     * 要素（{@code viewport-3d}）は使えない。
     *
     * @throws IllegalArgumentException 名前が規則に合わない
     */
    ElementSpec define(String tag);
}
