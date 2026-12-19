package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.dom.element.ElementRole;
import com.nishiyu.enderframelib.core.box.BoxChildren;
import com.nishiyu.enderframelib.core.box.BoxChunk;
import com.nishiyu.enderframelib.core.box.BoxKind;
import com.nishiyu.enderframelib.core.box.BoxNode;
import com.nishiyu.enderframelib.core.box.BoxRole;
import com.nishiyu.enderframelib.core.css.CssLength;
import com.nishiyu.enderframelib.core.css.Style;
import com.nishiyu.enderframelib.core.kernel.LayoutUnit;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * ブロックの流れ（Engine v3 M2a）。{@code (BoxNode, ConstraintSpace) → LayoutFragment} の純粋な変換。
 *
 * <ul>
 *   <li>子がブロック水準だけなら、子のチャンクごとに {@code (BoxChunk ==, 子の制約) → FlowChunk} を使い回し、
 *       チャンクの上端は累積和で決める（{@code O(チャンク数 + 作り直したチャンクの中身)}）。</li>
 *   <li>子がインライン水準だけ（と畳まれる空白）なら {@link InlineFlow} で行に組む。</li>
 *   <li>混在なら、インライン水準の連なりを匿名の塊（{@code box == null}）にして 1 つの {@link FlowChunk} に並べる
 *       （チャンク単位では使い回さない。子は 1 つずつ照合する）。</li>
 * </ul>
 *
 * <p>余白の相殺: 兄弟の間・親と最初/最後の子（親に上/下の枠線・パディングが無く、独立した整形コンテキストでないとき）・
 * 高さ 0 の素通しの箱を、正の最大と負の最小の組で扱う。チャンクは前後の余白を相殺前のまま外へ出すので、
 * チャンクの中身は前のチャンクに依らない。段組の容器（{@link Multicol}。M3c）は中身を列の幅で組んでから列に分ける。</p>
 */
final class BlockFlow implements FormattingEngine {
    static final BlockFlow INSTANCE = new BlockFlow();

    private BlockFlow() { }

