package io.github.bulixengine.spi.element;

import io.github.bulixengine.api.dom.Element;
import org.jetbrains.annotations.ApiStatus;

/** 要素の振る舞いを作る（{@code Tooltip::new} のように、要素を受け取るコンストラクターを渡す）。 */
@ApiStatus.AvailableSince("2.0")
@FunctionalInterface
public interface BehaviorFactory {

    /** {@code element} の振る舞い（論理の側で、要素が最初につながったときに 1 回だけ呼ぶ）。 */
    ElementBehavior create(Element element);
}
