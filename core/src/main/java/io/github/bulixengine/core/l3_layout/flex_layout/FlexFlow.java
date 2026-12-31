package io.github.bulixengine.core.l3_layout.flex_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.FlexGridStyle;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.FlexWrap;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.fieldset_and_marker.ContainerBox;
import io.github.bulixengine.core.l3_layout.fieldset_and_marker.FieldsetLegend;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FormattingEngine;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import java.util.ArrayList;
import java.util.List;

/**
 * フレックスレイアウトの入口（Engine v3 BX-170・BX-182）。容器の大きさを決め、項目を集め、行の解決（{@link FlexLines}）の結果を
 * 断片にする。{@code row} / {@code column}・{@code *-reverse}・{@code flex-wrap}（{@code wrap-reverse}）・{@code align-content}・
 * 柔軟な長さ・自動の最小サイズ・{@code align-items/self}（ベースライン揃えを含む）・主軸と交差軸の auto 余白・
 * {@code justify-content}（safe を含む）・{@code gap}・{@code order}・{@code visibility: collapse}・容器のベースライン・
 * abspos の子の静的位置の揃え（§4.1）。
 *
 * <p>項目は <b>pass 1</b>（主軸の大きさを決めて交差軸は内容から）と <b>pass 2</b>（stretch・確定した大きさで測り直す）の
 * 異なる制約で測られ得る。1 回の整形の間に使った断片は項目ごとの {@code LayoutCache.Slots} に集め、結果の
 * {@code FlowChunk#slots} に残すので、次のフレームは両方とも当たる（入れ子でも指数的に増えない）。
 * 基準の大きさ・自動の最小サイズは {@code LayoutCache#minMax}（内在サイズの 1 層メモ）から取り、仮のレイアウトをしない。</p>
 */
public final class FlexFlow implements FormattingEngine {
    public static final FlexFlow INSTANCE = new FlexFlow();

    private FlexFlow() { }

    @Override
    public LayoutFragment layout(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        Style st = node.style;
        ContainerBox cb = ContainerBox.of(node, space, prior, s); // 幅・ブロックの大きさ・legend（grid と共有。BX-357 C4）
        BoxGeometry g = cb.g;
        float cw = cb.cw(), spill = cb.spill(), ch = cb.ch();
        BoxSizing.Block bs = cb.bs;
        // 高さが auto なら、内容の高さを min/max-height で挟む（内容だけを測る pass 1 では挟まない）
        boolean clampH = Float.isNaN(ch) && !space.contentBlockSize();
        float minCH = clampH ? Math.max(g.clampHeight(st, 0, space.percentHeightBase, s) - g.vdec(), ratioContent(bs, g, spill))
                : Float.isNaN(ch) ? 0 : ch;
        float maxCH = clampH ? g.clampHeight(st, Float.MAX_VALUE / 4, space.percentHeightBase, s) - g.vdec()
                : Float.isNaN(ch) ? Float.MAX_VALUE / 4 : ch;

        FlexLines fl = new FlexLines(st, cw, ch, minCH, maxCH, s);
        float insetL = cb.insetLeft(), insetT = cb.insetTop();
        FlexChunks fi = FlexChunks.layout(node, fl, cb.legend(), minCH, maxCH, prior, s);
        float contentH = LayoutUnit.snap(fi.contentH());

        for (BoxNode b : fi.outOfFlow()) { // 静的位置: 内容ボックスを領域に、唯一の項目として揃える（§4.1）
            float mainF = fl.staticMainFactor(), crossF = fl.staticCrossFactor(b);
            cb.add(new PendingOof(b, insetL, insetT, cw, contentH, fl.row() ? mainF : crossF, fl.row() ? crossF : mainF));
        }
        cb.addFrom(fi.chunks(), fi.chunkY());
        return cb.finish(cb.height(contentH), new ChunkedFlow(fi.chunks(), fi.chunkY()), null, null)
                .baseline(Float.isNaN(fi.baseline()) ? Float.NaN : LayoutUnit.snap(insetT + fi.baseline())).build();
    }

