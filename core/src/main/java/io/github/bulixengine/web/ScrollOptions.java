package io.github.bulixengine.web;

import org.jetbrains.annotations.ApiStatus;

/** スクロールの動き方（CSSOM View §3 {@code dictionary ScrollOptions}。M6f-12）。 */
@ApiStatus.AvailableSince("2.0")
public sealed class ScrollOptions permits ScrollIntoViewOptions {

    private String behavior = "auto";

    public ScrollOptions() {}

    /** 動き方（既定は {@code "auto"}: 動かす箱の {@code scroll-behavior} に従う）。 */
    public String getBehavior() {
        return behavior;
    }

    /**
     * 動き方を決める。{@code "instant"} はすぐに、{@code "smooth"} は減速して動かす。
     *
     * @throws IllegalArgumentException {@code "auto"}・{@code "instant"}・{@code "smooth"} のどれでもない（{@code TypeError} に当たる）
     */
    public ScrollOptions setBehavior(String behavior) {
        this.behavior = switch (behavior) {
            case "auto", "instant", "smooth" -> behavior;
            default -> throw new IllegalArgumentException("ScrollBehavior でない: " + behavior);
        };
        return this;
    }
}
