package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;

/** {@link DataTransferItem#getAsString} のコールバック（HTML §6.11.3 {@code callback FunctionStringCallback}。BX-361F）。 */
@FunctionalInterface
@ApiStatus.AvailableSince("2.0")
public interface FunctionStringCallback {

    void call(String data);
}