    /**
     * 内在サイズ（CSS Flexbox §9.9）。row は項目の寄与の和（折り返すなら min-content は最大）、column は最大。縮まない項目
     * （{@code flex-shrink: 0}）は確定した flex base size より小さく寄与しない（§9.9.1）。折り返す column は容器の確定した高さ
     * （無ければ {@code max-height}）で列に分け、列ごとの最大の幅と {@code column-gap} の和（{@code order} の順）。
     */
    @Override
    public MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession s) {
        Style st = node.style;
        BoxGeometry g = new BoxGeometry(st, Float.NaN, s);
        FlexGridStyle fg = st.flexGrid;
        boolean row = fg.flexDirection == null || fg.flexDirection.isRow();
        // balance（行の長さを揃える折り返し）は複数行の容器: 内在サイズは折り返す容器と同じ。整形は揃えを入れるまで 1 行のまま
        boolean wrap = fg.flexWrap != null && fg.flexWrap != FlexWrap.NOWRAP;
        List<BoxNode> kids = new ArrayList<>();
        for (BoxNode k : node.flow.toList()) {
            if (k.kind == BoxKind.NONE || k.collapsibleWhitespace() || k.outOfFlowPositioned() || FlexLines.isCollapsed(k)) continue;
            if (k == FieldsetLegend.of(node)) continue;
            kids.add(k);
        }
        kids.sort((a, b) -> Integer.compare(Style.integer(a.style.flexGrid.order, 0), Style.integer(b.style.flexGrid.order, 0)));
        MinMaxContext kidCtx = ctx.forChildren(node, g, s);
        if (!row && wrap) {
            float w = columnWrapWidth(node, g, kids, kidCtx, s);
            if (!Float.isNaN(w)) return new MinMaxSizes(LayoutUnit.snap(w + g.hdec()), LayoutUnit.snap(w + g.hdec()));
        }
        float gapW = row ? BoxGeometry.gap(st, fg.columnGap, Float.NaN, s) : 0;
        float specH = g.specifiedHeight(st, Float.NaN, s);
        float innerH = Float.isNaN(specH) ? Float.NaN : Math.max(0, specH - g.vdec());
        float min = 0, max = 0;
        for (BoxNode k : kids) {
            Style cst = k.style;
            BoxGeometry ig = new BoxGeometry(cst, Float.NaN, s);
            // aspect-ratio の項目は、確定した高さへ stretch した大きさを比で移した幅（BoxSizing#contribution が文脈の確定したブロック寸法を移す）
            float stretched = row && !wrap && !Float.isNaN(innerH) ? stretchedHeight(new FlexItem(k, ig, null, st, true), innerH, s) : Float.NaN;
            MinMaxSizes m = BoxSizing.contribution(k, MinMaxContext.of(kidCtx.availableBlockSize, stretched), s);
            float cmin = m.min, cmax = m.max;
            long fb = cst.flexGrid.flexBasis;
            if (row && Style.num(cst.flexGrid.flexShrink, 1) <= 0 && FlexLines.basisDefinite(cst, fb, Float.NaN)) {
                float b = LayoutUnit.snap(cst.gridPx(fb, 0));
                b = Math.max(ig.hdec(), cst.facts.borderBox ? b : b + ig.hdec());
                cmin = Math.max(cmin, b);
                cmax = Math.max(cmax, b);
            }
            float margins = BoxSizing.inlineMargins(cst, s);
            if (row) {
                max += cmax + margins;
                min = wrap ? Math.max(min, cmin + margins) : min + cmin + margins;
            } else {
                max = Math.max(max, cmax + margins);
                min = Math.max(min, cmin + margins);
            }
        }
        int n = kids.size();
        if (row && n > 1) {
            max += gapW * (n - 1);
            if (!wrap) min += gapW * (n - 1);
        }
        return FieldsetLegend.withLegend(new MinMaxSizes(LayoutUnit.snap(min + g.hdec()), LayoutUnit.snap(max + g.hdec())), node, g, s);
    }

    /**
     * 1 行の row の容器の内容の高さ {@code innerH} へ stretch される項目の確定した高さ（border-box。高さが auto で伸ばされない項目は NaN）。
     * 内在サイズの文脈の確定したブロック寸法（{@link MinMaxContext#blockSize}）として渡し、{@code aspect-ratio} の項目の寄与を比で移す。
     */
    private static float stretchedHeight(FlexItem it, float innerH, LayoutSession s) {
        Style cst = it.box.style;
        if (!(BoxGeometry.aspectRatio(cst, s) > 0) || !Float.isNaN(it.g.specifiedHeight(cst, innerH, s))
                || it.align != io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Alignment.STRETCH || it.autoCross()) return Float.NaN;
        return Math.max(0, innerH - it.mCS - it.mCE);
    }

    /** {@code aspect-ratio} で幅から移した高さの内容ボックスの分（無ければ 0。flex の容器の内容の高さの下限）。 */
    private static float ratioContent(BoxSizing.Block bs, BoxGeometry g, float spill) {
        return Float.isNaN(bs.ratio()) ? 0 : Math.max(0, bs.ratio() - g.vdec() - spill);
    }

    /**
     * 折り返す column の内容の幅: 容器の確定した高さ（% でない長さ、無ければ {@code max-height}）で項目を列に分け、列ごとの最大の
     * max-content の寄与と {@code column-gap} の和。項目の主軸の大きさは flex base size（内容なら寄与の幅で測った高さ）を
     * min/max の高さで挟んだ値。高さが決まらなければ NaN（呼び出し側が 1 列として扱う）。
     */
    private static float columnWrapWidth(BoxNode node, BoxGeometry g, List<BoxNode> kids, MinMaxContext kidCtx, LayoutSession s) {
        Style st = node.style;
        float limit = g.specifiedHeight(st, Float.NaN, s);
        if (Float.isNaN(limit)) limit = g.clampHeight(st, Float.MAX_VALUE / 4, Float.NaN, s);
        if (!(limit < Float.MAX_VALUE / 8)) return Float.NaN;
        limit = Math.max(0, limit - g.vdec());
        float rowGap = BoxGeometry.gap(st, st.flexGrid.rowGap, limit, s), colGap = BoxGeometry.gap(st, st.flexGrid.columnGap, Float.NaN, s);
        float total = 0, lineW = 0, used = 0;
        boolean empty = true;
        for (BoxNode k : kids) {
            Style cst = k.style;
            BoxGeometry ig = new BoxGeometry(cst, Float.NaN, s);
            float w = BoxSizing.contribution(k, kidCtx, s).max;
            float outerW = w + BoxSizing.inlineMargins(cst, s);
            long fb = cst.flexGrid.flexBasis;
            float main;
            if (FlexLines.basisDefinite(cst, fb, limit)) {
                float b = LayoutUnit.snap(cst.gridPx(fb, limit));
                main = Math.max(ig.vdec(), cst.facts.borderBox ? b : b + ig.vdec());
            } else {
                main = CssLength.isAutoOrUndeclared(fb) ? ig.specifiedHeight(cst, limit, s) : Float.NaN;
                if (Float.isNaN(main)) {
                    ConstraintSpace sp = s.space(w, w, Float.NaN, Float.NaN, ConstraintSpace.FORMATTING_ROOT | ConstraintSpace.CONTENT_BLOCK_SIZE);
                    main = s.cache().layout(k, sp, (LayoutFragment) null, s).height;
                }
            }
            main = ig.clampHeight(cst, main, limit, s) + BoxSizing.fixedMargin(cst, LogicalBox.margin(cst, LogicalBox.TOP, s.writingMode()), s)
                    + BoxSizing.fixedMargin(cst, LogicalBox.margin(cst, LogicalBox.BOTTOM, s.writingMode()), s);
            if (!empty && used + rowGap + main > limit + 0.01f) {
                total += lineW + colGap;
                lineW = 0;
                used = 0;
                empty = true;
            }
            used += (empty ? 0 : rowGap) + main;
            lineW = Math.max(lineW, outerW);
            empty = false;
        }
        return total + lineW;
    }
}
