package io.github.bulixengine.core.l2_document.css.keyword_types;

import java.util.Locale;
import java.util.Objects;

/**
 * {@code display} の算出値（CSS Display 3 §2）。外側の表示型・内側の表示型・{@code list-item} の 3 つに分けて持つ（BX-317B。以前は
 * 文字列のまま持ち、箱の種類・独立した整形文脈・表の部品・マーカーの判定が読むたびに字句を切っていた）。
 *
 * <p>表と ruby の内部の表示型（{@code table-row} など）は {@link #inner} だけで決まり、外側は {@link DisplayOutside#BLOCK} を置く。
 * {@link #cssText} は算出値の短い書き方（{@code block flex} は {@code flex}、{@code inline flow-root} は {@code inline-block}、
 * {@code flow-root list-item block} は {@code flow-root list-item}。§2.8）。</p>
 */
public record CssDisplay(DisplayOutside outer, DisplayInside inner, boolean listItem) {

    public static final CssDisplay BLOCK = new CssDisplay(DisplayOutside.BLOCK, DisplayInside.FLOW, false);
    public static final CssDisplay INLINE = new CssDisplay(DisplayOutside.INLINE, DisplayInside.FLOW, false);
    public static final CssDisplay NONE = new CssDisplay(DisplayOutside.NONE, DisplayInside.NONE, false);
    public static final CssDisplay CONTENTS = new CssDisplay(DisplayOutside.CONTENTS, DisplayInside.NONE, false);
    public static final CssDisplay INLINE_BLOCK = new CssDisplay(DisplayOutside.INLINE, DisplayInside.FLOW_ROOT, false);
    public static final CssDisplay FLEX = new CssDisplay(DisplayOutside.BLOCK, DisplayInside.FLEX, false);
    public static final CssDisplay GRID = new CssDisplay(DisplayOutside.BLOCK, DisplayInside.GRID, false);
    public static final CssDisplay LIST_ITEM = new CssDisplay(DisplayOutside.BLOCK, DisplayInside.FLOW, true);
    private static final CssDisplay INLINE_FLEX = new CssDisplay(DisplayOutside.INLINE, DisplayInside.FLEX, false);
    private static final CssDisplay INLINE_GRID = new CssDisplay(DisplayOutside.INLINE, DisplayInside.GRID, false);
    private static final CssDisplay TABLE = new CssDisplay(DisplayOutside.BLOCK, DisplayInside.TABLE, false);
    private static final CssDisplay INLINE_TABLE = new CssDisplay(DisplayOutside.INLINE, DisplayInside.TABLE, false);
    private static final CssDisplay FLOW_ROOT = new CssDisplay(DisplayOutside.BLOCK, DisplayInside.FLOW_ROOT, false);

    /** 字句を読む（1 語の旧構文と複数語の構文。大文字小文字を区別しない）。読めなければ null。 */
    public static CssDisplay parse(String value) {
        if (value == null) return null;
        String v = value.trim().toLowerCase(Locale.ROOT);
        CssDisplay single = switch (v) {
            case "none" -> NONE;
            case "contents" -> CONTENTS;
            case "block" -> BLOCK;
            case "inline" -> INLINE;
            case "flow-root" -> FLOW_ROOT;
            case "inline-block" -> INLINE_BLOCK;
            case "flex" -> FLEX;
            case "inline-flex" -> INLINE_FLEX;
            case "grid" -> GRID;
            case "inline-grid" -> INLINE_GRID;
            case "table" -> TABLE;
            case "inline-table" -> INLINE_TABLE;
            case "list-item" -> LIST_ITEM;
            case "inline-grid-lanes" -> new CssDisplay(DisplayOutside.INLINE, DisplayInside.GRID_LANES, false);
            case "-webkit-box" -> new CssDisplay(DisplayOutside.BLOCK, DisplayInside.WEBKIT_BOX, false);
            case "-webkit-inline-box" -> new CssDisplay(DisplayOutside.INLINE, DisplayInside.WEBKIT_BOX, false);
            default -> null;
        };
        if (single != null) return single;
        DisplayInside internal = internal(v);
        if (internal != null) return new CssDisplay(DisplayOutside.BLOCK, internal, false);
        return multi(v);
    }

