package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;

/**
 * 親の子としての操作（DOM Standard §4.2.8 {@code interface mixin ChildNode}）。{@link Element}・{@link CharacterData} が含む
 * （Java では上位のインターフェース）。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ChildNode {

    /** 自分の前に入れる（{@code before}）。 */
    void before(Node... nodes);

    /** 自分の後に入れる（{@code after}）。 */
    void after(Node... nodes);

    /** 自分を {@code nodes} に置き換える（{@code replaceWith}）。 */
    void replaceWith(Node... nodes);

    /** 親から外す（{@code remove}）。 */
    void remove();
}
