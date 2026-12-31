package io.github.bulixengine.core.l3_layout.inline_layout.inline_items;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.LinePiece;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineSpans.Open;

import java.util.IdentityHashMap;

/**
 * 行の中の {@code position: relative} のずれ（{@code InlineLineBuilder} の作業域。BX-322 ⓪）。インライン要素の箱は断片を持たないので、ブロックの子の
 * ように親が置く位置へ足せない。行を組む側が流れ（行の幅・両端揃え・後ろの片の位置）を決めた後に、箱と中身（文字の片・原子・入れ子の箱）を
 * 自分と祖先の箱のずれの和だけずらす（CSS 2.2 §9.4.3）。箱のずれは {@link Open#relX}・{@link Open#relY}、箱の分は
 * {@link InlineSpans.SpanAt#span} が、原子は {@link InlineSpans#atoms} が足す。
 */
public final class InlineRelative {
    /** ずれる箱の中の文字の節と、節を囲む最も内側の箱（無ければ null。節は 1 つの箱の中にだけある）。 */
    private IdentityHashMap<BoxNode, Open> text;

    /** 文字の節 {@code box} を、いちばん内側で開いている箱 {@code in}（無ければ null）の中に置いた。 */
    public void text(BoxNode box, Open in) {
        if (in == null || !in.moved()) return;
        if (text == null) text = new IdentityHashMap<>();
        text.put(box, in);
    }

    /** 行の片のうち、ずれる箱の中の片をずらした列（ずれる片が無ければ {@code pieces} のまま）。 */
    public LinePiece[] move(LinePiece[] pieces) {
        if (text == null) return pieces;
        LinePiece[] out = null;
        for (int i = 0; i < pieces.length; i++) {
            Open in = text.get(pieces[i].text());
            if (in == null) continue;
            if (out == null) out = pieces.clone();
            out[i] = pieces[i].moved(in.relX, in.relY);
        }
        return out == null ? pieces : out;
    }

    /**
     * 原子 {@code f}（{@code inline-block}・置換要素）のずれ {dx, dy}: 自分の相対位置（% の基準は原子が受け取った包含ブロック）と、囲む箱
     * {@code in}（無ければ null）のずれの和（ずれなしなら null）。
     */
    public static float[] atom(Open in, LayoutFragment f, LayoutSession s) {
        float[] own = f.relativeOffset(s);
        if (own == null) return in == null || !in.moved() ? null : new float[]{in.relX, in.relY};
        return in == null ? own : new float[]{own[0] + in.relX, own[1] + in.relY};
    }
}
