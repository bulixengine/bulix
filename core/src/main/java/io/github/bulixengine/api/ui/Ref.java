package io.github.bulixengine.api.ui;

import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Nullable;

import java.util.function.Consumer;

/**
 * 描いた要素を後で使うための入れ物（{@code ref(r)}。{@link UI#ref} は {@link Consumer} を受けるので、そのまま渡せる）。
 *
 * @param <T> 入れる型（ふつうは {@link io.github.bulixengine.api.dom.Element}）
 */
@ApiStatus.AvailableSince("2.0")
public final class Ref<T> implements Consumer<T> {

    private @Nullable T current;

    /** 今入っているもの（描く前は null）。 */
    @Nullable
    public T get() {
        return current;
    }

    /** 描いたときに呼ばれる。 */
    @Override
    public void accept(@Nullable T value) {
        this.current = value;
    }

    @Override
    public String toString() {
        return "Ref[" + current + "]";
    }
}
