package io.github.bulixengine.core.l2_document.css.keyword_types;

import java.util.Locale;

/** {@code display} の内側の表示型（{@code <display-inside>}）と表・ruby の内部の表示型（{@code <display-internal>}。{@link CssDisplay}）。 */
public enum DisplayInside {
    FLOW, FLOW_ROOT, FLEX, GRID, GRID_LANES, TABLE, RUBY, MATH, WEBKIT_BOX,
    TABLE_ROW_GROUP, TABLE_HEADER_GROUP, TABLE_FOOTER_GROUP, TABLE_ROW, TABLE_CELL, TABLE_COLUMN_GROUP, TABLE_COLUMN,
    TABLE_CAPTION, RUBY_BASE, RUBY_TEXT, RUBY_BASE_CONTAINER, RUBY_TEXT_CONTAINER, NONE;

    /** 表・ruby の内部の表示型か（外側を持たない）。 */
    public boolean internal() {
        return ordinal() >= TABLE_ROW_GROUP.ordinal() && this != NONE;
    }

    String keyword() {
        return name().toLowerCase(Locale.ROOT).replace('_', '-');
    }
}
