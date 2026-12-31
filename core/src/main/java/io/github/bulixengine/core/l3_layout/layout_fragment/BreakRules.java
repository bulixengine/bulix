package io.github.bulixengine.core.l3_layout.layout_fragment;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.ComputedStyle;
import io.github.bulixengine.core.l2_document.css.property_values.length_and_calc.CssLength;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.computed_style.StyleFacts;
import io.github.bulixengine.core.l2_document.css.keyword_types.Overflow;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.Columns;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;

/**
 * 断片化の規則（CSS Fragmentation 3。BX-309 ⑧）: 箱を器の境で分けてよいか・区切りを避けるか・切り口の扱いを、レイアウトの入力（スタイルと組んだ
 * 断片）だけから答える。上から組む歩き手（{@code Fragmenter}）と列の組み（{@code ColumnFlow}）が読む。描画だけの値で分け方を変えない。
 */
public final class BreakRules {
    private BreakRules() { }

    /**
     * 中身を器ごとに分けてよい箱か: 中身（行か子）か上下の辺を持つ {@link #fragmentable} な箱か、匿名の行の塊。中身も辺も無い箱は高さで切る
     * （{@link #breakable}）。高さ 0 の箱も、下へはみ出す中身を持てば分ける（WPT spanner-in-child-after-parallel-flow-004）。上へはみ出す中身
     * （負の余白）だけなら分けない（WPT multicol-span-all-014）。
     */
    public static boolean splittable(LayoutFragment f, LayoutSession s) {
        if ((f.height <= 0 && !overflowsBelow(f)) || sliced(f)) return false;
        if (f.box == null) return hasContent(f);
        return (hasContent(f) || f.insetTop > 0 || bottomEdge(f, s) > 0) && fragmentable(f, s);
    }

    /**
     * 中身も辺も無い箱を高さで器の境に切ってよいか（背景だけの箱・高さを指定した空の箱）。{@code break-inside: avoid} の空の箱も切れ、器に丸ごと
     * 収まれば切らない（WPT css-break single-line-column-flex-fragmentation-015）。流れの外の子だけを置いた箱も切る（WPT
     * out-of-flow-in-multicolumn-012）。
     */
    public static boolean breakable(LayoutFragment f, LayoutSession s) {
        return f.box != null && !hasContent(f) && f.height > 0 && !sliced(f) && f.insetTop == 0 && bottomEdge(f, s) == 0
                && fragmentable(f, s);
    }

    /** 中身の下端が箱の内容ボックスの上端より下にあるか（高さ 0 の箱の中身が下へはみ出すか）。 */
    private static boolean overflowsBelow(LayoutFragment f) {
        if (!hasContent(f)) return false;
        float reach = Float.NEGATIVE_INFINITY;
        if (f.lines != null) for (LineFragment l : f.lines) reach = Math.max(reach, l.y() + l.height());
        if (f.flow != null) {
            float[] r = {reach};
            f.flow.forEach((c, cx, cy) -> r[0] = Math.max(r[0], cy + c.height));
            reach = r[0];
        }
        return reach > Fragmentainer.EPS;
    }

    static boolean hasContent(LayoutFragment f) {
        return (f.lines != null && f.lines.length > 0) || (f.flow != null && f.flow.size() > 0);
    }

    /**
     * ブロックの流れ・flex・grid・表の箱で、スクロールコンテナでも段組の容器でも size containment でもない（上下の枠線・パディングは持ってよい。
     * 切った辺は描き分ける）。flex・grid・表の項目・行・セルは並ぶ位置のまま同じ区切りの線で切る（平行の流れ）。
     */
    public static boolean fragmentable(LayoutFragment f, LayoutSession s) {
        BoxNode b = f.box;
        FormattingKind e = FormattingKind.of(b, s.writingMode());
        boolean flows = e == FormattingKind.BLOCK || e == FormattingKind.FLEX || e == FormattingKind.GRID || e == FormattingKind.TABLE;
        return flows && !Columns.declared(b.style) && splitsInside(b.style);
    }

