package io.github.bulixengine.core.l3_layout.block_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxRole;
import io.github.bulixengine.core.l2_document.css.computed_style.Style;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.multi_column.ColumnFlow;
import io.github.bulixengine.core.l3_layout.multi_column.ColumnMarks;
import io.github.bulixengine.core.l3_layout.multi_column.ColumnResult;
import io.github.bulixengine.core.l3_layout.fieldset_and_marker.ContainerBox;
import io.github.bulixengine.core.l3_layout.fieldset_and_marker.OutsideMarker;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.ColumnOutput;
import io.github.bulixengine.core.l3_layout.flow_placement.Floats;
import io.github.bulixengine.core.l3_layout.layout_fragment.FormattingEngine;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineFlow;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxGeometry;
import io.github.bulixengine.core.l3_layout.constraint_space.BoxSizing;
import io.github.bulixengine.core.l3_layout.constraint_space.Columns;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatBreaks;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.Fragmentainer;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxContext;
import io.github.bulixengine.core.l3_layout.constraint_space.MinMaxSizes;
import java.util.List;

/**
 * ブロックの流れ（Engine v3 BX-170）。{@code (BoxNode, ConstraintSpace) → LayoutFragment} の純粋な変換。
 *
 * <ul>
 *   <li>子がブロック水準だけなら、子のチャンクごとに {@code (BoxChunk ==, 子の制約) → FlowChunk} を使い回し、
 *       チャンクの上端は累積和で決める（{@code O(チャンク数 + 作り直したチャンクの中身)}）。</li>
 *   <li>子がインライン水準だけ（と畳まれる空白）なら {@link InlineFlow} で行に組む。</li>
 *   <li>混在なら、インライン水準の連なりを匿名の塊（{@code box == null}）にして 1 つの {@code FlowChunk} に並べる
 *       （チャンク単位では使い回さない。子は 1 つずつ照合する）。</li>
 * </ul>
 *
 * <p>余白の相殺: 兄弟の間・親と最初/最後の子（親に上/下の枠線・パディングが無く、独立した整形コンテキストでないとき）・
 * 高さ 0 の素通しの箱を、正の最大と負の最小の組で扱う。チャンクは前後の余白を相殺前のまま外へ出すので、
 * チャンクの中身は前のチャンクに依らない。段組の容器（{@link ColumnFlow}。BX-185）は中身を列の幅で組んでから列に分ける。</p>
 */
public final class BlockFlow implements FormattingEngine {
    public static final BlockFlow INSTANCE = new BlockFlow();

    private BlockFlow() { }

