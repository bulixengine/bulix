package io.github.bulixengine.host;

import io.github.bulixengine.extension.Extension;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;

/**
 * ビューに入れた拡張と、拡張が置いたホストの値（{@code ExtensionServices#provide}）の読み口（{@link View#extensions}）。ビューを作るときに
 * 確定し、開いている間は変わらない。閉じたビューは拡張と値を手放し、どの型も空になる（{@link #require} は {@link IllegalStateException}）。
 * どのスレッドからでもよい。他のビューの拡張の値は見えない。
 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface ViewExtensions {

    /** 型 {@code type} の値。無ければ空。 */
    <T> Optional<T> find(Class<T> type);

    /**
     * 型 {@code type} の値。
     *
     * @throws java.util.NoSuchElementException どの拡張も置いていない
     */
    default <T> T require(Class<T> type) {
        return find(type).orElseThrow(() -> new java.util.NoSuchElementException("このビューの拡張は " + type.getName() + " を置いていない"));
    }

    /** 入れた拡張（{@link Extension#install} を呼んだ順。エンジンの既定 → ビューで足したもの）。 */
    List<Extension> installed();
}
