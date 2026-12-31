package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode;

/**
 * 箱の木の上の位置の役割（BX-320）。箱を作るときに 1 回だけ DOM から写した不変の値で、レイアウト（{@code core.l3_layout.layout_fragment}）は生きた DOM の木
 * （{@code node.parent()}）を読まずにこれを読む（{@code LayoutPaintGuardTest#paintAndLayoutDoNotReadTheDom}）。要素の名前で決まる役割
 * （{@code fieldset}・{@code legend}・{@code br}・{@code wbr}・{@code textarea}）は要素の定義（{@code BoxNode#def}。BX-323C・決定 DM）が持つ。
 *
 * <p>DOM に節を持たない箱（疑似要素・表の匿名の箱・直交フローの包む箱）と文字の節は {@link #NONE}（持ち主の要素の役割を継がない:
 * {@code html::before} は文書の根ではない）。</p>
 */
public enum BoxRole {
    /** 特別な役割の無い箱。 */
    NONE,
    /** 文書の根（親の無い節。初期包含ブロックの箱）。 */
    DOCUMENT,
    /** ルート要素（文書の根の子。{@code html}）。独立した整形コンテキストで、子と余白を相殺しない。 */
    ROOT;

    /** 箱の役割（{@code pseudo} が {@link BoxNode.Pseudo#NONE} の要素の箱だけ。DOM を読むのは箱を作るときのこの 1 回）。 */
    static BoxRole of(HtmlNode node, BoxNode.Pseudo pseudo, BoxKind kind) {
        if (node == null || pseudo != BoxNode.Pseudo.NONE || kind == BoxKind.TEXT) return NONE;
        HtmlNode parent = node.parent();
        if (parent == null) return DOCUMENT;
        return parent.parent() == null ? ROOT : NONE;
    }
}