    @Override
    public LayoutFragment layout(BoxNode node, ConstraintSpace space, LayoutFragment prior, LayoutSession s) {
        Style st = node.style;
        float cbw = space.availableWidth;
        BoxGeometry g = new BoxGeometry(st, space.edgeBase(), space, s); // 枠線を重ねる表のセルは表が決めた枠線（space.borders）
        boolean text = node.kind == BoxKind.TEXT;
        BoxSizing.Inline iw = BoxSizing.inFlowWidth(node, space, g, s); // 幅と auto の余白（共通のサイジング核。M8-1）
        float w = iw.width(), ml = iw.marginLeft();
        float cw = Math.max(0, w - g.hdec());
        // 段組の容器は中身を列の幅で組み、後で列に分ける（Multicol。M3c）
        Multicol.Columns mc = text || !Multicol.is(st) ? null : Multicol.columns(st, cw, s);
        float flowW = mc != null ? mc.width() : cw;
        int dir = st.facts.rtl ? ConstraintSpace.CONTAINER_RTL : 0;
        // fieldset の描画される legend は流れに入らず上の枠線にまたがり、中身ははみ出した分だけ下がる（FieldsetLegend）
        BoxNode legend = text ? null : FieldsetLegend.of(node);
        FieldsetLegend.Placed lp = legend == null ? null : FieldsetLegend.place(legend, g, cw, prior, s);
        float spill = lp == null ? 0 : lp.spill();
        // 文書の根とルート要素（html）は独立した整形コンテキスト: 子と余白を相殺しない
        boolean docRoot = node.role == BoxRole.DOCUMENT;
        // 段組の中のスパナーも独立した整形コンテキスト（CSS Multicol 1 §6.1。子の余白は外へ出ない。WPT multicol-span-all-margin-nested-firstchild-001）
        boolean root = space.formattingRoot() || docRoot || node.role == BoxRole.ROOT || BoxGeometry.establishesBfc(st)
                || (space.inColumns() && Multicol.spanner(node));
        // 子が段組の容器と同じ整形コンテキストにいるか（子孫の column-span: all がスパナーになる。ConstraintSpace#IN_COLUMNS。M8-7 ④）
        int cols = !text && (mc != null ||(space.inColumns() && !root && !st.facts.containsFixed)) ? ConstraintSpace.IN_COLUMNS : 0;
        // aspect-ratio: 高さが auto なら幅から決めた高さ（中身がそれより高ければ伸びる。自動の最小サイズ）。比で決めた高さは確定
        BoxSizing.Block bs = BoxSizing.blockSize(node, space, g, w, true, s);
        boolean heightAuto = bs.auto();
        boolean collapseTop = !root && g.pT == 0 && g.bT == 0;
        boolean collapseBottom = !root && g.pB == 0 && g.bB == 0 && heightAuto;
        // 文書の根の子（html）の % の高さの基準は初期包含ブロック（ビューポート）の高さ（CSS 2 §10.5）
        float childPct = docRoot ? space.availableBlockSize : bs.contentHeight(g, spill);
        // 同じ BFC の外の float（親が渡す。独立した整形コンテキストの根は受け取らない）を内容ボックス基準へ
        Floats.Space inherited = root || text || space.exclusions.isEmpty() ? Floats.Space.EMPTY
                : space.exclusions.translate(-(ml + g.bL + g.pL), -(g.bT + g.pT + spill));
        Floats.Space floatsOut = Floats.Space.EMPTY;

        BoxChildren kids = node.flow;
        LineFragment[] lines = null;
        ChunkedFlow flow = null;
        Assembled a;
        List<OutOfFlow.Pending> pend = new ArrayList<>();
        float insetL = g.bL + g.pL, insetT = g.bT + g.pT + spill;
        // 流れの外の子はインラインの内容の項目（行の中の静的位置。M8-15）: 流れの中のブロックと float が無ければ行だけの流れ
        if (legend == null && (text || (kids.hasInline() && !kids.hasInFlowBlock() && !kids.hasFloat() && !kids.hasBlockInInline()))) {
            InlineFlow.Result r = InlineFlow.layout(text ? List.of(node) : kids.toList(), st, text ? null : node.firstLine(), flowW, prior, inherited, 0,
                    childPct, s);
            lines = r.lines().length > 0 ? r.lines() : null;
            a = new Assembled(r.height());
            for (OutOfFlow.Pending p : r.pending()) pend.add(p.shift(insetL, insetT));
        } else {
            ConstraintSpace base = s.space(flowW, Float.NaN, Float.NaN, Float.NaN, dir | cols);
            ConstraintSpace pct = Float.isNaN(childPct) ? base : s.space(flowW, Float.NaN, Float.NaN, childPct, dir | cols);
            // 段組の容器の前回の結果は、列に分ける前の中身（列の断片ではなく。ColumnOutput#whole）
            ChunkedFlow priorFlow = prior == null ? null : prior.columns != null && prior.columns.whole() != null ? prior.columns.whole() : prior.flow;
            float[] floatBottom = {0};
            Floats.Space[] excOut = {Floats.Space.EMPTY};
            boolean mixed = kids.hasInline() || kids.hasFloat() || kids.hasContents() || legend != null || !inherited.isEmpty();
            Floats.Breaks br = floatBreaks(mc, st, kids, space, insetT, heightAuto ? Float.NaN : bs.fixed() - g.vdec() - spill);
            FlowChunk[] chunks = mixed ? null : chunks(kids, base, pct, priorFlow, s);
            if (chunks != null && exportsFloats(chunks)) chunks = null; // 子孫の float が後ろの兄弟に掛かる: 混在の流れで並べ直す
            Floats.Space in = inherited;
            boolean mixedFlow = chunks == null;
            if (mixedFlow) chunks = new FlowChunk[]{mixed(st, kids, legend, base, pct, priorFlow, floatBottom, in, 0, excOut, br, s)};
            a = assemble(chunks, collapseTop, collapseBottom);
            if (mixedFlow && a.chunkY.length == 1 && a.chunkY[0] != 0 && (!inherited.isEmpty() || chunks[0].leadCount > 0 || br != null)) {
                // 流れの原点（最初の子の相殺しない余白の下）を 0 と見積もって外れた: 受け取った float と、流れの前に置いた float の
                // 除外領域を正しい原点の座標で並べ直す（float 自身の位置は ChunkedFlow.y が内容ボックスの上端から解く）
                in = inherited.translate(0, -a.chunkY[0]);
                chunks = new FlowChunk[]{mixed(st, kids, legend, base, pct, priorFlow, floatBottom, in, a.chunkY[0], excOut, br, s)};
                a = assemble(chunks, collapseTop, collapseBottom);
            }
            // 独立した整形コンテキストを作らない箱は、自分の部分木が置いた float を親へ返す（後ろの兄弟が避ける。border-box 基準）
            if (!root && chunks.length == 1) floatsOut = excOut[0].suffix(in.size()).translate(insetL, insetT + a.chunkY[0]);
            // 独立した整形コンテキストの根は中の float を含んで高さを決める
            if (root && chunks.length == 1) a.contentH = Math.max(a.contentH, LayoutUnit.snap(a.chunkY[0] + floatBottom[0]));
            flow = chunks.length > 0 ? new ChunkedFlow(chunks, a.chunkY, a.firstStarted, collapseTop, a.carriedY) : null;
            // 流れの箱が始まる前の静的位置は内容ボックスの上端が基準（最初の流れの箱の相殺した余白の分は下がらない。ChunkedFlow#y の先頭の子と同じ）
            for (int k = 0, first = 0; k < chunks.length; first += chunks[k++].frags.length) {
                OutOfFlow.Pending[] cp = chunks[k].pending;
                if (cp == null) continue;
                int lead = k < a.firstStarted ? cp.length : k == a.firstStarted ? chunks[k].leadPending : 0;
                for (int i = 0; i < cp.length; i++) pend.add(flowStatic(cp[i], st, flowW, s).inFlow(insetL, insetT + (i < lead ? 0 : a.chunkY[k]), first));
            }
        }
        ColumnOutput rules = null;
        PlacedFragment[] split = null; // 列をまたぐ流れの外の子孫を器の並びで分けた断片（段組の容器が置く。M8-7 ⑥）
        if (mc != null) {
            // 外側の段組の列から断片化の器を受けた段組の容器（入れ子の段組。M8-7 ①）は、列の並びを器の高さで区切る
            Multicol.Result r = Multicol.fragment(node, mc, lines, flow, a.contentH, heightAuto ? Float.NaN : Math.max(0, bs.fixed() - g.vdec() - spill),
                    cw, childPct, dir, insetL, insetT, space.fragmentainer(), space.inColumns(), prior, s);
            rules = ColumnOutput.of(r.rules(), r.breaks(), flow, lines, r.shortage());
            lines = r.lines();
            flow = r.flow();
            a.contentH = r.height();
            split = r.oof();
            // 流れの外の子孫の静的位置を、それが入る列へ写す（M8-7 ②。WPT abspos-after-spanner-static-pos）
            if (r.windows() != null) for (int i = 0; i < pend.size(); i++) pend.set(i, ColumnMarks.map(r.windows(), pend.get(i), insetT));
        }
        float h = BoxSizing.finishHeight(node, space, g, bs, a.contentH + g.vdec() + spill, s);
        // 文書の根の箱はビューポート（初期包含ブロック）の大きさのスクロールコンテナ。中身はスクロールの範囲になる（M8-23）
        if (docRoot && Float.isFinite(space.availableBlockSize)) h = space.availableBlockSize;
        // 使った高さが中身の auto の高さと違う（min-height・max-height・比で挟んだ）: 最後の子の下の余白は親の下の余白と隣り合わず、外へ渡さない
        // （中身の高さにも入れない。Chrome・Firefox と同じ。WPT margin-collapse-min-height-*。M8-6 ②）
        if (collapseBottom && a.started && h != LayoutUnit.snap(a.contentH + g.vdec() + spill)) collapseBottom = false;

        float tp = Math.max(0, g.mT), tn = Math.min(0, g.mT), bp = Math.max(0, g.mB), bn = Math.min(0, g.mB);
        if (collapseTop) { tp = Math.max(tp, a.leadPos); tn = Math.min(tn, a.leadNeg); }
        if (collapseBottom && a.started) { bp = Math.max(bp, a.trailPos); bn = Math.min(bn, a.trailNeg); }
        boolean through = collapseTop && collapseBottom && !a.started && lines == null && h == 0;
        OutOfFlow.Pending[] up = null;
        PlacedFragment[] oof = null;
        if (!pend.isEmpty()) {
            // 包含ブロック: パディングの箱で流れの外の子孫を置く（文書の根は初期包含ブロックで fixed も置く。位置指定の箱は absolute だけ）
            OutOfFlow.Split sp = docRoot ? new OutOfFlow.Split(pend, null) : OutOfFlow.route(pend, st);
            if (!sp.here().isEmpty()) {
                float cbW = docRoot ? w : Math.max(0, w - g.bL - g.bR);
                float boxH = space.cellContent() && !bs.auto() ? Math.max(h, bs.fixed()) : h; // セルは表が伸ばした箱（指定・行の高さ）で置く
                float cbH = docRoot && Float.isFinite(space.availableBlockSize) ? space.availableBlockSize : Math.max(0, boxH - g.bT - g.bB);
                Anchors anchors = Anchors.of(flow, lines, insetL, insetT, st.facts.rtl);
                PriorChildren priors = PriorChildren.oof(prior, s);
                oof = OutOfFlow.layout(sp.here(), docRoot ? 0 : g.bL, docRoot ? 0 : g.bT, cbW, cbH, priors, anchors, s);
                // 置いた箱の中の fixed: 文書の根はその場で置き切り、それ以外は上へ渡す
                for (OutOfFlow.Pending[] esc = docRoot ? OutOfFlow.withEscaped(null, oof) : null; esc != null; ) {
                    PlacedFragment[] more = OutOfFlow.layout(List.of(esc), 0, 0, cbW, cbH, priors, anchors, s);
                    PlacedFragment[] all = java.util.Arrays.copyOf(oof, oof.length + more.length);
                    System.arraycopy(more, 0, all, oof.length, more.length);
                    oof = all;
                    esc = OutOfFlow.withEscaped(null, more);
                }
            }
            up = docRoot ? null : OutOfFlow.withEscaped(sp.up(), oof);
        }
        if (split != null) oof = OutOfFlow.concat(oof, split);
        if (lp != null) oof = OutsideMarker.prepend(lp.frag(), oof); // legend は置いた断片として持つ（流れの外と同じく border-box 基準）
        float own = textareaBaseline(node, space.writingMode, insetT, s);
        LayoutFragment out = new LayoutFragment(node, space, w, h, ml, tp, tn, bp, bn, insetL, insetT, through, flow, lines, up, oof,
                own, floatsOut, rules);
        // 外側の ::marker は項目を整形した後で、最初の行のベースラインに揃えて行の始めの側の外（ltr は左、rtl は右）に置く（OutsideMarker）
        PlacedFragment marker = text || node.marker() == null ? null : OutsideMarker.place(node, out, cw, prior, s);
        if (marker == null) return out;
        float lineless = OutsideMarker.linelessBaseline(out, marker);
        if (!Float.isNaN(lineless)) { // 行の無い項目: マーカーが 1 行を作り、項目の高さとベースラインになる（OutsideMarker#linelessBaseline）
            h = BoxSizing.finishHeight(node, space, g, bs, Math.max(a.contentH, marker.frag().height) + g.vdec() + spill, s);
            through &= h == 0;
            own = lineless;
            marker = OutsideMarker.avoidFloats(marker, node, inherited, insetL, cw, s);
        }
        return new LayoutFragment(node, space, w, h, ml, tp, tn, bp, bn, insetL, insetT, through, flow, lines, up,
                OutsideMarker.prepend(marker, oof), own, floatsOut, rules);
    }

