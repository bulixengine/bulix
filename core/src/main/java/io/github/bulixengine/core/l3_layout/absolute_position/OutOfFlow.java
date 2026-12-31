package io.github.bulixengine.core.l3_layout.absolute_position;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l2_document.css.keyword_types.Position;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PriorChildren;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.Insets;
import io.github.bulixengine.core.l3_layout.constraint_space.LogicalBox;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import java.util.List;

/**
 * 位置指定（Engine v3 BX-181）。
 *
 * <ul>
 *   <li><b>relative</b>: 流れは変えず、親が子を置く位置にずれ（{@code left/right/top/bottom}）を足す（{@link LayoutFragment#relativeOffset}）。</li>
 *   <li><b>absolute / fixed</b>: 流れから外し、静的位置（あるはずだった余白の箱の左上）を {@link PendingOof} として断片に載せて上へ渡す。
 *       包含ブロック（{@code position} が static でない最も近い祖先、無ければ文書の根）が自分の大きさを決めた後で
 *       {@link #layout} で整形し、{@link PlacedFragment} として自分の断片に持つ（LayoutNG と同じ形。断片は純粋な出力のまま）。</li>
 * </ul>
 *
 * <p>BX-181 の範囲外: {@code fixed} の包含ブロックはビューポートでなく文書の根（スクロール 0 のときに一致）・{@code sticky}。
 * {@code anchor()} などのアンカー位置指定は {@link AnchorPlacement}（BX-179）。</p>
 */
public final class OutOfFlow {
    private OutOfFlow() { }

    /**
     * 流れの外の子孫の包含ブロックになるか（{@code position} が static でない、または {@code transform}・{@code filter}・layout / paint
     * containment・それらか {@code position} を挙げた {@code will-change}。文書の根は呼び出し側が足す）。
     */
    public static boolean containsOutOfFlow(Style st) {
        Position p = st.box.position;
        return p != null && p != Position.STATIC || st.facts.containsFixed || st.facts.containsAbsolute;
    }

    /** 流れの外の子孫の振り分け: この箱が置く分（{@code here}）と、上へ渡す分（{@code up}。無ければ null）。 */
    public record Split(List<PendingOof> here, PendingOof[] up) { }

    /**
     * 流れの外の子孫 {@code pend} を、箱（スタイル {@code st}）が包含ブロックとして置く分と上へ渡す分に分ける。位置指定の箱は
     * {@code absolute} だけを置き、{@code fixed}（包含ブロックはビューポート。新経路では文書の根）は上へ渡す（CSS 2.2 §10.1）。
     * 位置指定でない箱は全てを上へ渡す。{@code transform} などで {@code fixed} の包含ブロックにもなる箱は全てを置く（CSS Transforms 1 §2）。
     */
    public static Split route(List<PendingOof> pend, Style st) {
        if (!containsOutOfFlow(st)) return new Split(List.of(), pend.toArray(PendingOof.NONE));
        if (st.facts.containsFixed) return new Split(pend, null);
        List<PendingOof> here = null, up = null;
        for (PendingOof p : pend) {
            if (p.box().style.box.position == Position.FIXED) {
                if (up == null) up = new java.util.ArrayList<>();
                up.add(p);
            } else {
                if (here == null) here = new java.util.ArrayList<>(pend.size());
                here.add(p);
            }
        }
        return new Split(here == null ? List.of() : here, up == null ? null : up.toArray(PendingOof.NONE));
    }

    /**
     * 置いた流れの外の断片 {@code placed} が上へ渡した {@code fixed}（置いた位置の分ずらして包含ブロックの border-box 基準にする）を
     * {@code up} に足した列。無ければ {@code up} のまま（null もあり得る）。
     */
    public static PendingOof[] withEscaped(PendingOof[] up, PlacedFragment[] placed) {
        if (placed == null) return up;
        List<PendingOof> out = null;
        for (PlacedFragment p : placed) {
            PendingOof[] pend = p.frag().pending;
            if (pend == null) continue;
            if (out == null) {
                out = new java.util.ArrayList<>();
                if (up != null) out.addAll(List.of(up));
            }
            for (PendingOof q : pend) { // 道は置いた箱までの道に、箱の中の道を続ける
                out.add(new PendingOof(q.box(), q.x() + p.x(), q.y() + p.y(), q.areaW(), q.areaH(), q.alignX(), q.alignY(), -1, (p.path() != null ? p.path().then(q.path()) : q.path())));
            }
        }
        return out == null ? up : out.toArray(PendingOof.NONE);
    }

