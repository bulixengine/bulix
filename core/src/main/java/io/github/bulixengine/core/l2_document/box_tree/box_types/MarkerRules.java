package io.github.bulixengine.core.l2_document.box_tree.box_types;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_types.CounterLists;
import io.github.bulixengine.core.l2_document.css.GeneratedContentStyles;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;

/**
 * リスト項目のマーカーの規則のうち、箱のスタイルと種類だけで決まるもの（純粋な関数）。マーカーの箱を作るのは {@code MarkerBoxes}。
 */
public final class MarkerRules {
    /** 番号に依らないマーカー（数え直さない）。 */
    public static final int NO_ORDINAL = Integer.MIN_VALUE;

    private MarkerRules() { }
    /** {@code display} が {@code list-item} を含むか（マーカーを持つ箱）。 */
    public static boolean listItem(Style st) {
        return st.box.display != null && st.box.display.listItem();
    }

    /**
     * 種類 {@code kind}・スタイル {@code owner} の項目のマーカーを流れの中に置くか: {@code list-style-position: inside} か、行の中のインラインの項目
     * （{@code display: inline list-item}。外側に置く箱の端が無い。CSS Lists 3 §3.4。BX-345 ㉓）。
     */
    public static boolean inside(BoxKind kind, Style owner) {
        return kind == BoxKind.INLINE || GeneratedContentStyles.markerInside(owner);
    }

    /**
     * 箱のスタイル {@code st} の中の項目を、外の {@code list-item} カウンタと分けて数えるか: 実体を作る（{@code ol}・{@code ul}・{@code menu} は
     * UA の規則が作る）か、{@code contain: style}（箱の木の {@code Counters#mark}）。
     */
    public static boolean ownsNumbers(Style st) {
        return st != null && (CounterLists.listItem(st.rare.counterReset, 0, false) != null || (st.facts.containment & ComputedStyle.CONTAIN_STYLE) != 0);
    }
}
