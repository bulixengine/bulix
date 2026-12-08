package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.css.model.CssDisplay;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;
import com.nishiyu.enderframelib.core.dom.node.NodeType;

/**
 * 箱の種類（Engine v3 M2a）。整形エンジンの振り分けに要る粒度だけを持つ。
 *
 * <p>表（M2b-4）: 表の内部の箱（行グループ・行・セル・キャプション・列）は表・行グループ・行の子としてだけ現れる。それ以外の親の下に
 * 現れた表の内部の箱は、入力側が匿名の表・行・セルで包む（{@link TableBoxes}。CSS 2.2 §17.2.1）。</p>
 */
public enum BoxKind {
    /** 箱を作らない（{@code display: none}・コメント）。子は辿らない。 */
    NONE,
    /** 文字の節。{@link BoxNode#text} に正規化済みの文字列を持つ。 */
    TEXT,
    /** ブロック水準の箱（{@code block}・{@code list-item}・{@code flow-root} ほか未対応の表示型）。 */
    BLOCK,
    /** インライン水準の箱（{@code inline}）。中身は行の中に平らに並べる。 */
    INLINE,
    /** フレックスコンテナ（{@code flex}）。 */
    FLEX,
    /** インライン水準の原子で、中はブロックの流れ（{@code inline-block}）。行の中に 1 つの塊として置く。 */
    INLINE_BLOCK,
    /** インライン水準の原子で、中は flex（{@code inline-flex}）。 */
    INLINE_FLEX,
    /** グリッドコンテナ（{@code grid}。M2b-3）。 */
    GRID,
    /** インライン水準の原子で、中はグリッド（{@code inline-grid}）。 */
    INLINE_GRID,
    /** 表（{@code table}。M2b-4）。ブロック水準で、独立した整形コンテキスト。 */
    TABLE,
    /** インライン水準の原子で、中は表（{@code inline-table}）。 */
    INLINE_TABLE,
    /** 行グループ（{@code table-row-group} / {@code table-header-group} / {@code table-footer-group}）。 */
    TABLE_ROW_GROUP,
    /** 行（{@code table-row}）。 */
    TABLE_ROW,
    /** セル（{@code table-cell}）。中はブロックの流れ（独立した整形コンテキスト）。 */
    TABLE_CELL,
    /** キャプション（{@code table-caption}）。中はブロックの流れ。 */
    TABLE_CAPTION,
    /** 列・列グループ（{@code table-column} / {@code table-column-group}）。描かれず、列の幅と {@code visibility: collapse} だけに効く。 */
    TABLE_COLUMN,
    /**
     * 箱を作らず、子（と疑似要素）を親の子として並べる（{@code display: contents}。M2b-1）。子のスタイルの継承元ではある。
     * レイアウトは {@link BoxChildren#toList()} で中身へ展開して読む。
     */
    CONTENTS;

    /**
     * 節と算出スタイルから種類を決める。{@code item} は箱の親（{@code display: contents} の祖先を飛ばした親）が flex・grid のコンテナか
     * （項目の外側の表示型はブロックになる。M7-4c）。
     */
    public static BoxKind of(HtmlNode node, Style style, boolean item) {
        if (node.nodeType == NodeType.TEXT) return TEXT;
        if (node.nodeType == NodeType.ROOT || node.nodeType == NodeType.DOCUMENT_FRAGMENT) return BLOCK;
        if (node.nodeType != NodeType.ELEMENT) return NONE;
        CssDisplay d = style.box.display;
        BoxKind k = d == null ? INLINE : of(d); // display の初期値は inline
        // 置換要素と部品（img・input・button ほか）はインライン水準なら原子（行の中に 1 つの塊として置く）
        if (k == INLINE && (com.nishiyu.enderframelib.core.replaced.ReplacedElements.isReplacedTag(node.tag)
                || com.nishiyu.enderframelib.core.dom.node.ElementTraits.isEmbeddedMedia(node.tag))) k = INLINE_BLOCK;
        return k == NONE ? NONE : blockified(k, style, item);
    }

