package io.github.bulixengine.api.input;

import io.github.bulixengine.api.frame.ElementHandle;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * フォーカスのある要素（{@link ViewInput#focus}）。作者の {@code id} でなくハンドルで返す。
 *
 * @param element      フォーカスのある要素
 * @param focusVisible キーボードで移したなど、{@code :focus-visible} が当たっているか
 * @param textEntry    キャレットを置いて文字を入れる欄か（ホストは、{@link TextInputHints#password} でなければ IME を有効にし、{@link ViewInput#edit} で状態を読む）
 * @param hints        IME・仮想キーボードへの助言（{@code inputmode} ほか。BX-361D）
 */
@ApiStatus.AvailableSince("2.0")
public record FocusInfo(ElementHandle element, boolean focusVisible, boolean textEntry, TextInputHints hints) {
    public FocusInfo {
        Objects.requireNonNull(element, "element");
        Objects.requireNonNull(hints, "hints");
    }
}
