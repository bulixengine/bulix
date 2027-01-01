package io.github.bulixengine.api.accessibility;

import org.jetbrains.annotations.ApiStatus;

/**
 * 読み上げの木の節の役割（{@link AccessibilityNode#role}。計画書 BX-222A）。WAI-ARIA の役割と、ARIA に名前の無い種類（{@link #TEXT}・{@link #CANVAS}・
 * {@link #VIDEO}・{@link #AUDIO}・{@link #COLOR_WELL}）。作者の書いた {@code role} 属性（正しい最初の値）か、要素の決まり（ARIA in HTML・HTML AAM）で決まる。
 *
 * <p>ARIA に新しい役割が増えれば、ここも増える。{@code switch} には {@code default} を書き、知らない役割は {@link #GENERIC} と同じに読む。</p>
 */
@ApiStatus.AvailableSince("2.0")
public enum AccessibilityRole {
    ALERT, ALERTDIALOG, APPLICATION, ARTICLE, BANNER, BLOCKQUOTE, BUTTON, CAPTION, CELL, CHECKBOX, CODE, COLUMNHEADER, COMBOBOX, COMMENT, COMPLEMENTARY,
    CONTENTINFO, DEFINITION, DELETION, DIALOG, DOCUMENT, EMPHASIS, FEED, FIGURE, FORM,
    /** 役割の無い入れ物（{@code div}・{@code span}・{@code role=none}）。名前・説明・フォーカス・知らせなど、読むものがあるときだけ木に出る。 */
    GENERIC,
    GRID, GRIDCELL, GROUP, HEADING,
    /** 絵（ARIA の {@code image}。前の名前の {@code img} も同じ）。 */
    IMAGE,
    INSERTION, LINK, LIST, LISTBOX, LISTITEM, LOG, MAIN, MARK, MARQUEE, MATH, MENU, MENUBAR, MENUITEM, MENUITEMCHECKBOX, MENUITEMRADIO, METER, NAVIGATION,
    NOTE, OPTION, PARAGRAPH, PROGRESSBAR, RADIO, RADIOGROUP, REGION, ROW, ROWGROUP, ROWHEADER, SCROLLBAR, SEARCH, SEARCHBOX, SECTIONFOOTER, SECTIONHEADER,
    SEPARATOR, SLIDER, SPINBUTTON, STATUS, STRONG, SUBSCRIPT, SUGGESTION, SUPERSCRIPT, SWITCH, TAB, TABLE, TABLIST, TABPANEL, TERM, TEXTBOX, TIME, TIMER,
    TOOLBAR, TOOLTIP, TREE, TREEGRID, TREEITEM,
    /** 文字（{@link AccessibilityNode#name} がその文字。子は無い）。 */
    TEXT(""),
    /** {@code <canvas>}。子は、代わりの中身。 */
    CANVAS(""),
    /** {@code <video>}。 */
    VIDEO(""),
    /** {@code <audio>}。 */
    AUDIO(""),
    /** 色の入力（{@code <input type=color>}。値は {@code #rrggbb}）。 */
    COLOR_WELL("");

    private final String ariaName;

    AccessibilityRole() {
        this.ariaName = name().toLowerCase(java.util.Locale.ROOT);
    }

    AccessibilityRole(String ariaName) {
        this.ariaName = ariaName;
    }

    /** ARIA の役割の名前（{@code role} 属性に書く語。{@code "button"} など）。ARIA に名前の無い種類は空。 */
    public String ariaName() {
        return ariaName;
    }
}
