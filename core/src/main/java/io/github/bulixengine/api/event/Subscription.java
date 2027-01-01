package io.github.bulixengine.api.event;

import org.jetbrains.annotations.ApiStatus;

/** 購読 1 つ（{@link io.github.bulixengine.api.ViewState#watch ViewState#watch}・{@link io.github.bulixengine.api.ViewState#bind ViewState#bind}）。閉じると外れる。ビューを閉じれば全て外れるので、閉じ忘れても残らない。 */
@ApiStatus.AvailableSince("2.0")
@ApiStatus.NonExtendable
public interface Subscription extends AutoCloseable {

    /** 購読を外す（どのスレッドからでも、何度呼んでもよい）。 */
    @Override
    void close();
}
