package io.github.bulixengine.core.l4_paint.paint_item.item_content;

/**
 * 画像およびメディア要素のフィットモード（object-fit）。
 */
public enum ImageFitMode {
    FILL,
    CONTAIN,
    COVER,
    SCALE_DOWN,
    NONE,
    /** {@code cover scale-down}: {@code cover} と {@code none} の小さい方（CSS Images 4 §5.5）。 */
    COVER_SCALE_DOWN;

    /** {@code object-fit} の算出の値から（{@code null} は {@code fill}）。 */
    public static ImageFitMode of(io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.ObjectFit fit) {
        return switch (fit == null ? io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.ObjectFit.FILL : fit) {
            case FILL -> FILL;
            case NONE -> NONE;
            case CONTAIN -> CONTAIN;
            case COVER -> COVER;
            case SCALE_DOWN -> SCALE_DOWN;
            case COVER__SCALE_DOWN -> COVER_SCALE_DOWN;
        };
    }
}
