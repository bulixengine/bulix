package com.nishiyu.enderframelib.core.box;

import com.nishiyu.enderframelib.core.dom.node.ElementTraits;
import com.nishiyu.enderframelib.core.dom.node.HtmlNode;

/**
 * 箱の DOM の上の役割（M8-1）。レイアウトが箱の形だけでは分からない要素の意味を、箱を作るときに 1 回だけ DOM から写した不変の値で、
 * レイアウト（{@code core.layout.fragment}）は生きた DOM の木（{@code node.parent()}・{@code node.tag}）を読まずにこれを読む
 * （{@code ArchitectureHealthTest#paintAndLayoutDoNotReadTheDom}）。
 *
 * <p>DOM に節を持たない箱（疑似要素・表の匿名の箱・直交フローの包む箱）と文字の節は {@link #NONE}（持ち主の要素の役割を継がない:
 * {@code html::before} は文書の根ではなく、{@code legend} の {@code ::before} は legend ではない）。</p>
 */
public enum BoxRole {
    /** 特別な役割の無い箱。 */
    NONE,
    /** 文書の根（親の無い節。初期包含ブロックの箱）。 */
    DOCUMENT,
    /** ルート要素（文書の根の子。{@code html}）。独立した整形コンテキストで、子と余白を相殺しない。 */
    ROOT,
    /** {@code fieldset}（描画される legend を上の枠線に置く。HTML §15.3.13）。 */
    FIELDSET,
    /** {@code legend}。 */
    LEGEND,
    /** {@code br}（強制改行）。 */
    BR,
    /** {@code wbr}（折り返しの機会）。 */
    WBR,
    /** {@code textarea}（中身を行に組まず描画が描く。最初のベースラインは最初の行の文字。M8-8 ⑤）。 */
    TEXTAREA;

    /** 箱の役割（{@code pseudo} が {@link BoxNode.Pseudo#NONE} の要素の箱だけ。DOM を読むのは箱を作るときのこの 1 回）。 */
    static BoxRole of(HtmlNode node, BoxNode.Pseudo pseudo, BoxKind kind) {
        if (node == null || pseudo != BoxNode.Pseudo.NONE || kind == BoxKind.TEXT) return NONE;
        HtmlNode parent = node.parent();
        if (parent == null) return DOCUMENT;
        if (parent.parent() == null) return ROOT;
        String tag = node.tag;
        if (ElementTraits.isFieldset(tag)) return FIELDSET;
        if (ElementTraits.isLegend(tag)) return LEGEND;
        if (ElementTraits.isLineBreak(tag)) return BR;
        if (ElementTraits.isTextarea(tag)) return TEXTAREA;
        return ElementTraits.isWordBreakOpportunity(tag) ? WBR : NONE;
    }
}
