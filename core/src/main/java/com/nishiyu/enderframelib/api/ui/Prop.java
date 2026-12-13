package com.nishiyu.enderframelib.api.ui;

import com.nishiyu.enderframelib.api.dom.Element;
import com.nishiyu.enderframelib.api.event.AbortSignal;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Represents an attribute, style, event listener, or property applied to an {@link Element}.
 */
@FunctionalInterface
@ApiStatus.AvailableSince("1.0")
public interface Prop {

    /**
     * Applies this property configuration to the given mounted {@link Element}.
     *
     * @param element the element to configure
     */
    void apply(@NotNull Element element);

    /**
     * Applies this property within the scope {@code signal}. Properties that subscribe to a {@link State} implement this and
     * tie their subscriptions to the signal ({@link #bound}); the default ignores the scope.
     */
    default void apply(@NotNull Element element, @NotNull AbortSignal signal) {
        apply(element);
    }

    /**
     * A property that subscribes: {@code body} gets the scope it is applied in. Applied without a scope ({@link #apply(Element)}),
     * it uses the element's document {@link com.nishiyu.enderframelib.api.dom.Document#getLifetimeSignal() lifetime}.
     */
    static Prop bound(java.util.function.BiConsumer<Element, AbortSignal> body) {
        java.util.Objects.requireNonNull(body, "body");
        return new Prop() {
            @Override
            public void apply(@NotNull Element element) {
                body.accept(element, element.getOwnerDocument().getLifetimeSignal());
            }

            @Override
            public void apply(@NotNull Element element, @NotNull AbortSignal signal) {
                body.accept(element, signal);
            }
        };
    }
}
