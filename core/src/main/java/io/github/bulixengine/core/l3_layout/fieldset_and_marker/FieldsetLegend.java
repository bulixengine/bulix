package io.github.bulixengine.core.l3_layout.fieldset_and_marker;

import io.github.bulixengine.core.l2_document.dom.element_definitions.ElementRole;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PriorChildren;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;

/**
 * fieldset の描画される legend（Engine v3 BX-181。HTML §15.3.13 の rendered legend。旧 {@code BoxMeasurer.legendSpill}・
 * {@code ScrollExtentCalc.placeRenderedLegend} の移植）。fieldset の最初の legend の子（float でも位置指定でもないもの）は
 * 流れに入らず、縮小して合わせた幅で上の枠線にまたがって置かれる。中身は legend が枠線からはみ出した分（{@link Placed#spill}）だけ下がる。
 */
public final class FieldsetLegend {
    private FieldsetLegend() { }

    /** 置いた legend（fieldset の border-box 基準）と、中身を下げる量。 */
    record Placed(PlacedFragment frag, float spill) { }

    /** fieldset の描画される legend（無ければ null）。中身の表示型（ブロック・flex・グリッド）に依らない（中身は匿名の箱が持つ）。 */
    public static BoxNode of(BoxNode fieldset) {
        if (fieldset.kind == BoxKind.TEXT || fieldset.kind == BoxKind.NONE || fieldset.kind == BoxKind.CONTENTS
                || fieldset.replaced() != null || fieldset.def.role() != ElementRole.FIELDSET) return null;
        for (BoxNode c : fieldset.children.toList()) {
            if (c.kind == BoxKind.NONE || c.def.role() != ElementRole.LEGEND) continue;
            return c.outOfFlowPositioned() || c.style.facts.floating ? null : c;
        }
        return null;
    }

    /**
     * legend を内容ボックスの幅 {@code cw} の中で縮小して合わせ、上の枠線の中央に揃えて置く（{@code top = max(0, (bT − h) / 2)}）。
     * 左右の auto 余白は余りを配る。{@code prior} は fieldset の前回の断片（置いた legend を候補に使う）。
     */
    static Placed place(BoxNode legend, BoxGeometry fg, float cw, LayoutFragment prior, LayoutSession s) {
        BoxGeometry lg = new BoxGeometry(legend.style, cw, s);
        float lw = BoxSizing.fitContentWidth(legend, lg, cw, Math.max(0, cw - lg.mL - lg.mR), MinMaxContext.NONE, s);
        LayoutFragment f = s.cache().layout(legend, s.space(cw, lw, Float.NaN, Float.NaN, ConstraintSpace.FORMATTING_ROOT), PriorChildren.oofOnce(prior, legend), s);
        boolean autoL = lg.autoML, autoR = lg.autoMR;
        float free = cw - f.width - (autoL ? 0 : lg.mL) - (autoR ? 0 : lg.mR);
        float ml = autoL && autoR ? Math.max(0, LayoutUnit.share(free, 2)) : autoL ? Math.max(0, free) : lg.mL;
        float top = Math.max(0, LayoutUnit.share(fg.bT - f.height, 2));
        float spill = Math.max(0, top + f.height + lg.mB - fg.bT);
        return new Placed(new PlacedFragment(f, LayoutUnit.snap(fg.bL + fg.pL + ml), LayoutUnit.snap(top)), LayoutUnit.snap(spill));
    }

    /** legend を除いた内在サイズに、legend の寄与（余白を含む）を max で合わせる（fieldset は legend より狭くならない）。 */
    public static MinMaxSizes withLegend(MinMaxSizes content, BoxNode fieldset, BoxGeometry fg, LayoutSession s) {
        BoxNode legend = of(fieldset);
        if (legend == null) return content;
        MinMaxSizes m = BoxSizing.outerContribution(legend, MinMaxContext.NONE, s);
        return new MinMaxSizes(Math.max(content.min, m.min + fg.hdec()), Math.max(content.max, m.max + fg.hdec()));
    }

}
