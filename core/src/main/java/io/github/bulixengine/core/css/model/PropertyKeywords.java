package io.github.bulixengine.core.css.model;

import io.github.bulixengine.core.css.model.CssKeywords.Keyword;

/**
 * キーワードだけを値に取るロングハンドの、算出の値の列挙（M8-4 ④。以前は 22 件を {@code String} の欄に持ち、読み手がそれぞれ
 * 文字列を比べ直していた）。定数名は {@link CssKeywords} と同じ規則で、{@code __} は値の中の空白（{@code COLUMN__DENSE} は
 * {@code column dense}）。古い書き方・順不同の 2 語は {@link #canonical} が算出の値の書き方へ寄せる（{@code tb-rl} は
 * {@code vertical-rl}、{@code distribute} は {@code inter-character}）。
 */
public final class PropertyKeywords {

    private PropertyKeywords() {}

    /** {@code grid-auto-flow}（CSS Grid 2 §7.7。{@code row dense} の算出の値は {@code dense}）。 */
    public enum GridAutoFlow implements Keyword {
        ROW, COLUMN, DENSE, COLUMN__DENSE;

        public boolean column() {
            return this == COLUMN || this == COLUMN__DENSE;
        }

        public boolean dense() {
            return this == DENSE || this == COLUMN__DENSE;
        }
    }

    /** {@code empty-cells}。 */
    public enum EmptyCells implements Keyword { SHOW, HIDE }

    /** {@code font-kerning}。 */
    public enum FontKerning implements Keyword { AUTO, NORMAL, NONE }

    /** {@code hyphens}（M8-6 ②）。 */
    public enum Hyphens implements Keyword { NONE, MANUAL, AUTO }

    /** {@code text-align-last}。 */
    public enum TextAlignLast implements Keyword {
        AUTO, START, END, LEFT, RIGHT, CENTER, JUSTIFY, MATCH_PARENT;

        /** 同じ揃えの {@code text-align} の語（{@link #AUTO} は null。M8-8 ④: レイアウトが名前で引き直さない）。 */
        public TextAlign align() {
            return switch (this) {
                case AUTO -> null;
                case START -> TextAlign.START;
                case END -> TextAlign.END;
                case LEFT -> TextAlign.LEFT;
                case RIGHT -> TextAlign.RIGHT;
                case CENTER -> TextAlign.CENTER;
                case JUSTIFY -> TextAlign.JUSTIFY;
                case MATCH_PARENT -> TextAlign.MATCH_PARENT;
            };
        }
    }

    /** {@code text-justify}（{@code distribute} は {@code inter-character} の古い書き方。CSS Text 3 §6.4）。 */
    public enum TextJustify implements Keyword { AUTO, NONE, INTER_WORD, INTER_CHARACTER, RUBY }

    /** {@code text-wrap-style}。 */
    public enum TextWrapStyle implements Keyword { AUTO, BALANCE, STABLE, PRETTY, AVOID_ORPHANS }

    /**
     * {@code white-space}（CSS Text 4 §3。{@code white-space-collapse} と {@code text-wrap-mode} の組。組は古い 1 語があればその語で
     * 書く: {@code preserve nowrap} は {@code pre}）。
     */
    public enum WhiteSpace implements Keyword {
        NORMAL, NOWRAP, PRE, PRE_WRAP, PRE_LINE, BREAK_SPACES, PRESERVE_BREAKS__NOWRAP, BREAK_SPACES__NOWRAP
    }

    /** {@code word-break}。 */
    public enum WordBreak implements Keyword { NORMAL, BREAK_ALL, KEEP_ALL, MANUAL, AUTO_PHRASE, BREAK_WORD }

    /** {@code line-break}（CSS Text 3 §5.3。M8-16）。 */
    public enum LineBreak implements Keyword { AUTO, LOOSE, NORMAL, STRICT, ANYWHERE }

    /** {@code direction}。 */
    public enum Direction implements Keyword {
        LTR, RTL;

        public boolean rtl() {
            return this == RTL;
        }
    }

    /** {@code writing-mode}（SVG 1.1 の {@code lr}・{@code tb} などは CSS Writing Modes 4 §3.1 の算出の値へ）。 */
    public enum WritingMode implements Keyword { HORIZONTAL_TB, VERTICAL_RL, VERTICAL_LR, SIDEWAYS_RL, SIDEWAYS_LR }

    /** {@code text-orientation}（{@code sideways-right} は {@code sideways}）。 */
    public enum TextOrientation implements Keyword { MIXED, UPRIGHT, SIDEWAYS }

    /** {@code column-fill}。 */
    public enum ColumnFill implements Keyword { AUTO, BALANCE, BALANCE_ALL }

    /** {@code column-span}。 */
    public enum ColumnSpan implements Keyword { NONE, ALL, AUTO }

    /** {@code unicode-bidi}。 */
    public enum UnicodeBidi implements Keyword { NORMAL, EMBED, ISOLATE, BIDI_OVERRIDE, ISOLATE_OVERRIDE, PLAINTEXT }

    /** {@code appearance}（CSS UI 4 §7.1）。 */
    public enum Appearance implements Keyword {
        NONE, AUTO, BASE, BASE_SELECT, SEARCHFIELD, TEXTAREA, CHECKBOX, RADIO, MENULIST, LISTBOX, METER, PROGRESS_BAR, BUTTON,
        TEXTFIELD, MENULIST_BUTTON
    }