    /** 器で切った断片か（入れ子の段組を器で組んだ形を含む。もう一度は分けない）。 */
    private static boolean sliced(LayoutFragment f) {
        return f.space.breakToken() != null || f.space.fragmentainer() != null;
    }

    /**
     * 外側の列で行に分けてよい入れ子の段組の容器か: 流れの中のブロック水準の段組の容器で、スクロールコンテナでも {@code break-inside: avoid} でも
     * size containment でもなく、他の付加の入力（表のセル・サブグリッド）を持たない。
     */
    public static boolean nestable(LayoutFragment f, LayoutSession s) {
        BoxNode b = f.box;
        if (b == null || f.height <= 0 || f.oof != null || f.space.extras != null || !b.kind.blockLevel() || FloatSpace.isFloat(b) || b.outOfFlowPositioned()) {
            return false;
        }
        return Columns.declared(b.style) && FormattingKind.of(b, s.writingMode()) == FormattingKind.BLOCK && splitsInside(b.style) && !avoidsInside(b.style);
    }

    /** 中身を器で分けられるスタイルか（スクロールコンテナ・size containment でない。{@code overflow: clip} は分け、断片ごとに切り抜く）。 */
    private static boolean splitsInside(Style st) {
        if (!clipOrVisible(st.facts.overflowX) || !clipOrVisible(st.facts.overflowY)) return false;
        return (st.facts.containment & ComputedStyle.CONTAIN_SIZE) == 0;
    }

    private static boolean clipOrVisible(Overflow o) {
        return o == Overflow.VISIBLE || o == Overflow.CLIP;
    }

    /** 中の区切りを避ける箱か（{@code break-inside: avoid}・{@code avoid-column}。avoid-page・avoid-region は列に効かない）。 */
    public static boolean avoidsInside(Style st) {
        if (st.rare == null || st.rare.breakInside == null) return false;
        return switch (st.rare.breakInside) {
            case AUTO, AVOID_PAGE, AVOID_REGION -> false;
            case AVOID, AVOID_COLUMN -> true;
        };
    }

    /** layout containment の箱か（中の区切りの印は外へ伝わらない。CSS Containment 2）。 */
    public static boolean containsLayout(LayoutFragment f) {
        return f.box != null && (f.box.style.facts.containment & ComputedStyle.CONTAIN_LAYOUT) != 0;
    }

    /** 箱の高さ（論理のブロックの寸法）を指定した長さで決めたか（auto・内在の語でない）。 */
    public static boolean specifiedHeight(LayoutFragment f, LayoutSession s) {
        if (f.box == null) return false;
        long v = LogicalBox.height(f.box.style, s.writingMode());
        return CssLength.isDeclared(v) && !CssLength.isAuto(v) && !CssLength.isKeyword(v);
    }

    /** 箱 {@code f} が子を行に並べる容器（主軸の横の flex・grid）か（同じ上端の子は 1 つの行として区切る。{@code ColumnBreaker#ROW}）。 */
    public static boolean rowItems(LayoutFragment f, LayoutSession s) {
        if (f.box == null) return false;
        FormattingKind e = FormattingKind.of(f.box, s.writingMode());
        if (e == FormattingKind.GRID) return true;
        if (e != FormattingKind.FLEX) return false;
        var d = f.box.style.flexGrid.flexDirection;
        return d == null || d.isRow();
    }

    /** 箱 {@code f} が主軸の縦の flex の容器か（項目の高さは flex で決まり、指定した高さで決まらない）。 */
    public static boolean columnFlex(LayoutFragment f, LayoutSession s) {
        if (f.box == null || FormattingKind.of(f.box, s.writingMode()) != FormattingKind.FLEX) return false;
        var d = f.box.style.flexGrid.flexDirection;
        return d != null && !d.isRow();
    }

    /** 箱の高さに上限 {@code max-height} を指定したか。 */
    public static boolean maxHeight(LayoutFragment f, LayoutSession s) {
        if (f.box == null) return false;
        long v = LogicalBox.maxHeight(f.box.style, s.writingMode());
        return CssLength.isDeclared(v) && !CssLength.isKeyword(v);
    }

