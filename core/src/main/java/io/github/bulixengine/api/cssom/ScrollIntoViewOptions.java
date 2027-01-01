package io.github.bulixengine.api.cssom;

import org.jetbrains.annotations.ApiStatus;

/**
 * {@link io.github.bulixengine.api.dom.Element#scrollIntoView(ScrollIntoViewOptions) Element#scrollIntoView(ScrollIntoViewOptions)} の、箱の中での揃え方（CSSOM View §6.1 {@code dictionary ScrollIntoViewOptions}。BX-376）。
 *
 * <p>{@code block} は行を積む向き（横書きなら縦）、{@code inline} は行の中の向き（横書きなら横）で、どちらも動かす要素の {@code writing-mode} と {@code direction} で決まる。
 * 値は {@code "start"}・{@code "center"}・{@code "end"} と、もう見えていれば動かさず、見えていなければ近い側の端に揃える {@code "nearest"}。</p>
 */
@ApiStatus.AvailableSince("2.0")
public final class ScrollIntoViewOptions extends ScrollOptions {

    private String block = "start";
    private String inline = "nearest";

    public ScrollIntoViewOptions() {}

    @Override
    public ScrollIntoViewOptions setBehavior(String behavior) {
        super.setBehavior(behavior);
        return this;
    }

    /** 行を積む向きの揃え方（既定は {@code "start"}）。 */
    public String getBlock() {
        return block;
    }

    /** @throws IllegalArgumentException 揃え方の名前でない（{@code TypeError} に当たる） */
    public ScrollIntoViewOptions setBlock(String block) {
        this.block = checked(block);
        return this;
    }

    /** 行の中の向きの揃え方（既定は {@code "nearest"}）。 */
    public String getInline() {
        return inline;
    }

    /** @throws IllegalArgumentException 揃え方の名前でない（{@code TypeError} に当たる） */
    public ScrollIntoViewOptions setInline(String inline) {
        this.inline = checked(inline);
        return this;
    }

    private static String checked(String position) {
        return switch (position) {
            case "start", "center", "end", "nearest" -> position;
            default -> throw new IllegalArgumentException("ScrollLogicalPosition でない: " + position);
        };
    }
}