    @Override
    public LayoutFragment layout(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        Style st = node.style;
        ContainerBox cb = ContainerBox.of(node, space, prior, s); // 幅・ブロックの大きさ・legend（flex・grid と共有）
        BoxGeometry g = cb.g;
        boolean text = node.kind == BoxKind.TEXT;
        float ml = cb.marginLeft, cw = cb.cw();
        // 段組の容器は中身を列の幅で組み、後で列に分ける（ColumnFlow。BX-185）
        Columns mc = text || !Columns.declared(st) ? null : Columns.of(st, cw, s);
        float flowW = mc != null ? mc.width() : cw;
        int dir = st.facts.rtl ? ConstraintSpace.CONTAINER_RTL : 0;
        // fieldset の描画される legend は流れに入らず上の枠線にまたがり、中身ははみ出した分だけ下がる（FieldsetLegend）
        BoxNode legend = cb.legend();
        float spill = cb.spill();
        // 文書の根とルート要素（html）は独立した整形コンテキスト: 子と余白を相殺しない
        boolean docRoot = node.role == BoxRole.DOCUMENT;
        // 段組の中のスパナーも独立した整形コンテキスト（CSS Multicol 1 §6.1。子の余白は外へ出ない。WPT multicol-span-all-margin-nested-firstchild-001）
        boolean root = space.formattingRoot() || docRoot || node.role == BoxRole.ROOT || BoxGeometry.establishesBfc(st)
                || (space.inColumns() && Columns.spanner(node));
        // 子が段組の容器と同じ整形コンテキストにいるか（子孫の column-span: all がスパナーになる。ConstraintSpace#IN_COLUMNS。BX-309 ④）
        int cols = !text && (mc != null ||(space.inColumns() && !root && !st.facts.containsFixed)) ? ConstraintSpace.IN_COLUMNS : 0;
        // aspect-ratio: 高さが auto なら幅から決めた高さ（中身がそれより高ければ伸びる。自動の最小サイズ）。比で決めた高さは確定
        BoxSizing.Block bs = cb.bs;
        boolean heightAuto = bs.auto();
        boolean collapseTop = !root && g.pT == 0 && g.bT == 0;
        boolean collapseBottom = !root && g.pB == 0 && g.bB == 0 && heightAuto;
        // 文書の根の子（html）の % の高さの基準は初期包含ブロック（ビューポート）の高さ（CSS 2 §10.5）
        float childPct = docRoot ? space.availableBlockSize : bs.contentHeight(g, spill);
        // 同じ BFC の外の float（親が渡す。独立した整形コンテキストの根は受け取らない）を内容ボックス基準へ
        FloatSpace inherited = root || text || space.exclusions.isEmpty() ? FloatSpace.EMPTY
                : space.exclusions.at(-(ml + g.bL + g.pL), -(g.bT + g.pT + spill));
        FloatSpace floatsOut = FloatSpace.EMPTY;

        BoxChildren kids = node.flow;
        LineFragment[] lines = null;
        ChunkedFlow flow = null;
        FlowStack a;
        float insetL = cb.insetLeft(), insetT = cb.insetTop();
        // 外側の ::marker は中身より先に組む（最初の行がマーカーの箱も収める）。置くのは項目を整形した後（OutsideMarker）
        LayoutFragment outside = text ? null : OutsideMarker.layout(node, cw, prior, s);
        // 流れの外の子はインラインの内容の項目（行の中の静的位置。BX-344）: 流れの中のブロックと float が無ければ行だけの流れ
        if (legend == null && (text || (kids.hasInline() && !kids.hasInFlowBlock() && !kids.hasFloat() && !kids.hasBlockInInline()))) {
            InlineFlow.Result r = InlineFlow.layout(InlineFlow.Content.of(text ? List.of(node) : kids.toList(), st), st, text ? null : node.firstLine(), flowW, prior, prior != null && prior.box == node,
                    inherited.isEmpty() ? Floats.Around.NONE : new Floats.Around(inherited, 0, null, null, false), childPct, 0, true, outside, s);
            lines = r.lines().length > 0 ? r.lines() : null;
            a = new FlowStack(r.height());
            for (PendingOof p : r.pending()) cb.add(p.shift(insetL, insetT));
        } else if (kids.size() == 0) { // 積むものが無い
            a = new FlowStack(0);
        } else {
            ConstraintSpace base = s.space(flowW, Float.NaN, Float.NaN, Float.NaN, dir | cols);
            ConstraintSpace pct = Float.isNaN(childPct) ? base : s.space(flowW, Float.NaN, Float.NaN, childPct, dir | cols);
            // 段組の容器の前回の結果は、列に分ける前の中身（列の断片ではなく。ColumnOutput#whole）
            ChunkedFlow priorFlow = prior == null ? null : prior.columns != null && prior.columns.whole() != null ? prior.columns.whole() : prior.flow;
            FloatBreaks br = floatBreaks(mc, st, kids, space, insetT, heightAuto ? Float.NaN : bs.fixed() - g.vdec() - spill);
            a = new FlowChunks(node, legend, outside, base, pct, priorFlow, inherited, br, collapseTop, collapseBottom, insetT, mc != null, s).out;
            // 独立した整形コンテキストを作らない箱は、自分の部分木が置いた float を親へ返す（後ろの兄弟が避ける。border-box 基準）。根は中の float を
            // 含んで高さを決める
            if (!root) floatsOut = a.floats.shift(insetL, insetT);
            else if (!a.floats.isEmpty()) a.contentH = Math.max(a.contentH, LayoutUnit.snap(Math.max(0, a.floats.end())));
            flow = a.chunks.length > 0 ? new ChunkedFlow(a.chunks, a.chunkY) : null;
            for (int k = 0, first = 0; k < a.chunks.length; first += a.chunks[k++].frags.length) {
                if (a.chunks[k].pending == null) continue;
                for (PendingOof p : a.chunks[k].pending) cb.add(p.inFlow(insetL, insetT + a.chunkY[k], first));
            }
        }
        ColumnOutput rules = null;
        PlacedFragment[] split = null; // 列をまたぐ流れの外の子孫を器の並びで分けた断片（段組の容器が置く。BX-309 ⑥）
        if (mc != null) {
            // 外側の段組の列から断片化の器を受けた段組の容器（入れ子の段組。BX-309 ①）は、列の並びを器の高さで区切る
            ColumnResult r = ColumnFlow.fragment(node, mc, lines, flow, a.contentH, cb.ch(),
                    cw, childPct, dir, insetL, insetT, space.fragmentainer(), space.inColumns(), prior, s);
            rules = ColumnOutput.of(r.rules(), r.breaks(), flow, lines, r.shortage());
            lines = r.lines();
            flow = r.flow();
            a.contentH = r.height();
            split = r.oof();
            // 流れの外の子孫の静的位置を、それが入る列へ写す（BX-309 ②。WPT abspos-after-spanner-static-pos）
            if (r.windows() != null) cb.mapPending(p -> ColumnMarks.map(r.windows(), p, insetT));
        }
        float h = cb.height(a.contentH);
        // 文書の根の箱はビューポート（初期包含ブロック）の大きさのスクロールコンテナ。中身はスクロールの範囲になる（BX-356）
        if (docRoot && Float.isFinite(space.availableBlockSize)) h = space.availableBlockSize;
        // 使った高さが中身の auto の高さと違う（min-height・max-height・比で挟んだ）: 最後の子の下の余白は親の下の余白と隣り合わず、外へ渡さない
        // （中身の高さにも入れない。Chrome・Firefox と同じ。WPT margin-collapse-min-height-*。BX-308 ②）
        if (collapseBottom && (a.started || !collapseTop) && h != LayoutUnit.snap(a.contentH + g.vdec() + spill)) collapseBottom = false;

        float tp = Math.max(0, g.mT), tn = Math.min(0, g.mT), bp = Math.max(0, g.mB), bn = Math.min(0, g.mB);
        if (collapseTop) { tp = Math.max(tp, a.leadPos); tn = Math.min(tn, a.leadNeg); }
        if (collapseBottom) { bp = Math.max(bp, a.trailPos); bn = Math.min(bn, a.trailNeg); }
        // 素通し: 高さが auto か 0 の箱（CSS 2.2 §8.3.1。height: 0 と書いた箱も同じ）
        boolean through = collapseTop && (collapseBottom || !root && bs.fixed() == 0 && g.pB == 0 && g.bB == 0) && !a.started && lines == null && h == 0;
        LayoutFragment f = cb.finish(h, flow, lines, null).addPlaced(split).topMargin(tp, tn).bottomMargin(bp, bn).collapseThrough(through)
                .floatsOut(floatsOut).columns(rules).build();
        if (outside == null) return f;
        PlacedFragment marker = OutsideMarker.place(node, f, outside, cw, s);
        LayoutFragment.Builder out = f.with(space);
        float lineless = OutsideMarker.linelessBaseline(f, marker);
        if (!Float.isNaN(lineless)) { // 行の無い項目: マーカーが 1 行を作り、項目の高さとベースラインになる（OutsideMarker#linelessBaseline）
            h = cb.height(Math.max(a.contentH, marker.frag().height));
            out.height(h).collapseThrough(through && h == 0).baseline(lineless);
            marker = OutsideMarker.avoidFloats(marker, node, inherited, insetL, cw, s);
        }
        return out.prependPlaced(marker).build();
    }

