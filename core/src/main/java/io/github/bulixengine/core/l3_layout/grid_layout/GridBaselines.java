package io.github.bulixengine.core.l3_layout.grid_layout;

import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.WritingModes;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Alignment;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * グリッドの項目の行のベースラインの揃え（CSS Grid 2 §8.3・§11.5 の 1。CSS Box Alignment 3 §9。BX-310 ③）。
 *
 * <p>{@code align-self: baseline}（{@code first baseline}）の項目は始まりの行が同じもの、{@code last baseline} は終わりの行が同じものが
 * 1 つのベースラインを共有する組になる。組の中で余白の箱の始点（last は終点）からのベースラインの最大へ揃えるために足す量（shim）を
 * 項目に記録し、行の寄与に足して行の寸法へ反映し、置くときにその分ずらす。ベースラインを持たない項目は枠線の箱から合成する
 * （{@link Baselines#resolve}）。ブロックの軸に auto の余白を持つ項目は揃えに加わらない（auto の余白が先に余りを吸う）。</p>
 *
 * <p>何が壊れていたか: 以前は {@code baseline} を {@code start} と同じに扱い、行の寸法にもベースラインのずれを入れなかった。</p>
 */
final class GridBaselines {
    static final byte FIRST = 1, LAST = 2;

    private GridBaselines() { }

    /** 項目 {@code item} の行の揃えがベースラインなら {@link #FIRST} / {@link #LAST}、それ以外は 0。 */
    static byte kind(Style item, Style container) {
        Alignment v = item.flexGrid.alignSelf;
        if (v == null || v == Alignment.AUTO) v = container.flexGrid.alignItems;
        if (v == Alignment.BASELINE || v == Alignment.FIRST_BASELINE) return FIRST;
        return v == Alignment.LAST_BASELINE ? LAST : 0;
    }

    /**
     * 揃えに加わるか: 行を共有するサブグリッド・ブロックの軸の auto の余白・大きさがトラックに依る（% の高さ。循環するので代わりの揃え。
     * CSS Box Alignment 3 §9.3）項目は加わらない。
     */
    private static boolean participates(GridItem it, LayoutSession s) {
        if (it.rowSub || it.frag == null || it.g.autoMT || it.g.autoMB) return false;
        Style st = it.box.style;
        long h = LogicalBox.height(st, s.writingMode());
        return !CssLength.hasPercent(h, st.box.exprs);
    }

    /** 直交する項目か（ベースラインは枠線の箱から合成する。CSS Box Alignment 3 §9.1）。 */
    private static boolean orthogonal(GridItem it, LayoutSession s) {
        return WritingModes.isVertical(WritingModes.flowOf(it.box.style.inherited.writingMode)) != WritingModes.isVertical(s.writingMode());
    }

    /**
     * 項目の border-box のブロックの始点からの最初（{@code first}）・最後のベースライン。直交する項目は合成する: 行の下の側（under）は
     * {@code vertical-lr} ではブロックの始点（左）、それ以外では終点。
     */
    private static float of(GridItem it, boolean first, boolean central, LayoutSession s) {
        float h = it.frag.height;
        if (!orthogonal(it, s)) return Baselines.resolve(it.frag, first, central, 0, h);
        return s.writingMode() == WritingModes.VERTICAL_LR ? Baselines.synthesize(h, 0, central) : Baselines.synthesize(0, h, central);
    }

    /** ベースラインで揃えない（加われない）項目の代わりの揃え: first は始点、last は終点（§9.3 の fallback）。 */
    static Alignment fallback(Style item, Style container) {
        return kind(item, container) == LAST ? Alignment.END : Alignment.START;
    }

    /** 測った断片から組ごとのベースラインを求め、各項目の shim を記録する（ベースラインで揃えない項目は 0）。 */
    static void shim(List<GridItem> items, Style container, LayoutSession s) {
        boolean central = Baselines.central(container, s.writingMode());
        Map<Integer, Float> first = null, last = null;
        float[] own = new float[items.size()];
        for (int i = 0; i < items.size(); i++) {
            GridItem it = items.get(i);
            it.shim = 0;
            it.baseline = participates(it, s) ? kind(it.box.style, container) : 0;
            if (it.baseline == 0) continue;
            float h = it.frag.height;
            if (it.baseline == FIRST) {
                own[i] = Math.max(0, it.g.mT) + of(it, true, central, s);
                if (first == null) first = new HashMap<>();
                first.merge(it.rowStart, own[i], Math::max);
            } else {
                own[i] = h + Math.max(0, it.g.mB) - of(it, false, central, s);
                if (last == null) last = new HashMap<>();
                last.merge(it.rowStart + it.rowSpan, own[i], Math::max);
            }
        }
        if (first == null && last == null) return;
        for (int i = 0; i < items.size(); i++) {
            GridItem it = items.get(i);
            if (it.baseline == FIRST) it.shim = first.get(it.rowStart) - own[i];
            else if (it.baseline == LAST) it.shim = last.get(it.rowStart + it.rowSpan) - own[i];
        }
    }

    /**
     * グリッドの容器の最初（{@code first}）・最後のベースライン（§10.7。内容ボックスの上端 {@code insetT} から）: 項目のある最初（最後）の
     * 行の、その行のベースラインの揃えに加わる項目（無ければ grid の順で最初〈最後〉の項目）のベースライン。項目が無ければ NaN。
     */
    static float container(List<GridItem> items, boolean first, float insetT, boolean central, LayoutSession s) {
        float b = raw(items, first, central, s);
        return Float.isNaN(b) ? Float.NaN : LayoutUnit.snap(insetT + b);
    }

    /** {@link #container} の丸める前の値（項目の座標の原点から。BX-354: 帯の上端からの値を流れの位置と足してから丸める）。 */
    static float raw(List<GridItem> items, boolean first, boolean central, LayoutSession s) {
        int row = first ? Integer.MAX_VALUE : Integer.MIN_VALUE;
        for (GridItem it : items) row = first ? Math.min(row, it.rowStart) : Math.max(row, it.rowStart + it.rowSpan);
        byte want = first ? FIRST : LAST;
        GridItem pick = null;
        for (GridItem it : items) {
            if ((first ? it.rowStart : it.rowStart + it.rowSpan) != row) continue;
            boolean aligned = it.baseline == want, pickAligned = pick != null && pick.baseline == want;
            boolean earlier = pick != null && (first ? it.colStart < pick.colStart : it.colStart > pick.colStart);
            if (pick == null || aligned && !pickAligned || aligned == pickAligned && earlier) pick = it;
        }
        if (pick == null) return Float.NaN;
        return pick.y + of(pick, first, central, s);
    }

    /** 揃えた項目の border-box の始点（領域 {@code areaY}・{@code areaH} の中。{@code mT}・{@code mB} は余白）。 */
    static float place(GridItem it, float areaY, float areaH, float mT, float mB) {
        return it.baseline == FIRST ? areaY + mT + it.shim : areaY + areaH - mB - it.frag.height - it.shim;
    }
}
