package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

/**
 * HTML の要素（HTML §3.2.8 HTMLElement と CSSOM View §7.2 の拡張）。このエンジンの要素は全てこの型を実装し、種類の決まった要素
 * （{@code input}・{@code video} ほか）はその型（{@link HTMLInputElement}・{@link HTMLVideoElement} ほか）を実装する。型は
 * {@code createElement}・HTML の解析・複製・照会のどれで得ても同じ。
 */
@ApiStatus.AvailableSince("2.0")
public interface HTMLElement extends Element {

    /** 最も近い位置指定（{@code position} が static 以外）の祖先（{@code offsetParent}）。無ければ null。 */
    @Nullable
    Element getOffsetParent();

    /** {@link #getOffsetParent()} の padding edge から border edge までの距離（{@code offsetTop}）。 */
    int getOffsetTop();

    int getOffsetLeft();

    /** border box の幅（{@code offsetWidth}。px を四捨五入）。 */
    int getOffsetWidth();

    int getOffsetHeight();
}
