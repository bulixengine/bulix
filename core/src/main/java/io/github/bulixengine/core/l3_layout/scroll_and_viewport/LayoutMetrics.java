package io.github.bulixengine.core.l3_layout.scroll_and_viewport;

import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleFacts;

import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l1_base.text.text_types.FontFace;
import io.github.bulixengine.core.l1_base.text.text_types.FontStyle;


/**
 * レイアウト全体で共有する定数と、文字列まわりの小さな共通処理。
 *
 * 空白の畳み方は {@code core.l1_base.text.WhiteSpaceProcessing}、折り返しと行の組み立ては {@code core.l3_layout.inline_layout.InlineFlow} が持つ。
 */
public final class LayoutMetrics {

    /** 「幅の制約が無い」ことを表す十分大きな幅。 */
    public static final int UNBOUNDED_WIDTH = 9999;

    /** 置換要素のサイズが取得できなかったときの既定サイズ（px）。 */
    public static final int FALLBACK_REPLACED_SIZE = 16;
    /** リモート画像のサイズが未取得のときの暫定サイズ（px）。 */
    public static final int PENDING_IMAGE_SIZE = 32;

    private LayoutMetrics() {}

    /**
     * font-weight が太字扱いになる値。書体は通常の 1 面だけなので、600 以上は太字を合成する
     * （CSS Fonts 4 §5.2）。何が壊れていたか: 以前は 600（semibold）を通常の太さで描いていた。
     */
    public static boolean isBold(ComputedStyle style) {
        return style.typed().inherited.fontWeight >= 600;
    }

    /**
     * 1 行が占める高さ（px）。
     */
    public static float lineHeightPx(ComputedStyle style, FontFace face, FontStyle font) {
        StyleFacts facts = style.facts();
        return switch (facts.lineHeightKind) {
            case ComputedStyle.LH_PX -> LayoutUnit.snap(facts.lineHeightValue);
            case ComputedStyle.LH_NUMBER -> LayoutUnit.snap(facts.lineHeightValue * font.fontSizePx());
            default -> LayoutUnit.snap(face.normalLineHeight(font));
        };
    }
}
