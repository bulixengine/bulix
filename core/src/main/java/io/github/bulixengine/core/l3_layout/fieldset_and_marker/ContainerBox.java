package io.github.bulixengine.core.l3_layout.fieldset_and_marker;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxRole;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;

import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PriorChildren;
import io.github.bulixengine.core.l3_layout.absolute_position.Anchors;
import io.github.bulixengine.core.l3_layout.absolute_position.OutOfFlow;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;

/**
 * 整形文脈の始めと終わり（BX-357 C4・BX-372）。ブロック・flex・グリッド・表の容器が中身を組む前に決める寸法を持ち、組み終えた中身を断片にする
 * （{@link #height}・{@link #finish}）。1 回の整形の間だけの作業域。
 *
 * <ul>
 *   <li><b>始め</b>（{@link #of}）: 幅と auto の余白・ブロックの大きさは共通のサイジング核（{@link BoxSizing}）、fieldset の描画される legend は
 *       {@link FieldsetLegend} が決める。表は列幅から幅を決めるので、決めた値で直接作る。</li>
 *   <li><b>終わり</b>: 高さの確定・流れの外の箱を置くか上へ渡すかの振り分け・置いた箱の中の fixed の持ち上げ・legend。組み方ごとに違う値
 *       （余白の相殺・ベースライン・段組・float）は、返した {@link LayoutFragment.Builder} に組み方が足す。</li>
 * </ul>
 *
 * <p>以前は 4 つの組み方が終わりの手順を 1 つずつ持ち、包含ブロックの決め方を直すたびに 4 か所を直していた。到達範囲（はみ出し）は
 * {@code ScrollableOverflow} が断片から求めるので、ここでは作らない。始めと終わりを 1 つの物にしたのは、箱ごとに作る物を増やさないため。</p>
 */
public final class ContainerBox {
    /** 包含ブロックが箱ごとに違う容器（グリッドの線が示す領域）の、箱の包含ブロック {x, y, 幅, 高さ}（border-box の左上から）。 */
    public interface Areas {
        float[] area(Style item);
    }

    private final BoxNode node;
    private final ConstraintSpace space;
    private final LayoutFragment prior;
    private final LayoutSession s;
    /** 容器の余白・枠線・padding。 */
    public final BoxGeometry g;
    /** border-box の幅と、左の余白（auto を解決した値）。 */
    public final float width, marginLeft;
    /** ブロックの大きさ（固定の高さと aspect-ratio の下限）。 */
    public final BoxSizing.Block bs;
    /** 置いた fieldset の legend（無ければ null）。 */
    private final FieldsetLegend.Placed lp;
    /** 流れの外の子孫の静的位置（border-box 基準）。作るのは有るときだけ。 */
    private List<PendingOof> pend;

    public ContainerBox(BoxNode node, ConstraintSpace space, BoxGeometry g, float width, float marginLeft, BoxSizing.Block bs, FieldsetLegend.Placed lp,
                 LayoutFragment prior, LayoutSession s) {
        this.node = node;
        this.space = space;
        this.g = g;
        this.width = width;
        this.marginLeft = marginLeft;
        this.bs = bs;
        this.lp = lp;
        this.prior = prior;
        this.s = s;
    }

    public static ContainerBox of(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        BoxGeometry g = new BoxGeometry(node.style, space.edgeBase(), space, s); // 枠線を重ねる表のセルは表が決めた枠線（space.borders）
        BoxSizing.Inline in = BoxSizing.inFlowWidth(node, space, g, s);
        float w = in.width();
        BoxSizing.Block bs = BoxSizing.blockSize(node, space, g, w, true, s); // aspect-ratio の高さは内容の高さの下限
        BoxNode legend = FieldsetLegend.of(node);
        FieldsetLegend.Placed lp = legend == null ? null : FieldsetLegend.place(legend, g, Math.max(0, w - g.hdec()), prior, s);
        return new ContainerBox(node, space, g, w, in.marginLeft(), bs, lp, prior, s);
    }

    /** 内容ボックスの幅。 */
    public float cw() {
        return Math.max(0, width - g.hdec());
    }

    /** 内容ボックスの高さ（不定なら NaN）。 */
    public float ch() {
        return bs.auto() ? Float.NaN : Math.max(0, bs.fixed() - g.vdec() - spill());
    }

    /** fieldset の描画される legend（無ければ null）。 */
    public BoxNode legend() {
        return lp == null ? null : lp.frag().frag().box;
    }

    /** legend が上の枠線からはみ出して中身を押し下げる量。 */
    public float spill() {
        return lp == null ? 0 : lp.spill();
    }