    /**
     * 包含ブロックのパディングの箱（border-box 基準の左上 {@code cbX, cbY}・大きさ {@code cbW, cbH}）で、流れの外の箱を整形して置く。
     * {@code priors} は包含ブロックの前回の置いた断片（{@link PriorChildren#oof}。1 回の包含ブロックの整形で共有し、箱ごとに先頭から探し直さない。BX-335）。{@code anchors} は包含ブロックの中のアンカー（BX-179。
     * {@code anchor()} などを使う箱は {@link AnchorPlacement} が置き、置いた断片は後ろの箱のアンカーになる）。
     */
    public static PlacedFragment[] layout(List<PendingOof> list, float cbX, float cbY, float cbW, float cbH, PriorChildren priors, Anchors anchors,
                                   LayoutSession s) {
        PlacedFragment[] out = new PlacedFragment[list.size()];
        for (int i = 0; i < out.length; i++) {
            PendingOof p = list.get(i);
            BoxNode box = p.box();
            Style st = box.style;
            if (AnchorPlacement.applies(st)) {
                out[i] = AnchorPlacement.place(p, cbX, cbY, cbW, cbH, PriorChildren.take(priors, box), anchors, s);
                if (anchors != null) anchors.placed(out[i]);
                continue;
            }
            BoxGeometry g = new BoxGeometry(st, cbW, s);
            int wm = s.writingMode();
            float l = Insets.px(st, LogicalBox.inset(st, LogicalBox.LEFT, wm), cbW, s), r = Insets.px(st, LogicalBox.inset(st, LogicalBox.RIGHT, wm), cbW, s);
            float t = Insets.px(st, LogicalBox.inset(st, LogicalBox.TOP, wm), cbH, s), b = Insets.px(st, LogicalBox.inset(st, LogicalBox.BOTTOM, wm), cbH, s);
            // 大きさは共通のサイジング核の式（BoxSizing。アンカー配置と同じ）: 高さが auto なら上下のオフセットの間いっぱい
            float fixedH = BoxSizing.absoluteHeight(box, g, cbH, t, b, true, s);
            boolean heightFromInsets = Float.isNaN(g.specifiedHeight(st, cbH, s)) && BoxSizing.heightFromInsets(box, t, b, s);
            // 内在サイズの文脈: 包含ブロックの高さと、決まった高さ（縦書きの根はそれを行の長さにする。整形に渡す制約と同じ）
            MinMaxContext ctx = MinMaxContext.of(cbH, fixedH);
            boolean widthFromInsets = BoxSizing.widthFromInsets(box, g, cbW, l, r, ctx, s);
            float w = BoxSizing.absoluteWidth(box, g, cbW, l, r, true, ctx, s);
            ConstraintSpace space = s.childSpace(box, cbW, w, fixedH, cbH, ConstraintSpace.FORMATTING_ROOT);
            LayoutFragment f = s.cache().layout(box, space, PriorChildren.take(priors, box), s);
            float ml = g.mL, mt = g.mT;
            // 左右（上下）のオフセットと幅（高さ）が決まっていて余白が auto なら、余りを auto の余白へ配る（CSS 2.2 §10.3.7・§10.6.4）
            if (!Float.isNaN(l) && !Float.isNaN(r) && !widthFromInsets) {
                ml = BoxSizing.absoluteStartMargin(cbW - l - r - f.width, g.mL, g.mR, g.autoML, g.autoMR, true, st.facts.rtl);
            }
            if (!Float.isNaN(t) && !Float.isNaN(b) && !heightFromInsets) {
                mt = BoxSizing.absoluteStartMargin(cbH - t - b - f.height, g.mT, g.mB, g.autoMT, g.autoMB, false, false);
            }
            float x = !Float.isNaN(l) ? cbX + l + ml : !Float.isNaN(r) ? cbX + cbW - r - f.width - g.mR
                    : p.x() + g.mL + p.dx(f.width + g.mL + g.mR);
            float y = !Float.isNaN(t) ? cbY + t + mt : !Float.isNaN(b) ? cbY + cbH - b - f.height - g.mB
                    : p.y() + g.mT + p.dy(f.height + g.mT + g.mB);
            out[i] = new PlacedFragment(f, LayoutUnit.snap(x), LayoutUnit.snap(y), p.path());
            if (anchors != null) anchors.placed(out[i]);
        }
        return out;
    }
}
