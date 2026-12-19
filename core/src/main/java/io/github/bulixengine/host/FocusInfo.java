package io.github.bulixengine.host;

import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;

/**
 * フォーカスのある要素（{@link ViewInput#focus}）。作者の {@code id} でなくハンドルで返す。
 *
 * @param element      フォーカスのある要素
 * @param focusVisible キーボードで移したなど、{@code :focus-visible} が当たっているか
 * @param textEntry    キャレットを置いて文字を入れる欄か（ホストは IME を有効にし、{@link ViewInput#edit} で状態を読む）
 */
@ApiStatus.AvailableSince("1.0")
public record FocusInfo(ElementHandle element, boolean focusVisible, boolean textEntry) {
    public FocusInfo {
        Objects.requireNonNull(element, "element");
    }
}