    /**
     * ブロックの流れの子の間に置いた流れの外の箱 {@code p}（{@link ChunkBuilder#addOutOfFlow}。次の子の番号を持つ）の静的位置の横（CSS 2.2
     * §10.3.7 の仮の箱。M8-15）: 元がインライン水準の箱は空の行の揃え（{@code text-align}）の位置、ブロック水準の箱は内容ボックスの始めの辺。
     * 持ち主 {@code st} の {@code direction} が rtl なら点は箱の右の辺。揃えは持ち主のスタイルが決めるので、使い回したチャンクの点にも毎回掛ける
     * （チャンクは揃えを持たない）。
     */
    private static OutOfFlow.Pending flowStatic(OutOfFlow.Pending p, Style st, float flowW, LayoutSession s) {
        if (p.next() < 0) return p;
        boolean rtl = st.facts.rtl;
        float x = InlineItems.originallyInline(p.box()) ? LineAlign.of(st).offset(false, flowW, 0) : rtl ? flowW : 0;
        return x == 0 && !rtl ? p : p.at(p.x() + x, p.y(), rtl);
    }

    /**
     * textarea の最初の行の文字のベースライン（中身は行に組まず描画が描く。{@link Baselines#controlText}。M8-8 ⑤）。行に揃えるときは
     * スクロールコンテナなので使わず（下の余白の端）、flex・グリッドの揃えと描画が読む。縦書きの流れと他の箱は NaN（行と子の流れから求める）。
     */
    private static float textareaBaseline(BoxNode node, int wm, float insetT, LayoutSession s) {
        if (node.def.role() != ElementRole.TEXTAREA || com.nishiyu.enderframelib.core.css.WritingModes.isVertical(wm)) return Float.NaN;
        com.nishiyu.enderframelib.core.text.model.FontFace face = s.face(node.style);
        return Baselines.controlText(face, node.style.facts.fontStyle, insetT, InlineFlow.lineHeight(node.style, face));
    }