    /**
     * flex・grid の容器の、内容ボックスの上端から最初の中身の上端までの空き（{@code align-content}・項目の余白。無ければ 0）。区切りで切り捨てない
     * 空きで、器の下端で切れる（WPT css-break multi-line-row-flex-fragmentation-036）。
     */
    public static float leadingGap(LayoutFragment f, LayoutSession s) {
        if (f.box == null || f.flow == null || f.flow.size() == 0) return 0;
        FormattingKind e = FormattingKind.of(f.box, s.writingMode());
        if (e != FormattingKind.FLEX && e != FormattingKind.GRID) return 0;
        float[] top = {Float.POSITIVE_INFINITY};
        f.flow.forEach((c, cx, cy) -> top[0] = Math.min(top[0], cy));
        return top[0] > Fragmentainer.EPS && top[0] != Float.POSITIVE_INFINITY ? top[0] : 0;
    }

    /** 箱の下の枠線とパディング（論理の下辺）。 */
    public static float bottomEdge(LayoutFragment f, LayoutSession s) {
        if (f.box == null) return 0;
        Style st = f.box.style;
        int wm = s.writingMode();
        return BoxGeometry.len(st, LogicalBox.borderWidth(st, LogicalBox.BOTTOM, wm), f.space.availableWidth, s)
                + BoxGeometry.len(st, LogicalBox.padding(st, LogicalBox.BOTTOM, wm), f.space.availableWidth, s);
    }

    /**
     * 組んだ中身の座標での箱の高さ: 指定した高さは中のスパナー（列の幅で組んだ高さの和 {@code spans}）を数えない（スパナーは列の並びの外。
     * WPT multicol-span-all-children-height-004a/006）。中身で決まる高さは、列の幅で組んだときにスパナーを含めて数えている。
     */
    public static float ownHeight(LayoutFragment f, float spans, LayoutSession s) {
        return f.height + (spans > 0 && specifiedHeight(f, s) ? spans : 0);
    }

    /**
     * 箱 {@code f} が切り抜きか重なりの文脈を持つか（中で置いた流れの外の箱を器で分けない。分けた断片は段組の容器が置くので、{@code f} の
     * 切り抜き・効果が掛からなくなる）。
     */
    public static boolean isolates(LayoutFragment f) {
        if (f.box == null) return false;
        StyleFacts x = f.box.style.facts;
        return !x.overflowVisible() || x.stackingByStyle || x.containsFixed;
    }

    /**
     * 断片 {@code f} の上端から、箱の下端と行・子の断片（はみ出す子孫を含む）の下端の大きい方まで。スクロールコンテナ・切り抜く箱の中は数えず、
     * 流れの外の子も数えない。
     */
    public static float reach(LayoutFragment f) {
        float r = f.height;
        if (f.lines != null) for (LineFragment l : f.lines) r = Math.max(r, f.insetTop + l.y() + l.height());
        if (f.flow != null) {
            float[] acc = {r};
            f.flow.forEach((c, cx, cy) -> acc[0] = Math.max(acc[0], f.insetTop + cy + (clips(c) ? c.height : reach(c))));
            r = acc[0];
        }
        return r;
    }

    private static boolean clips(LayoutFragment f) {
        return f.box != null && (f.box.style.facts.overflowX != Overflow.VISIBLE || f.box.style.facts.overflowY != Overflow.VISIBLE);
    }

    /** 箱 {@code f} の中のスパナー（同じ整形コンテキストの子孫）の、列の幅で組んだ高さの和。 */
    public static float spanHeight(LayoutFragment f) {
        if (f.flow == null) return 0;
        float[] sum = {0};
        f.flow.forEach((c, cx, cy) -> {
            if (c.box != null && c.space.inColumns() && Columns.spanner(c.box)) sum[0] += c.height;
            else if (c.space.inColumns()) sum[0] += spanHeight(c);
        });
        return sum[0];
    }
}