    /** 内容ボックスの左上（border-box から）の x。 */
    public float insetLeft() {
        return g.bL + g.pL;
    }

    /** 内容ボックスの左上（border-box から）の y。legend のはみ出しの分だけ下がる。 */
    public float insetTop() {
        return g.bT + g.pT + spill();
    }

    /** 流れの外の子孫を足す（足した順に置く）。 */
    public void add(PendingOof p) {
        if (pend == null) pend = new ArrayList<>();
        pend.add(p);
    }

    /** 塊が持つ流れの外の子孫を、塊の位置 {@code chunkY}（内容ボックスから）の分ずらして足す。 */
    public void addFrom(FlowChunk[] chunks, float[] chunkY) {
        for (int k = 0; k < chunks.length; k++) {
            if (chunks[k].pending == null) continue;
            for (PendingOof q : chunks[k].pending) add(q.shift(insetLeft(), insetTop() + chunkY[k]));
        }
    }

    /** 足した静的位置を写し直す（段組が中身を列へ分けた後）。 */
    public void mapPending(UnaryOperator<PendingOof> f) {
        if (pend != null) pend.replaceAll(f);
    }

    /** 中身の高さ {@code contentH} から決まる箱の高さ（border-box）。 */
    public float height(float contentH) {
        return BoxSizing.finishHeight(node, space, g, bs, contentH + g.vdec() + spill(), s);
    }

    /**
     * 高さ {@code h} に決まった箱の断片を作り始める。{@code areas} は箱ごとの包含ブロック（null なら padding の箱。文書の根は初期包含ブロック）。
     */
    public LayoutFragment.Builder finish(float h, ChunkedFlow flow, LineFragment[] lines, Areas areas) {
        PlacedFragment[] placed = null;
        PendingOof[] up = null;
        if (pend != null) { // 断片の作業域（LayoutSession#fragment）を開く前に、中身を整形する仕事を済ませる
            OutOfFlow.Split sp = docRoot() ? new OutOfFlow.Split(pend, null) : OutOfFlow.route(pend, node.style);
            if (!sp.here().isEmpty()) placed = place(sp.here(), h, flow, lines, areas);
            if (!docRoot()) up = OutOfFlow.withEscaped(sp.up(), placed); // 置いた箱の中の fixed も上へ渡す
        }
        if (lp != null) placed = PlacedFragment.concat(new PlacedFragment[]{lp.frag()}, placed); // legend は置いた断片として持つ（流れの外と同じく border-box 基準）
        return s.fragment(node, space, width, h).box(g, marginLeft).inset(insetLeft(), insetTop())
                .flow(flow).lines(lines).placed(placed).pending(up);
    }

    /** 文書の根は初期包含ブロックで fixed も置く。位置指定の箱は absolute だけを置き、fixed は上へ渡す。 */
    private boolean docRoot() {
        return node.role == BoxRole.DOCUMENT;
    }

    private PlacedFragment[] place(List<PendingOof> here, float h, ChunkedFlow flow, LineFragment[] lines, Areas areas) {
        Anchors anchors = Anchors.of(flow, lines, insetLeft(), insetTop(), node.style.facts.rtl);
        PriorChildren priors = PriorChildren.oof(prior, s); // 前回の候補は 1 つの表から引く（BX-335）
        if (areas != null) {
            PlacedFragment[] placed = null;
            for (PendingOof p : here) {
                float[] a = areas.area(p.box().style);
                placed = PlacedFragment.concat(placed, OutOfFlow.layout(List.of(p), a[0], a[1], a[2], a[3], priors, anchors, s));
            }
            return placed;
        }
        if (docRoot()) {
            float cbH = Float.isFinite(space.availableBlockSize) ? space.availableBlockSize : Math.max(0, h - g.bT - g.bB);
            PlacedFragment[] placed = OutOfFlow.layout(here, 0, 0, width, cbH, priors, anchors, s);
            // 置いた箱の中の fixed もその場で置き切る
            for (PendingOof[] esc = OutOfFlow.withEscaped(null, placed); esc != null; ) {
                PlacedFragment[] more = OutOfFlow.layout(List.of(esc), 0, 0, width, cbH, priors, anchors, s);
                placed = PlacedFragment.concat(placed, more);
                esc = OutOfFlow.withEscaped(null, more);
            }
            return placed;
        }
        float boxH = space.cellContent() && !bs.auto() ? Math.max(h, bs.fixed()) : h; // セルは表が伸ばした箱（指定・行の高さ）で置く
        return OutOfFlow.layout(here, g.bL, g.bT, Math.max(0, width - g.bL - g.bR), Math.max(0, boxH - g.bT - g.bB), priors, anchors, s);
    }
}
