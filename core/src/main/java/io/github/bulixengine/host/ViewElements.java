package io.github.bulixengine.host;

import io.github.bulixengine.web.Element;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * 要素とハンドルの行き来（PUBLIC_API_DESIGN の M6f-4。{@link View#elements}）。どちらも論理の側だけ（{@link View#window} と同じ条件。
 * 違反は {@link IllegalStateException}）。
 */
@ApiStatus.AvailableSince("1.0")
@ApiStatus.NonExtendable
public interface ViewElements {

    /**
     * 今の文書に繋がっている要素 {@code element} のハンドル（同じ要素なら何度呼んでも等しい値）。
     *
     * @throws IllegalArgumentException このビューの今の文書に繋がっていない要素（他のビュー・前の文書・外した要素・作っただけの要素）
     */
    ElementHandle handle(Element element);

    /** ハンドルの要素（他のビュー・前の文書の世代・文書から外した要素なら空）。 */
    Optional<Element> resolve(ElementHandle handle);
}
