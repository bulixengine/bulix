package io.github.bulixengine.api.signal;

import org.jetbrains.annotations.Nullable;

import java.util.Objects;

/** 書ける値（{@link WritableSignal}）の節。公開の型は節を継がず、これを持つ（公開の署名に内部の上位の型を出さない）。 */
final class ValueNode<T> extends SignalNode<T> {

    ValueNode(@Nullable T initial) {
        this.value = initial;
    }

    /** 値だけを替える（知らせは呼び手）。変わったら true。 */
    boolean assign(@Nullable T next) {
        if (Objects.equals(value, next)) return false;
        value = next;
        version++;
        return true;
    }

    @Override
    void refresh() {}
}