    /** ブロック水準の子だけの流れ: チャンクごとに前回の {@link FlowChunk} を引き、外れたチャンクだけ並べ直す。 */
    private static FlowChunk[] chunks(BoxChildren kids, ConstraintSpace base, ConstraintSpace pct, ChunkedFlow priorFlow, LayoutSession s) {
        int kc = kids.chunkCount();
        FlowChunk[] out = new FlowChunk[kc];
        int[] match = matchPrior(kids, priorFlow);
        // 前回の流れに同じ参照のチャンクが 1 つも無い（段組の容器の列に置いた流れ〔塊の元を持たない 1 つの塊〕など）: 子は文書の順に並んでいるので、
        // 1 つの読み手で全てのチャンクの子を順に引く（チャンクごとに先頭から引き直すと、先読みの幅を超えた後ろのチャンクの子が全て外れる）
        Cursor shared = priorFlow != null && none(match) ? new Cursor(priorFlow, 0, priorFlow.chunks.length - 1) : null;
        LayoutCache cache = s.cache();
        for (int k = 0; k < kc; k++) {
            BoxChunk c = kids.chunk(k);
            int p = match[k];
            FlowChunk pc = p >= 0 ? priorFlow.chunks[p] : null;
            if (pc != null && pc.reusableFor(c, pct)) {
                cache.chunkHit();
                out[k] = pc;
                continue;
            }
            cache.chunkComputed();
            Cursor cur;
            if (pc != null) {
                cur = new Cursor(priorFlow, p, p);
            } else if (shared != null) {
                cur = shared;
            } else {
                int lo = -1, hi = priorFlow != null ? priorFlow.chunks.length : 0;
                for (int j = k - 1; j >= 0; j--) if (match[j] >= 0) { lo = match[j]; break; }
                for (int j = k + 1; j < kc; j++) if (match[j] >= 0) { hi = match[j]; break; }
                cur = new Cursor(priorFlow, lo + 1, hi - 1);
            }
            ChunkBuilder b = new ChunkBuilder(c.size(), s);
            for (int i = 0, n = c.size(); i < n; i++) {
                BoxNode child = c.get(i);
                if (child.outOfFlowPositioned()) { b.addOutOfFlow(child); continue; }
                if (!child.kind.blockLevel()) continue; // 畳まれる空白・display: none
                b.add(cache.layout(child, s.childSpace(child, base, pct), cur.find(child), s), 0);
            }
            out[k] = b.build(c, pct, null);
        }
        return out;
    }

