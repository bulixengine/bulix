package io.github.bulixengine.api.cssom;

import org.jetbrains.annotations.ApiStatus;

/** スタイル規則（CSSOM §6.4.3 CSSStyleRule）。宣言は読み取り専用（書き換えは規則を入れ直す）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CSSStyleRule extends CSSRule {

    /** セレクタの直列化（{@code selectorText}）。 */
    String getSelectorText();

    /** 宣言（{@code style}）。読み取り専用で、書き換えると {@code NoModificationAllowedError}。 */
    CSSStyleDeclaration getStyle();
}