    /**
     * 子の float を送る器の切れ目を、内容ボックスの座標で（無ければ null。BX-309 ⑨）: 断片化の器を受けた箱（段組の列をまたぐ、float を子に持つ
     * ブロック。{@code FloatPush}）は器の切れ目、高さの確定した {@code column-fill: auto} の段組の容器は列の切れ目（列の高さ {@code colH} ごと。
     * 子にスパナーがあれば列の並びが変わるので渡さない）。段組の容器が受けた器は列の並びを区切るもので、中の float には渡さない。
     */
    private static FloatBreaks floatBreaks(Columns mc, Style st, BoxChildren kids, ConstraintSpace space, float insetT, float colH) {
        Fragmentainer fr = space.fragmentainer();
        if (mc == null) return fr == null ? null : new FloatBreaks(fr.first() - insetT, fr.next(), fr.atStart() ? 0 : Float.NEGATIVE_INFINITY); // 器の先頭の箱の内容ボックスの上端までは区切れない（上の辺と最初の子の間は区切りの位置でない）
        if (fr != null || !(colH > Fragmentainer.EPS) || st.rare.columnFill != io.github.bulixengine.core.l2_document.css.keyword_types.PropertyKeywords.ColumnFill.AUTO) return null;
        for (BoxNode k : kids.toList()) if (Columns.spanner(k)) return null;
        return new FloatBreaks(colH, colH, 0);
    }

    @Override
    public MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession s) {
        Style st = node.style;
        BoxGeometry g = new BoxGeometry(st, Float.NaN, s);
        MinMaxContext kidCtx = ctx.forChildren(node, g, s);
        float min = 0, max = 0;
        BoxChildren kids = node.flow;
        if (node.kind == BoxKind.TEXT || !kids.hasBlock()) {
            MinMaxSizes m = InlineFlow.minMax(node.kind == BoxKind.TEXT ? List.of(node) : kids.toList(), st, true, kidCtx, s);
            min = m.min;
            max = m.max;
        } else {
            MinMaxSizes m = new FlowMinMax(st, kidCtx, s).measure(kids.toList());
            min = m.min;
            max = m.max;
        }
        if (node.kind != BoxKind.TEXT && Columns.declared(st)) { // 段組の容器: max-content は列の数だけ並べた幅
            MinMaxSizes m = Columns.minMax(st, min, max, s);
            min = m.min;
            max = m.max;
        }
        return new MinMaxSizes(LayoutUnit.snap(min + g.hdec()), LayoutUnit.snap(max + g.hdec()));
    }
}
