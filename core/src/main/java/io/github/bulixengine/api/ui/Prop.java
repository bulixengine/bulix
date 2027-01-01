package io.github.bulixengine.api.ui;

import io.github.bulixengine.api.dom.Element;
import org.jetbrains.annotations.ApiStatus;

/**
 * 要素へ掛ける属性・スタイル・イベント（{@link UI#id}・{@link UI#className}・{@link UI#onClick} ほか）。利用者の静的な指定は
 * {@code el -> el.setAttribute(...)} のように書ける。値に結ぶ指定は {@link UI#bind} で作る（購読は描いた {@link Mount} が持つ）。
 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface Prop {

    /** 描くときに 1 回、作った要素へ掛ける。 */
    void apply(Element element);
}
