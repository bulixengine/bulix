package io.github.bulixengine.api.dom;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * 子を持つ節の操作（DOM Standard §4.2.6 {@code interface mixin ParentNode}）。{@link Document}・{@link DocumentFragment}・{@link Element}
 * が含む。Web IDL の mixin は型ではないが、Java では同じ口を共有する上位のインターフェースにする（対応表の「Java の表記差」）。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ParentNode {

    /** 子の要素（{@code children}。生きた集まり）。 */
    HTMLCollection getChildren();

    @Nullable
    Element getFirstElementChild();

    @Nullable
    Element getLastElementChild();

    int getChildElementCount();

    /** 先頭に入れる（{@code prepend}）。 */
    void prepend(Node... nodes);

    /** 末尾に入れる（{@code append}）。 */
    void append(Node... nodes);

    /** 子を全て入れ替える（{@code replaceChildren}）。 */
    void replaceChildren(Node... nodes);

    /** 子孫で最初にセレクタに合う要素（{@code querySelector}）。 */
    @Nullable
    Element querySelector(String selectors);

    /** 子孫でセレクタに合う要素（{@code querySelectorAll}。取得した時点の静的な並び）。 */
    NodeList querySelectorAll(String selectors);
}
