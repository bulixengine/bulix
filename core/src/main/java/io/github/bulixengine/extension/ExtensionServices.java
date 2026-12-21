package io.github.bulixengine.extension;

import org.jetbrains.annotations.ApiStatus;

/** ホストの値を渡す口（{@link ExtensionContext#services}）。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ExtensionServices {

    /**
     * 型 {@code type} の値として {@code service} を置く（{@code view.extensions().require(type)} で引く。このビューにだけ見える）。
     *
     * @throws IllegalStateException 同じ型を他の拡張（またはこの拡張）が置いた
     */
    <T> void provide(Class<T> type, T service);
}
