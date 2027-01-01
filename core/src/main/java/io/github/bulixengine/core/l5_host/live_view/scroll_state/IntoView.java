package io.github.bulixengine.core.l5_host.live_view.scroll_state;

import io.github.bulixengine.api.cssom.ScrollIntoViewOptions;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;

/**
 * {@code scrollIntoView} の、物理の 1 つの軸の揃え方（CSSOM View §6.1「determine the scroll-into-view position」。BX-376）。指定は論理の向きなので、動かす要素の
 * 書字方向で物理の端へ直す（Chrome と同じ。{@code chrome-scroll-into-view.txt}）。
 */
public enum IntoView {
    START, CENTER, END, NEAREST;

    /** 要素のスタイル {@code style} と指定 {@code o} の、横（{@code horizontal}）か縦の軸の揃え方。 */
    public static IntoView of(ScrollIntoViewOptions o, Style style, boolean horizontal) {
        int flow = style == null ? 0 : WritingModes.flowOf(style.inherited.writingMode);
        boolean block = horizontal == WritingModes.isVertical(flow);
        IntoView at = switch (block ? o.getBlock() : o.getInline()) {
            case "start" -> START;
            case "center" -> CENTER;
            case "end" -> END;
            default -> NEAREST;
        };
        boolean rtl = style != null && style.facts.rtl;
        boolean reversed = block ? WritingModes.blockFromRight(flow) : rtl != WritingModes.lineLeftAtBottom(flow);
        return !reversed ? at : at == START ? END : at == END ? START : at;
    }

    /** 箱の見える範囲（{@code box} から {@code room}）の中の、要素（{@code at} から {@code size}）を揃えるために進める量。 */
    public float shift(float at, float size, float box, float room) {
        float start = at - box, end = start + size - room; // それぞれの端に揃える量
        return switch (this) {
            case START -> start;
            case END -> end;
            case CENTER -> (start + end) / 2;
            case NEAREST -> start < 0 == end > 0 ? 0 : start < 0 == size <= room ? start : end; // 両方の端の中か外なら、もう見えている
        };
    }
}