    /**
     * 算出値の {@code display} の箱の種類（M7-2b。以前は字句の 1 語だけを見て、{@code block flex} などの複数語の値を
     * ブロックにしていた）。ruby・math・grid-lanes・{@code -webkit-box} の内側は持たないのでブロック（インライン水準ならインライン）、
     * {@code inline list-item} はブロックのリスト項目として扱う。
     */
    static BoxKind of(CssDisplay d) {
        boolean inline = d.outer() == com.nishiyu.enderframelib.core.css.model.DisplayOutside.INLINE;
        return switch (d.outer()) {
            case NONE -> NONE;
            case CONTENTS -> CONTENTS;
            default -> switch (d.inner()) {
                case FLEX -> inline ? INLINE_FLEX : FLEX;
                case GRID -> inline ? INLINE_GRID : GRID;
                case TABLE -> inline ? INLINE_TABLE : TABLE;
                case FLOW_ROOT -> inline && !d.listItem() ? INLINE_BLOCK : BLOCK;
                case FLOW, RUBY, MATH -> inline && !d.listItem() ? INLINE : BLOCK;
                case TABLE_ROW_GROUP, TABLE_HEADER_GROUP, TABLE_FOOTER_GROUP -> TABLE_ROW_GROUP;
                case TABLE_ROW -> TABLE_ROW;
                case TABLE_CELL -> TABLE_CELL;
                case TABLE_CAPTION -> TABLE_CAPTION;
                case TABLE_COLUMN, TABLE_COLUMN_GROUP -> TABLE_COLUMN;
                default -> BLOCK;
            };
        };
    }

    /**
     * float・位置指定（absolute / fixed）の箱と flex・grid の項目（{@code item}）はブロック水準になる（CSS Display 3 §2.7 blockification。
     * 表の内部の箱は内側が flow のブロック、{@code inline-table} は表。CSS 2.2 §9.7・CSS Flexbox 1 §4・CSS Grid 1 §6.1）。
     * {@code display: contents} は箱を作らないのでそのまま（中身の子が項目になる）。
     */
    private static BoxKind blockified(BoxKind k, Style style, boolean item) {
        var p = style.box.position;
        boolean out = item || style.facts.floating
                || p == com.nishiyu.enderframelib.core.css.model.Position.ABSOLUTE || p == com.nishiyu.enderframelib.core.css.model.Position.FIXED;
        if (!out) return k;
        return switch (k) {
            case INLINE, INLINE_BLOCK -> BLOCK;
            case INLINE_FLEX -> FLEX;
            case INLINE_GRID -> GRID;
            case INLINE_TABLE -> TABLE;
            case TABLE_ROW_GROUP, TABLE_ROW, TABLE_CELL, TABLE_CAPTION, TABLE_COLUMN -> BLOCK;
            default -> k;
        };
    }

    /** ブロックの流れに並ぶ箱か（{@link #BLOCK} / {@link #FLEX} / {@link #GRID} / {@link #TABLE}）。 */
    public boolean blockLevel() {
        return this == BLOCK || this == FLEX || this == GRID || this == TABLE;
    }

    /**
     * 行の中に 1 つの塊として置くインライン水準の原子か（{@link #INLINE_BLOCK} / {@link #INLINE_FLEX} / {@link #INLINE_GRID} /
     * {@link #INLINE_TABLE}）。
     */
    public boolean atomicInline() {
        return this == INLINE_BLOCK || this == INLINE_FLEX || this == INLINE_GRID || this == INLINE_TABLE;
    }

    /** 表か（{@link #TABLE} / {@link #INLINE_TABLE}）。 */
    public boolean tableContainer() {
        return this == TABLE || this == INLINE_TABLE;
    }

    /** 表の内部の箱か（行グループ・行・セル・キャプション・列）。表・行グループ・行の外では匿名の箱で包まれる。 */
    public boolean tableInternal() {
        return this == TABLE_ROW_GROUP || this == TABLE_ROW || this == TABLE_CELL || this == TABLE_CAPTION || this == TABLE_COLUMN;
    }

    /** 中身が flex か（{@link #FLEX} / {@link #INLINE_FLEX}）。 */
    public boolean flexContainer() {
        return this == FLEX || this == INLINE_FLEX;
    }

    /** 中身がグリッドか（{@link #GRID} / {@link #INLINE_GRID}）。 */
    public boolean gridContainer() {
        return this == GRID || this == INLINE_GRID;
    }
}
