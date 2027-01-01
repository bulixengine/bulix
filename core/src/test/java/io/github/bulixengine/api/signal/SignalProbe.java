package io.github.bulixengine.api.signal;

/** 試験が、公開していない購読の数を読む口（購読が残らないことを確かめる）。 */
public final class SignalProbe {
    private SignalProbe() {}

    public static int subscriberCount(Signal<?> signal) {
        return Signals.subscriberCount(signal);
    }
}
