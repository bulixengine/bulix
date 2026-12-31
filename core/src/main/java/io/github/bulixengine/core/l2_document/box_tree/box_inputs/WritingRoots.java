package io.github.bulixengine.core.l2_document.box_tree.box_inputs;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;
import io.github.bulixengine.core.l2_document.dom.dom_types.NodeType;

/**
 * 書字方向の根の決め方（CSS Writing Modes 4 §3.1。BX-307・BX-326 ③）: 箱の種類・スタイル・置かれた流れの文脈だけで決まる純粋な関数。要素
 * （{@code BoxTreeCompiler}）と疑似要素（{@code PseudoBoxes}）が同じ規則を使う。
 */
public final class WritingRoots {
    /**
     * 文脈の符号に足す、祖先（箱を置く流れを含む）のどれかの流れが縦書きの印（BX-326 ③）。流れの外の箱の包含ブロックは親の流れの外（遠い
     * 祖先）にあり得るので、横書きの絶対位置の箱も、縦書きの祖先があれば書字方向の根の候補にする（{@link #writingRoot}）。横書きだけの
     * 文書では立たない。
     */
    public static final int VERTICAL_ABOVE = 0x800;

    private WritingRoots() { }
    /**
     * 書字方向 {@code context} の流れ（文脈の符号の下位 4 ビット）に置かれた要素の書字方向の根の符号（{@link BoxNode#orthogonal}。根でなければ 0）。
     * 根は書字方向が流れと違うブロックコンテナ・flex・grid・表の箱（CSS Writing Modes 4 §3.1。置換要素は根にならない）。
     * 座標の写し方が同じ {@code vertical-rl} と {@code sideways-rl} も分ける（字の向きが違う。BX-399E。以前は根にせず、親の向きで字を組んだ）。絶対・固定位置の箱は包含ブロックが親の流れの外（書字方向の違う祖先）にあり得るので、縦書きが関わる
     * なら（自分が縦書きか、縦書きの流れの祖先がある {@link #VERTICAL_ABOVE}）流れと同じ写し方でも根の候補にする（組むときの書字方向と
     * 比べて受け持つかを決めるのは {@code FormattingKind#adapts}）。BX-326 ③: 以前は自分が縦書きの箱だけで、縦書きの包含ブロックの中に
     * 横書きの親を挟んで置いた横書きの絶対位置の箱は根にならず、縦書きの軸で組まれていた（作り直しでも誤り）。
     */
    public static int writingRoot(HtmlNode n, Style style, BoxKind kind, int context) {
        if (n.nodeType != NodeType.ELEMENT || n.isPseudoNode() || !rootCandidate(kind)) return 0;
        if (n.definition().atomic()) return 0; // 置換要素・部品は根にならない
        return writingRoot(style, kind, context);
    }

    /** {@link #writingRoot(HtmlNode, Style, BoxKind, int)} の、中身を持つ箱の規則（疑似要素も同じ。BX-399E。以前は疑似要素に {@code writing-mode} が効かなかった）。 */
    public static int writingRoot(Style style, BoxKind kind, int context) {
        if (!rootCandidate(kind)) return 0;
        int own = WritingModes.flowOf(style.inherited.writingMode), flow = context & 0x0F;
        if (own != flow) return BoxNode.WRITING_ROOT | own;
        var pos = style.box.position;
        boolean positioned = pos == io.github.bulixengine.core.l2_document.css.keyword_types.Position.ABSOLUTE
                || pos == io.github.bulixengine.core.l2_document.css.keyword_types.Position.FIXED;
        return positioned && (own != WritingModes.HORIZONTAL || (context & VERTICAL_ABOVE) != 0) ? BoxNode.WRITING_ROOT | own : 0;
    }

    /**
     * 書字方向の根 {@code orth} の行の軸（縦書きなら縦）の、初期包含ブロックの寸法（{@code BoxExtras#lineBasis}。根でなければ 0）。
     */
    public static float lineBasis(int orth, StyleSource styles) {
        return orth == 0 ? 0 : WritingModes.isVertical(orth & 0x0F) ? styles.viewportH() : styles.viewportW();
    }

    /** 書字方向の根になれる箱の種類（ブロックコンテナ・flex・grid・表）。 */
    private static boolean rootCandidate(BoxKind k) {
        return switch (k) {
            case BLOCK, INLINE_BLOCK, FLEX, INLINE_FLEX, GRID, INLINE_GRID, TABLE, INLINE_TABLE -> true;
            default -> false;
        };
    }

    /** 根の符号 {@code orth}・文脈 {@code context} の箱の子を置く流れの書字方向（根は自分の書字方向、他は置かれた流れのまま）。 */
    public static int childFlow(int orth, int context) {
        return orth != 0 ? orth & 0x0F : context & 0x0F;
    }
}