    private static boolean none(int[] match) {
        for (int m : match) if (m >= 0) return false;
        return true;
    }

    private static boolean exportsFloats(FlowChunk[] chunks) {
        for (FlowChunk c : chunks) if (c.exportsFloats) return true;
        return false;
    }

    /** 今のチャンク {@code k} と同じ参照の前回のチャンクの位置（無ければ -1）。 */
    private static int[] matchPrior(BoxChildren kids, ChunkedFlow priorFlow) {
        int kc = kids.chunkCount();
        int[] match = new int[kc];
        java.util.Arrays.fill(match, -1);
        if (priorFlow == null) return match;
        FlowChunk[] pcs = priorFlow.chunks;
        if (kc == 1 && pcs.length == 1) {
            if (pcs[0].source == kids.chunk(0)) match[0] = 0;
            return match;
        }
        Map<BoxChunk, Integer> index = new IdentityHashMap<>(pcs.length * 2);
        for (int p = 0; p < pcs.length; p++) if (pcs[p].source != null) index.put(pcs[p].source, p);
        for (int k = 0; k < kc; k++) {
            Integer p = index.get(kids.chunk(k));
            if (p != null) match[k] = p;
        }
        return match;
    }

    /**
     * インラインとブロックが混在する・float を含む子: インラインの連なりを匿名の塊にして並べ、float を左右に置く
     * （{@link Floats}。同じ BFC のインラインの行は float を避ける）。{@code inherited} は外の float（チャンク基準）、{@code lead} は
     * チャンクの原点の内容ボックスでの位置（流れの箱が始まる前に置いた float の除外領域をチャンク基準へ移す分）で、
     * {@code floatBottom[0]} に一番下の float の下端、{@code excOut[0]} に最後の除外領域（{@code inherited} が先頭）を返す。
     */
    private static FlowChunk mixed(Style st, BoxChildren kids, BoxNode skip, ConstraintSpace base, ConstraintSpace pct,
                                   ChunkedFlow priorFlow, float[] floatBottom, Floats.Space inherited, float lead,
                                   Floats.Space[] excOut, Floats.Breaks frame, LayoutSession s) {
        // 器の切れ目をチャンクの座標へ（内容ボックスの上端から lead 下が原点）
        Floats.Breaks br = frame == null ? null : new Floats.Breaks(frame.first() - lead, frame.next(), frame.start() - lead);
        s.cache().chunkComputed();
        Cursor cur = new Cursor(priorFlow, 0, priorFlow != null ? priorFlow.chunks.length - 1 : -1);
        ChunkBuilder b = new ChunkBuilder(8, s);
        List<BoxNode> run = new ArrayList<>();
        Floats.Space exc = inherited;
        int seg = 0; // run の内容のうち、インラインの中のブロックで割って置き終えた区間の数（次に組む区間）
        for (BoxNode child : kids.toList()) {
            if (child.kind == BoxKind.NONE || child == skip) continue; // skip: fieldset の描画される legend
            if (child.outOfFlowPositioned()) {
                // インラインの連なりの中・前の流れの外の箱は行の項目（行を割らず、静的位置は行の中。元がインライン水準なら連なりを始める。
                // CSS 2.2 §10.3.7 の仮の箱。M8-15）。ブロックの間の元がブロック水準の箱は流れの位置
                if (!run.isEmpty() || InlineItems.originallyInline(child)) {
                    run.add(child);
                    continue;
                }
                b.addOutOfFlow(child);
                continue;
            }
            if (!child.kind.blockLevel()) {
                run.add(child);
                if (InlineItems.descends(child)
                        && (child.flow.hasInFlowBlock() || child.flow.hasBlockInInline() || child.flow.hasFloat())) { // 原子の中は割らない
                    // インラインの中のブロック（CSS 2.1 §9.2.1.1）と float: 前の区間の行を匿名の塊にして、この流れの子として並べる
                    List<BoxNode> blocks = new ArrayList<>();
                    List<float[]> rel = new ArrayList<>();
                    InlineItems.collect(child, blocks, rel, 0, 0, base.availableWidth, pct.percentHeightBase, s);
                    for (int k = 0; k < blocks.size(); k++) {
                        BoxNode blk = blocks.get(k);
                        layoutRun(st, run, seg++, base, pct.percentHeightBase, b, exc, s);
                        b.inlineRelative(rel.get(k)); // 囲む相対位置のインラインのずれ（置く位置だけ。流れは変えない）
                        exc = Floats.is(blk) ? floatBox(blk, base, pct, cur, b, exc, lead, br, s) : inFlowBlock(blk, base, pct, cur, b, exc, s);
                        b.inlineRelative(null);
                    }
                }
                continue;
            }
            flushRun(st, run, seg, base, pct.percentHeightBase, b, exc, s);
            seg = 0;
            exc = Floats.is(child) ? floatBox(child, base, pct, cur, b, exc, lead, br, s) : inFlowBlock(child, base, pct, cur, b, exc, s);
        }
        flushRun(st, run, seg, base, pct.percentHeightBase, b, exc, s);
        floatBottom[0] = exc.bottom();
        excOut[0] = exc;
        return b.build(null, pct, null);
    }

