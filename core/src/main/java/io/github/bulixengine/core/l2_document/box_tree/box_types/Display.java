package io.github.bulixengine.core.l2_document.box_tree.box_types;

import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssDisplay;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

import java.util.ArrayList;
import java.util.List;


/**
 * {@code display} の値を outer（周りに対してどう振る舞うか）と inner（子をどう整形するか）に分けたもの（CSS Display 3）。
 * {@code list-item} は別のフラグで持つ。描画用の木・描画の重なりの規則・問い合わせが読む（BX-188 で旧 {@code Display} から移した）。
 * レイアウトの側の種別は {@link BoxKind}。
 */
public record Display(Outer outer, Inner inner, boolean listItem) {

    public enum Outer { BLOCK, INLINE, NONE, CONTENTS }

    public enum Inner {
        FLOW, FLOW_ROOT, FLEX, GRID, TABLE,
        TABLE_ROW_GROUP, TABLE_ROW, TABLE_CELL, TABLE_CAPTION, TABLE_COLUMN, NONE
    }

    private static final int INNERS = Inner.values().length;
    /** 全ての組み合わせの値（表示型は箱から聞くたびに引くので、作り直さない。BX-399C）。並びは外側・内側・{@code list-item}。 */
    private static final List<Display> VALUES = values();

    public static final Display BLOCK = of(Outer.BLOCK, Inner.FLOW, false);

    /** 子孫の流れの箱の包含ブロックを作るか（ブロックの箱か、内側が流れでないインラインの箱。CSS 2 §10.1。{@code Inspector}。BX-362C）。 */
    public boolean containsBlocks() {
        return outer == Outer.BLOCK || outer == Outer.INLINE && inner != Inner.FLOW;
    }
    public static final Display INLINE = of(Outer.INLINE, Inner.FLOW, false);
    public static final Display HIDDEN = of(Outer.NONE, Inner.NONE, false);
    public static final Display CONTENTS = of(Outer.CONTENTS, Inner.NONE, false);

    private static List<Display> values() {
        List<Display> all = new ArrayList<>();
        for (Outer o : Outer.values()) {
            for (Inner i : Inner.values()) {
                all.add(new Display(o, i, false));
                all.add(new Display(o, i, true));
            }
        }
        return List.copyOf(all);
    }

    private static Display of(Outer outer, Inner inner, boolean listItem) {
        return VALUES.get((outer.ordinal() * INNERS + inner.ordinal()) * 2 + (listItem ? 1 : 0));
    }

    /**
     * 箱の display。テキストは常にインライン。宣言が無ければ初期値の inline（要素ごとの既定は {@code ua.css} とホストの {@code styleSheet}。
     * BX-323C: 以前は名前の表から推測し、表に無い要素をブロックにしていた〔レイアウトの {@link BoxKind} は inline〕）。内側を持たない値
     * （ruby・math ほか）は外側の表示型だけを見る（{@link BoxKind} と同じ）。
     */
    public static Display of(HtmlNode node, Style style) {
        if (node.nodeType == NodeType.TEXT) return INLINE;
        if (node.nodeType == NodeType.ROOT || node.nodeType == NodeType.DOCUMENT_FRAGMENT) return BLOCK; // 文書の根（BoxKind と同じ）
        CssDisplay d = style.box.display;
        Display parsed = from(d);
        if (parsed != null) return parsed;
        return d == null || d.outer() == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayOutside.INLINE ? INLINE : BLOCK;
    }

    /**
     * 算出値の {@code display}（{@link CssDisplay}。字句は算出のときに 1 回だけ読む。BX-317B）の箱の表示型。このエンジンが
     * 内側を持たない ruby・math・grid-lanes・{@code -webkit-box} と {@code run-in} は null（タグから推測する）。
     */
    public static Display from(CssDisplay d) {
        if (d == null) return null;
        if (d.outer() == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayOutside.NONE) return HIDDEN;
        if (d.outer() == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayOutside.CONTENTS) return CONTENTS;
        if (d.outer() == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayOutside.RUN_IN) return null;
        Inner inner = switch (d.inner()) {
            case FLOW -> Inner.FLOW;
            case FLOW_ROOT -> Inner.FLOW_ROOT;
            case FLEX -> Inner.FLEX;
            case GRID -> Inner.GRID;
            case TABLE -> Inner.TABLE;
            case TABLE_ROW_GROUP, TABLE_HEADER_GROUP, TABLE_FOOTER_GROUP -> Inner.TABLE_ROW_GROUP;
            case TABLE_ROW -> Inner.TABLE_ROW;
            case TABLE_CELL -> Inner.TABLE_CELL;
            case TABLE_CAPTION -> Inner.TABLE_CAPTION;
            case TABLE_COLUMN, TABLE_COLUMN_GROUP -> Inner.TABLE_COLUMN;
            default -> null;
        };
        if (inner == null) return null;
        Outer outer = d.inner().internal() || d.outer() == io.github.bulixengine.core.l2_document.css.keyword_types.DisplayOutside.BLOCK ? Outer.BLOCK : Outer.INLINE;
        return of(outer, inner, d.listItem());
    }

    /**
     * float と絶対配置はブロックレベルになる（CSS 2.2 §9.7 / CSS Display 3 の blockification）。
     * {@code inline-block} は {@code block flow-root} に、{@code inline-flex} は {@code flex} になる。
     */
    public Display blockified(Style style) {
        if (outer != Outer.INLINE) return this;
        Position position = style.box.position;
        boolean outOfFlow = position == Position.ABSOLUTE || position == Position.FIXED || style.facts.floating;
        return outOfFlow ? of(Outer.BLOCK, inner, listItem) : this;
    }

    public boolean isNone() { return outer == Outer.NONE; }

    public boolean isInlineLevel() { return outer == Outer.INLINE; }
}