    /** {@code position-try-order}。 */
    public enum PositionTryOrder implements Keyword { NORMAL, MOST_WIDTH, MOST_HEIGHT, MOST_BLOCK_SIZE, MOST_INLINE_SIZE }

    /** {@code object-fit}（{@code contain scale-down} は {@code scale-down} と同じ。算出の値も {@code scale-down}）。 */
    public enum ObjectFit implements Keyword { FILL, NONE, CONTAIN, COVER, SCALE_DOWN, COVER__SCALE_DOWN }

    /** {@code image-orientation}（CSS Images 3 §5.4）。{@code from-image} はファイルの向き（EXIF）に直して描き、{@code none} は保存のまま。 */
    public enum ImageOrientation implements Keyword { FROM_IMAGE, NONE }

    /** {@code transform-box}（CSS Transforms 1 §6.2）: 変形の原点と割合の基準の箱。 */
    public enum TransformBox implements Keyword {
        CONTENT_BOX, BORDER_BOX, FILL_BOX, STROKE_BOX, VIEW_BOX;

        /** CSS の箱を持つ要素で内容の箱を指すか（{@code fill-box} は {@code content-box}、残りは境界の箱と読み替える）。 */
        public boolean contentOfCssBox() {
            return this == CONTENT_BOX || this == FILL_BOX;
        }
    }

    /** {@code break-inside}。 */
    public enum BreakInside implements Keyword { AUTO, AVOID, AVOID_PAGE, AVOID_COLUMN, AVOID_REGION }

    /** {@code break-before} / {@code break-after}（CSS Fragmentation 3 §3.1）。 */
    public enum BreakBetween implements Keyword {
        AUTO, AVOID, ALWAYS, ALL, AVOID_PAGE, PAGE, LEFT, RIGHT, RECTO, VERSO, AVOID_COLUMN, COLUMN, AVOID_REGION, REGION;

        /** 段組の列を強制的に分ける値か（ページの強制の区切りは、内側の段組の列の区切りでもある。CSS Fragmentation 3 §3.1）。 */
        public boolean forcesColumn() {
            return switch (this) {
                case ALWAYS, ALL, PAGE, LEFT, RIGHT, RECTO, VERSO, COLUMN -> true;
                default -> false;
            };
        }

        /** 段組の列の区切りを避ける値か。 */
        public boolean avoidsColumn() {
            return this == AVOID || this == AVOID_COLUMN;
        }
    }

    /** {@code mix-blend-mode}。 */
    public enum MixBlendMode implements Keyword {
        NORMAL, MULTIPLY, SCREEN, OVERLAY, DARKEN, LIGHTEN, COLOR_DODGE, COLOR_BURN, HARD_LIGHT, SOFT_LIGHT, DIFFERENCE, EXCLUSION, HUE,
        SATURATION, COLOR, LUMINOSITY, PLUS_DARKER, PLUS_LIGHTER
    }

    /** {@code user-select}。 */
    public enum UserSelect implements Keyword { AUTO, TEXT, NONE, CONTAIN, ALL }

    /** {@code scroll-behavior}。 */
    public enum ScrollBehavior implements Keyword { AUTO, SMOOTH }

    /**
     * 小文字にして空白を 1 つにした値 {@code text} を、型 {@code type} の算出の値の書き方へ寄せる（古い書き方・同じ意味の組）。寄せる先が
     * 無ければ {@code text} のまま。
     */
    static String canonical(Class<?> type, String text) {
        if (type == WritingMode.class) {
            return switch (text) {
                case "lr", "lr-tb", "rl", "rl-tb" -> "horizontal-tb";
                case "tb", "tb-rl" -> "vertical-rl";
                default -> text;
            };
        }
        if (type == TextOrientation.class) return text.equals("sideways-right") ? "sideways" : text;
        if (type == TextJustify.class) return text.equals("distribute") ? "inter-character" : text;
        if (type == GridAutoFlow.class) return text.equals("row dense") || text.equals("dense row") ? "dense" : text;
        if (type == ObjectFit.class) return text.equals("contain scale-down") || text.equals("scale-down contain") ? "scale-down" : text;
        if (type == WhiteSpace.class) return whiteSpace(text);
        return text;
    }

    /** {@code white-space} の組（{@code collapse}・{@code preserve} などと {@code wrap}・{@code nowrap}）を 1 つの書き方へ。 */
    private static String whiteSpace(String text) {
        String collapse = "collapse";
        boolean wrap = true;
        for (String w : text.split(" ")) {
            switch (w) {
                case "collapse", "preserve", "preserve-breaks", "break-spaces" -> collapse = w;
                case "wrap" -> wrap = true;
                case "nowrap" -> wrap = false;
                default -> {
                    return text; // 古い 1 語（normal・pre など）
                }
            }
        }
        return switch (collapse) {
            case "preserve" -> wrap ? "pre-wrap" : "pre";
            case "preserve-breaks" -> wrap ? "pre-line" : "preserve-breaks nowrap";
            case "break-spaces" -> wrap ? "break-spaces" : "break-spaces nowrap";
            default -> wrap ? "normal" : "nowrap";
        };
    }
}