    /**
     * 子の float を送る器の切れ目を、内容ボックスの座標で（無ければ null。M8-7 ⑨）: 断片化の器を受けた箱（段組の列をまたぐ、float を子に持つ
     * ブロック。{@link FloatPush}）は器の切れ目、高さの確定した {@code column-fill: auto} の段組の容器は列の切れ目（列の高さ {@code colH} ごと。
     * 子にスパナーがあれば列の並びが変わるので渡さない）。段組の容器が受けた器は列の並びを区切るもので、中の float には渡さない。
     */
    private static Floats.Breaks floatBreaks(Multicol.Columns mc, Style st, BoxChildren kids, ConstraintSpace space, float insetT, float colH) {
        Fragmentainer fr = space.fragmentainer();
        if (mc == null) return fr == null ? null : new Floats.Breaks(fr.first() - insetT, fr.next(), fr.atStart() ? 0 : Float.NEGATIVE_INFINITY); // 器の先頭の箱の内容ボックスの上端までは区切れない（上の辺と最初の子の間は区切りの位置でない）
        if (fr != null || !(colH > BreakRules.EPS) || st.rare.columnFill != com.nishiyu.enderframelib.core.css.model.PropertyKeywords.ColumnFill.AUTO) return null;
        for (BoxNode k : kids.toList()) if (Multicol.spanner(k)) return null;
        return new Floats.Breaks(colH, colH, 0);
    }

    /** float を 1 つ置く。更新した除外領域を返す。 */
    private static Floats.Space floatBox(BoxNode child, ConstraintSpace base, ConstraintSpace pct, Cursor cur, ChunkBuilder b,
                                        Floats.Space exc, float lead, Floats.Breaks br, LayoutSession s) {
        // 流れの箱が始まる前の float は内容ボックスの上端（チャンク基準で -lead）から積み、位置は内容ボックス基準で持つ（ChunkedFlow.y）
        boolean leading = !b.started();
        Floats.Placed p = Floats.place(child, exc, leading ? -lead : b.flowY(), base.availableWidth, pct.percentHeightBase,
                base.containerRtl(), cur.find(child), br, s);
        b.addFloat(p.frag(), p.x(), leading ? p.y() + lead : p.y());
        return p.space();
    }

    /** 流れの中のブロック水準の子を 1 つ置く（clear・float を避ける箱・float を受け取る箱）。更新した除外領域を返す。 */
    private static Floats.Space inFlowBlock(BoxNode child, ConstraintSpace base, ConstraintSpace pct, Cursor cur, ChunkBuilder b,
                                           Floats.Space exc, LayoutSession s) {
        var clear = child.style.box.clear;
        if (clear != null && clear != com.nishiyu.enderframelib.core.css.model.CssKeywords.Clear.NONE) b.clearTo(exc.clearance(clear, base.containerRtl()));
        ConstraintSpace sp = s.childSpace(child, base, pct);
        LayoutFragment prev = cur.find(child);
        if (!FloatAvoid.avoids(child)) return FloatAvoid.intrude(child, sp, exc, b, prev, s); // 外の float を渡し、子が置いた float を受け取る
        if (exc.isEmpty()) b.add(s.cache().layout(child, sp, prev, s), 0);
        else FloatAvoid.place(child, sp, exc, b, prev, s);
        return exc;
    }