    private static DisplayInside internal(String v) {
        return switch (v) {
            case "table-row-group" -> DisplayInside.TABLE_ROW_GROUP;
            case "table-header-group" -> DisplayInside.TABLE_HEADER_GROUP;
            case "table-footer-group" -> DisplayInside.TABLE_FOOTER_GROUP;
            case "table-row" -> DisplayInside.TABLE_ROW;
            case "table-cell" -> DisplayInside.TABLE_CELL;
            case "table-column-group" -> DisplayInside.TABLE_COLUMN_GROUP;
            case "table-column" -> DisplayInside.TABLE_COLUMN;
            case "table-caption" -> DisplayInside.TABLE_CAPTION;
            case "ruby-base" -> DisplayInside.RUBY_BASE;
            case "ruby-text" -> DisplayInside.RUBY_TEXT;
            case "ruby-base-container" -> DisplayInside.RUBY_BASE_CONTAINER;
            case "ruby-text-container" -> DisplayInside.RUBY_TEXT_CONTAINER;
            default -> null;
        };
    }

    /** {@code <display-outside> || <display-inside>} と {@code <display-listitem>}。 */
    private static CssDisplay multi(String v) {
        DisplayOutside outer = null;
        DisplayInside inner = null;
        boolean listItem = false;
        for (String token : v.split("\\s+")) {
            DisplayOutside o = switch (token) {
                case "block" -> DisplayOutside.BLOCK;
                case "inline" -> DisplayOutside.INLINE;
                case "run-in" -> DisplayOutside.RUN_IN;
                default -> null;
            };
            DisplayInside i = switch (token) {
                case "flow" -> DisplayInside.FLOW;
                case "flow-root" -> DisplayInside.FLOW_ROOT;
                case "flex" -> DisplayInside.FLEX;
                case "grid" -> DisplayInside.GRID;
                case "grid-lanes" -> DisplayInside.GRID_LANES;
                case "table" -> DisplayInside.TABLE;
                case "ruby" -> DisplayInside.RUBY;
                case "math" -> DisplayInside.MATH;
                default -> null;
            };
            if (o != null) {
                if (outer != null) return null;
                outer = o;
            } else if (i != null) {
                if (inner != null) return null;
                inner = i;
            } else if (token.equals("list-item") && !listItem) {
                listItem = true;
            } else {
                return null;
            }
        }
        // list-item は flow・flow-root とだけ組める（CSS Display 3 §2.3）
        if (listItem && inner != null && inner != DisplayInside.FLOW && inner != DisplayInside.FLOW_ROOT) return null;
        // ruby・math だけなら外側は inline（§2.1）
        DisplayOutside o = outer != null ? outer : inner == DisplayInside.RUBY || inner == DisplayInside.MATH ? DisplayOutside.INLINE : DisplayOutside.BLOCK;
        return new CssDisplay(o, inner != null ? inner : DisplayInside.FLOW, listItem);
    }

    public boolean isNone() {
        return outer == DisplayOutside.NONE;
    }

    public boolean isInlineLevel() {
        return outer == DisplayOutside.INLINE;
    }

    /** 算出値の短い書き方（CSS Display 3 §2.8）。 */
    public String cssText() {
        if (outer == DisplayOutside.NONE) return "none";
        if (outer == DisplayOutside.CONTENTS) return "contents";
        if (inner.internal()) return inner.keyword();
        if (inner == DisplayInside.WEBKIT_BOX) return outer == DisplayOutside.INLINE ? "-webkit-inline-box" : "-webkit-box";
        if (listItem) {
            String o = outer == DisplayOutside.BLOCK ? "" : outer == DisplayOutside.INLINE ? "inline " : "run-in ";
            return o + (inner == DisplayInside.FLOW_ROOT ? "flow-root " : "") + "list-item";
        }
        return switch (outer) {
            case BLOCK -> switch (inner) {
                case FLOW -> "block";
                case FLOW_ROOT -> "flow-root";
                case RUBY -> "block ruby";
                case MATH -> "block math";
                default -> inner.keyword();
            };
            case INLINE -> switch (inner) {
                case FLOW -> "inline";
                case FLOW_ROOT -> "inline-block";
                case RUBY -> "ruby";
                case MATH -> "math";
                default -> "inline-" + inner.keyword();
            };
            default -> inner == DisplayInside.FLOW ? "run-in" : "run-in " + inner.keyword();
        };
    }

    /** 最初のフレームで呼ばれるので手で書く（record の自動の比較は、初めて呼ぶと JVM が比べるためのクラスを作り、起動が遅くなる）。 */
    @Override
    public boolean equals(Object o) {
        return this == o || o instanceof CssDisplay d && outer == d.outer && inner == d.inner && listItem == d.listItem;
    }

    @Override
    public int hashCode() {
        int h = Objects.hashCode(outer);
        h = 31 * h + Objects.hashCode(inner);
        h = 31 * h + Boolean.hashCode(listItem);
        return h;
    }
}
