package io.github.bulixengine.core.l2_document.css.computed_style;

import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords;
import io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords;
import io.github.bulixengine.core.l2_document.css.property_values.text_and_font.TextOrientation;

/**
 * 書字方向（{@code writing-mode}）と字形の向き（{@code text-orientation}）の読み取り（CSS Writing Modes 4）。
 *
 * <p>縦書きは論理の座標で組む（BX-307）。レイアウトは箱の書字方向の論理の軸（x は行の左〔line-left〕から、y はブロックの始め
 * 〔block-start〕から）で組み、描画への出口（{@code WritingModeConverter}）が物理の座標へ写す。座標の写し方は 4 種類（{@link #coordinates}）:
 * 横書き、{@code vertical-rl} と {@code sideways-rl}（行は右から左へ積み、行の左は上）、{@code vertical-lr}（行は左から右へ積み、行の左は上）、
 * {@code sideways-lr}（行は左から右へ積み、行の左は下）。座標の写し方が親と違う箱が書字方向の根になる。</p>
 */
public final class WritingModes {
    private WritingModes() {}

    public static final int HORIZONTAL = 0;
    public static final int VERTICAL_RL = 1;
    public static final int VERTICAL_LR = 2;
    public static final int SIDEWAYS_RL = 3;
    public static final int SIDEWAYS_LR = 4;

    /** {@code writing-mode} の値を上の定数へ。未知・{@code horizontal-tb} は {@link #HORIZONTAL}。 */
    public static int flowOf(String value) {
        return value == null ? HORIZONTAL : flowOf(CssKeywords.parse(PropertyKeywords.WritingMode.class, value));
    }

    /** {@code writing-mode} の算出の値から（{@code null} は横書き）。 */
    public static int flowOf(PropertyKeywords.WritingMode value) {
        return switch (value == null ? PropertyKeywords.WritingMode.HORIZONTAL_TB : value) {
            case HORIZONTAL_TB -> HORIZONTAL;
            case VERTICAL_RL -> VERTICAL_RL;
            case VERTICAL_LR -> VERTICAL_LR;
            case SIDEWAYS_RL -> SIDEWAYS_RL;
            case SIDEWAYS_LR -> SIDEWAYS_LR;
        };
    }

    public static int flowOf(ComputedStyle style) {
        return style == null ? HORIZONTAL : flowOf(style.typed().inherited.writingMode);
    }

    public static boolean isVertical(ComputedStyle style) {
        return flowOf(style) != HORIZONTAL;
    }

    /** 書字方向 {@code flow}（上の定数）が縦書き（インラインの軸が縦）か。 */
    public static boolean isVertical(int flow) {
        return flow != HORIZONTAL;
    }

    /**
     * 座標の写し方（論理の座標から物理の座標へ）の種類。{@code sideways-rl} は {@code vertical-rl} と同じ（字形の向きだけが違う）。
     * 写し方が親の内容と違う箱は書字方向の根になる（独立した整形コンテキスト。CSS Writing Modes 4 §3.1）。
     */
    public static int coordinates(int flow) {
        return flow == SIDEWAYS_RL ? VERTICAL_RL : flow;
    }

    /** 2 つの書字方向のインラインの軸が直交するか（横書きと縦書き）。 */
    public static boolean orthogonal(int a, int b) {
        return isVertical(a) != isVertical(b);
    }

    /** ブロックの始めが物理の右か（{@code vertical-rl}・{@code sideways-rl}。行は右から左へ積む）。 */
    public static boolean blockFromRight(int flow) {
        return flow == VERTICAL_RL || flow == SIDEWAYS_RL;
    }

    /** 行の左（line-left）が物理の下か（{@code sideways-lr}。字は下から上へ読む）。 */
    public static boolean lineLeftAtBottom(int flow) {
        return flow == SIDEWAYS_LR;
    }

    /** インラインの始めが、物理の右（横書き）か下（縦書き）か。値の幅を持つ部品（つまみ）の最小の側もここ。 */
    public static boolean inlineFromEnd(int flow, boolean rtl) {
        return rtl != lineLeftAtBottom(flow);
    }

    public static TextOrientation orientationOf(ComputedStyle style) {
        return orientationOf(style == null ? null : style.typed().inherited.textOrientation);
    }

    /** {@code text-orientation} の算出の値から字形の向き。 */
    public static TextOrientation orientationOf(PropertyKeywords.TextOrientation v) {
        if (v == null) return TextOrientation.MIXED;
        return switch (v) {
            case MIXED -> TextOrientation.MIXED;
            case UPRIGHT -> TextOrientation.UPRIGHT;
            case SIDEWAYS -> TextOrientation.SIDEWAYS;
        };
    }

    /**
     * 書字方向 {@code flow} の行に置いたこのスタイルの文字を、字ごとに正立させることがあるか。{@code sideways-*} の書字方向と
     * {@code text-orientation: sideways} は全て寝かせるので無い。横書きの行では無い。
     */
    public static boolean usesUpright(int flow, ComputedStyle style) {
        if (flow != VERTICAL_RL && flow != VERTICAL_LR) return false;
        return orientationOf(style) != TextOrientation.SIDEWAYS;
    }

    /** {@link #usesUpright(int, ComputedStyle)} の型付きスタイル版（レイアウトが測るとき）。 */
    public static boolean usesUpright(int flow, Style style) {
        if (flow != VERTICAL_RL && flow != VERTICAL_LR) return false;
        return orientationOf(style.inherited.textOrientation) != TextOrientation.SIDEWAYS;
    }

    /** {@code mixed} で正立させる文字（全角・かな・漢字・ハングル・絵文字など）か。 */
    public static boolean isUprightByDefault(int cp) {
        return (cp >= 0x2E80 && cp <= 0xA4CF)          // CJK 部首〜イ族・かな・CJK 記号・漢字
                || (cp >= 0xAC00 && cp <= 0xD7AF)      // ハングル音節
                || (cp >= 0xF900 && cp <= 0xFAFF)      // CJK 互換漢字
                || (cp >= 0xFE30 && cp <= 0xFE4F)      // CJK 互換形
                || (cp >= 0xFF00 && cp <= 0xFF60)      // 全角形
                || (cp >= 0xFFE0 && cp <= 0xFFE6)
                || (cp >= 0x1F000 && cp <= 0x1FAFF)    // 絵文字
                || (cp >= 0x20000 && cp <= 0x3FFFF);   // 拡張漢字
    }

    /** 文字 {@code cp} をこのスタイルで正立させるか。 */
    public static boolean isUpright(TextOrientation o, int cp) {
        return switch (o) {
            case UPRIGHT -> true;
            case SIDEWAYS -> false;
            case MIXED -> isUprightByDefault(cp);
        };
    }
}