    private static void flushRun(Style st, List<BoxNode> run, int seg, ConstraintSpace base, float pctH, ChunkBuilder b,
                                 Floats.Space exc, LayoutSession s) {
        layoutRun(st, run, seg, base, pctH, b, exc, s);
        run.clear();
    }

    /** インラインの連なり {@code run} の区間 {@code seg}（{@link InlineItems}）を匿名の塊にして置く。 */
    private static void layoutRun(Style st, List<BoxNode> run, int seg, ConstraintSpace base, float pctH, ChunkBuilder b,
                                  Floats.Space exc, LayoutSession s) {
        if (run.isEmpty()) return;
        boolean blank = true;
        for (BoxNode n : run) blank &= n.collapsibleWhitespace();
        if (!blank) {
            // LIMITATION: 混在の流れの匿名の塊には ::first-line を掛けない（1 行目がチャンクの中にあり、チャンクの記憶と分けられない）
            InlineFlow.Result r = InlineFlow.layout(run, st, null, base.availableWidth, null, exc, b.flowY(), pctH, seg, s);
            if (r.lines().length > 0 || !r.pending().isEmpty()) {
                b.add(new LayoutFragment(null, base, base.availableWidth, r.height(), 0, 0, 0, 0, 0, 0, 0, r.lines().length == 0,
                        null, r.lines().length > 0 ? r.lines() : null,
                        r.pending().isEmpty() ? null : r.pending().toArray(OutOfFlow.NONE), null), 0);
            }
        }
    }

    /** チャンクを縦に並べ、チャンク境界を跨いで余白を相殺した結果。 */
    private static final class Assembled {
        final float[] chunkY;
        float contentH, leadPos, leadNeg, trailPos, trailNeg;
        boolean started;
        /** 最初に流れの箱が始まったチャンク（無ければチャンクの数）。 */
        int firstStarted;
        /** チャンクを跨いだ余白と相殺した素通しの箱の位置（{@link ChunkedFlow#y}。無ければ null）。 */
        float[][] carriedY;

        Assembled(float contentH) {
            this.chunkY = null;
            this.contentH = contentH;
            this.started = contentH > 0;
        }

        Assembled(int n) {
            this.chunkY = new float[n];
        }
    }

    private static Assembled assemble(FlowChunk[] chunks, boolean collapseTop, boolean collapseBottom) {
        Assembled a = new Assembled(chunks.length);
        a.firstStarted = chunks.length;
        float y = 0, pp = 0, pn = 0;
        for (int k = 0; k < chunks.length; k++) {
            FlowChunk fc = chunks[k];
            float[] carried = carried(fc, y, a.started ? pp : a.leadPos, a.started ? pn : a.leadNeg);
            if (carried != null) {
                if (a.carriedY == null) a.carriedY = new float[chunks.length][];
                a.carriedY[k] = carried;
            }
            if (fc.through) {
                if (!a.started) { a.leadPos = Math.max(a.leadPos, fc.leadPos); a.leadNeg = Math.min(a.leadNeg, fc.leadNeg); }
                else { pp = Math.max(pp, fc.leadPos); pn = Math.min(pn, fc.leadNeg); }
                a.chunkY[k] = y;
                continue;
            }
            if (!a.started) {
                a.started = true;
                a.firstStarted = k;
                float lp = Math.max(a.leadPos, fc.leadPos), ln = Math.min(a.leadNeg, fc.leadNeg);
                if (collapseTop) { a.leadPos = lp; a.leadNeg = ln; y = 0; }
                else { y = lp + ln; a.leadPos = a.leadNeg = 0; }
            } else {
                y += Math.max(pp, fc.leadPos) + Math.min(pn, fc.leadNeg);
            }
            a.chunkY[k] = y;
            y += fc.height;
            pp = fc.trailPos;
            pn = fc.trailNeg;
        }
        if (!a.started) {
            a.contentH = collapseTop ? 0 : Math.max(0, a.leadPos + a.leadNeg);
            if (!collapseTop) a.leadPos = a.leadNeg = 0;
        } else if (collapseBottom) {
            a.contentH = y;
            a.trailPos = pp;
            a.trailNeg = pn;
        } else {
            a.contentH = y + pp + pn;
        }
        a.contentH = LayoutUnit.snap(a.contentH);
        return a;
    }

