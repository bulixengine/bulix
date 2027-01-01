package io.github.bulixengine.api.cssom;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/** 規則の並び（CSSOM §6.4.1 CSSRuleList）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface CSSRuleList extends Iterable<CSSRule> {

    int getLength();

    @Nullable
    CSSRule item(int index);
}