    /**
     * チャンクの最初の流れの箱より前にある素通しの箱（高さ 0 で上下の余白が隣り合う箱）の、チャンクを跨いだ余白と相殺した位置（親の内容ボックス
     * 基準。前のチャンクの終わりの余白 {@code (cp, cn)}・流れが始まる前なら親の先頭の余白と相殺する。CSS 2 §8.3.1）。チャンクの中の位置
     * （{@link ChunkBuilder}）はチャンクの頭から相殺しているので、跨いだ余白の分だけ違う箱だけを返す（違わなければ null）。以前はチャンクの上端
     * （前のチャンクの border-box の下端）にチャンクの中の位置を足すだけで、末尾に足した空の箱が前の兄弟の下の余白を相殺せずに上がった。
     *
     * @param base 前のチャンクの border-box の下端（流れが始まる前は 0）
     */
    private static float[] carried(FlowChunk fc, float base, float cp, float cn) {
        int pre = fc.through ? fc.frags.length : fc.leadCount;
        if (pre == 0 || (base == 0 && cp == 0 && cn == 0)) return null;
        float[] out = null;
        float lp = cp, ln = cn, llp = 0, lln = 0;
        for (int i = 0; i < pre; i++) {
            LayoutFragment f = fc.frags[i];
            if (!f.collapseThrough) continue; // float は流れの余白に効かない
            float delta = base + Math.max(lp, f.topPos) + Math.min(ln, f.topNeg) - (Math.max(llp, f.topPos) + Math.min(lln, f.topNeg));
            float sp = Math.max(f.topPos, f.bottomPos), sn = Math.min(f.topNeg, f.bottomNeg);
            lp = Math.max(lp, sp);
            ln = Math.min(ln, sn);
            llp = Math.max(llp, sp);
            lln = Math.min(lln, sn);
            if (delta == 0) continue;
            if (out == null) {
                out = new float[pre];
                java.util.Arrays.fill(out, Float.NaN);
            }
            out[i] = LayoutUnit.snap(fc.y[i] + delta);
        }
        return out;
    }

    /**
     * 前回の流れの {@code [from, to]} 番目のチャンクの断片を、DOM の順に先頭から照合する（並びは概ね保たれるので、
     * 位置を覚えて少しずつ進める。足された節は見つからず位置は進まない）。表を作らない。
     */
    static final class Cursor {
        private static final int LOOKAHEAD = 8;
        private final ChunkedFlow flow;
        private final int to;
        private int chunk, idx;

        Cursor(ChunkedFlow flow, int from, int to) {
            this.flow = flow;
            this.to = flow == null ? -1 : Math.min(to, flow.chunks.length - 1);
            this.chunk = Math.max(0, from);
        }

        LayoutFragment find(BoxNode child) {
            if (flow == null) return null;
            int c = chunk, i = idx;
            for (int step = 0; step < LOOKAHEAD && c <= to; step++) {
                LayoutFragment[] fs = flow.chunks[c].frags;
                if (i >= fs.length) { c++; i = 0; step--; continue; }
                LayoutFragment f = fs[i];
                if (PriorChildren.same(f, child)) {
                    chunk = c;
                    idx = i + 1;
                    return f;
                }
                i++;
            }
            return null;
        }
    }

    @Override
    public MinMaxSizes computeMinMaxSizes(BoxNode node, MinMaxContext ctx, LayoutSession s) {
        Style st = node.style;
        BoxGeometry g = new BoxGeometry(st, Float.NaN, s);
        MinMaxContext kidCtx = ctx.forChildren(node, g, s);
        float min = 0, max = 0;
        BoxChildren kids = node.flow;
        if (node.kind == BoxKind.TEXT || !kids.hasBlock()) {
            MinMaxSizes m = InlineFlow.minMax(node.kind == BoxKind.TEXT ? List.of(node) : kids.toList(), st, kidCtx, s);
            min = m.min;
            max = m.max;
        } else {
            List<BoxNode> run = new ArrayList<>();
            for (BoxNode child : kids.toList()) {
                if (child.kind == BoxKind.NONE || child.outOfFlowPositioned()) continue;
                if (!child.kind.blockLevel()) { run.add(child); continue; }
                if (!run.isEmpty()) {
                    MinMaxSizes m = InlineFlow.minMax(run, st, kidCtx, s);
                    min = Math.max(min, m.min);
                    max = Math.max(max, m.max);
                    run.clear();
                }
                MinMaxSizes m = BoxSizing.outerContribution(child, kidCtx, s);
                min = Math.max(min, m.min);
                max = Math.max(max, m.max);
            }
            if (!run.isEmpty()) {
                MinMaxSizes m = InlineFlow.minMax(run, st, kidCtx, s);
                min = Math.max(min, m.min);
                max = Math.max(max, m.max);
            }
        }
        if (node.kind != BoxKind.TEXT && Multicol.is(st)) { // 段組の容器: max-content は列の数だけ並べた幅
            MinMaxSizes m = Multicol.minMax(st, min, max, s);
            min = m.min;
            max = m.max;
        }
        return new MinMaxSizes(LayoutUnit.snap(min + g.hdec()), LayoutUnit.snap(max + g.hdec()));
    }
}
