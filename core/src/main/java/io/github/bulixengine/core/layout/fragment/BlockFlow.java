package io.github.bulixengine.core.layout.fragment;

import io.github.bulixengine.core.box.BoxChildren;
import io.github.bulixengine.core.box.BoxChunk;
import io.github.bulixengine.core.box.BoxKind;
import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.box.BoxRole;
import io.github.bulixengine.core.css.CssLength;
import io.github.bulixengine.core.css.Style;
import io.github.bulixengine.core.kernel.LayoutUnit;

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
        ContainerBox cb = ContainerBox.of(node, space, prior, s); // 幅・ブロックの大きさ・legend（flex・grid と共有）
        BoxGeometry g = cb.g;
        boolean text = node.kind == BoxKind.TEXT;
        float ml = cb.marginLeft, cw = cb.cw();
        // 段組の容器は中身を列の幅で組み、後で列に分ける（Multicol。M3c）
        Multicol.Columns mc = text || !Multicol.is(st) ? null : Multicol.columns(st, cw, s);
        float flowW = mc != null ? mc.width() : cw;
        int dir = st.facts.rtl ? ConstraintSpace.CONTAINER_RTL : 0;
        // fieldset の描画される legend は流れに入らず上の枠線にまたがり、中身ははみ出した分だけ下がる（FieldsetLegend）
        BoxNode legend = cb.legend();
        float spill = cb.spill();
        // 文書の根とルート要素（html）は独立した整形コンテキスト: 子と余白を相殺しない
        boolean docRoot = node.role == BoxRole.DOCUMENT;
        // 段組の中のスパナーも独立した整形コンテキスト（CSS Multicol 1 §6.1。子の余白は外へ出ない。WPT multicol-span-all-margin-nested-firstchild-001）
        boolean root = space.formattingRoot() || docRoot || node.role == BoxRole.ROOT || BoxGeometry.establishesBfc(st)
                || (space.inColumns() && Multicol.spanner(node));
        // 子が段組の容器と同じ整形コンテキストにいるか（子孫の column-span: all がスパナーになる。ConstraintSpace#IN_COLUMNS。M8-7 ④）
        int cols = !text && (mc != null ||(space.inColumns() && !root && !st.facts.containsFixed)) ? ConstraintSpace.IN_COLUMNS : 0;
        // aspect-ratio: 高さが auto なら幅から決めた高さ（中身がそれより高ければ伸びる。自動の最小サイズ）。比で決めた高さは確定
        BoxSizing.Block bs = cb.bs;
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
        StackedChunks a;
        float insetL = cb.insetLeft(), insetT = cb.insetTop();
        // 外側の ::marker は中身より先に組む（最初の行がマーカーの箱も収める）。置くのは項目を整形した後（OutsideMarker）
        LayoutFragment outside = text ? null : OutsideMarker.layout(node, cw, prior, s);
        // 流れの外の子はインラインの内容の項目（行の中の静的位置。M8-15）: 流れの中のブロックと float が無ければ行だけの流れ
        if (legend == null && (text || (kids.hasInline() && !kids.hasInFlowBlock() && !kids.hasFloat() && !kids.hasBlockInInline()))) {
            InlineFlow.Result r = InlineFlow.layout(text ? List.of(node) : kids.toList(), st, text ? null : node.firstLine(), flowW, prior,
                    inherited.isEmpty() ? Floats.Around.NONE : new Floats.Around(inherited, 0, null, null), childPct, 0, true, outside, s);
            lines = r.lines().length > 0 ? r.lines() : null;
            a = new StackedChunks(r.height());
            for (OutOfFlow.Pending p : r.pending()) cb.add(p.shift(insetL, insetT));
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
            if (mixedFlow) chunks = new FlowChunk[]{mixed(node, legend, outside, base, pct, priorFlow, floatBottom, in, 0, excOut, br, s)};
            a = StackedChunks.of(chunks, collapseTop, collapseBottom);
            if (mixedFlow && a.chunkY.length == 1 && a.chunkY[0] != 0 && (!inherited.isEmpty() || chunks[0].leadCount > 0 || br != null)) {
                // 流れの原点（最初の子の相殺しない余白の下）を 0 と見積もって外れた: 受け取った float と、流れの前に置いた float の
                // 除外領域を正しい原点の座標で並べ直す（float 自身の位置は ChunkedFlow.y が内容ボックスの上端から解く）
                in = inherited.translate(0, -a.chunkY[0]);
                chunks = new FlowChunk[]{mixed(node, legend, outside, base, pct, priorFlow, floatBottom, in, a.chunkY[0], excOut, br, s)};
                a = StackedChunks.of(chunks, collapseTop, collapseBottom);
            }
            if (outside != null) a.push(OutsideMarker.push(outside, chunks, Baselines.central(st, s.writingMode())));
            // 独立した整形コンテキストを作らない箱は、自分の部分木が置いた float を親へ返す（後ろの兄弟が避ける。border-box 基準）
            if (!root && chunks.length == 1) floatsOut = excOut[0].suffix(in.size()).translate(insetL, insetT + a.chunkY[0]);
            // 独立した整形コンテキストの根は中の float を含んで高さを決める
            if (root && chunks.length == 1) a.contentH = Math.max(a.contentH, LayoutUnit.snap(a.chunkY[0] + floatBottom[0]));
            flow = chunks.length > 0 ? new ChunkedFlow(chunks, a.chunkY, a.firstStarted, collapseTop, a.carriedY) : null;
            // チャンクの流れの箱が始まる前の静的位置は StackedChunks が解いたもの、後ろの静的位置はチャンクの上端から
            for (int k = 0, first = 0; k < chunks.length; first += chunks[k++].frags.length) {
                OutOfFlow.Pending[] cp = chunks[k].pending;
                if (cp == null) continue;
                int lead = StackedChunks.leading(chunks[k]);
                for (int i = 0; i < cp.length; i++) {
                    float dy = i < lead ? a.leadShift(k, i) : a.chunkY[k];
                    cb.add(flowStatic(cp[i], st, flowW, s).inFlow(insetL, insetT + dy, first));
                }
            }
        }
        ColumnOutput rules = null;
        PlacedFragment[] split = null; // 列をまたぐ流れの外の子孫を器の並びで分けた断片（段組の容器が置く。M8-7 ⑥）
        if (mc != null) {
            // 外側の段組の列から断片化の器を受けた段組の容器（入れ子の段組。M8-7 ①）は、列の並びを器の高さで区切る
            Multicol.Result r = Multicol.fragment(node, mc, lines, flow, a.contentH, cb.ch(),
                    cw, childPct, dir, insetL, insetT, space.fragmentainer(), space.inColumns(), prior, s);
            rules = ColumnOutput.of(r.rules(), r.breaks(), flow, lines, r.shortage());
            lines = r.lines();
            flow = r.flow();
            a.contentH = r.height();
            split = r.oof();
            // 流れの外の子孫の静的位置を、それが入る列へ写す（M8-7 ②。WPT abspos-after-spanner-static-pos）
            if (r.windows() != null) cb.mapPending(p -> ColumnMarks.map(r.windows(), p, insetT));
        }
        float h = cb.height(a.contentH);
        // 文書の根の箱はビューポート（初期包含ブロック）の大きさのスクロールコンテナ。中身はスクロールの範囲になる（M8-23）
        if (docRoot && Float.isFinite(space.availableBlockSize)) h = space.availableBlockSize;
        // 使った高さが中身の auto の高さと違う（min-height・max-height・比で挟んだ）: 最後の子の下の余白は親の下の余白と隣り合わず、外へ渡さない
        // （中身の高さにも入れない。Chrome・Firefox と同じ。WPT margin-collapse-min-height-*。M8-6 ②）
        if (collapseBottom && a.started() && h != LayoutUnit.snap(a.contentH + g.vdec() + spill)) collapseBottom = false;

        float tp = Math.max(0, g.mT), tn = Math.min(0, g.mT), bp = Math.max(0, g.mB), bn = Math.min(0, g.mB);
        if (collapseTop) { tp = Math.max(tp, a.leadPos); tn = Math.min(tn, a.leadNeg); }
        if (collapseBottom && a.started()) { bp = Math.max(bp, a.trailPos); bn = Math.min(bn, a.trailNeg); }
        boolean through = collapseTop && collapseBottom && !a.started() && lines == null && h == 0;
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
     * （{@link Floats}。同じ BFC のインラインの行は float を避ける。文字の後ろとインライン要素の中の float は連なりの項目で、行を組む側が
     * 行の中に置く。{@link LineFloats}）。{@code inherited} は外の float（チャンク基準）、{@code lead} は
     * チャンクの原点の内容ボックスでの位置（流れの箱が始まる前に置いた float の除外領域をチャンク基準へ移す分）で、
     * {@code floatBottom[0]} に一番下の float の下端、{@code excOut[0]} に最後の除外領域（{@code inherited} が先頭）を返す。
     */
    private static FlowChunk mixed(BoxNode node, BoxNode skip, LayoutFragment marker, ConstraintSpace base, ConstraintSpace pct,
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
        boolean inline = false; // run に空白と流れの外の箱でない中身があるか
        boolean first = true; // まだ行もブロックも置いていないか（字下げは容器の最初の行だけ。CSS Text 3 §8.1）
        for (BoxNode child : node.flow.toList()) {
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
                inline |= !child.collapsibleWhitespace();
                if (InlineItems.descends(child) && (child.flow.hasInFlowBlock() || child.flow.hasBlockInInline())) { // 原子の中は割らない
                    // インラインの中のブロック（CSS 2.1 §9.2.1.1）: 前の区間の行を匿名の塊にして、この流れの子として並べる
                    List<BoxNode> blocks = new ArrayList<>();
                    List<float[]> rel = new ArrayList<>();
                    InlineItems.collect(child, blocks, rel, 0, 0, base.availableWidth, pct.percentHeightBase, s);
                    for (int k = 0; k < blocks.size(); k++) {
                        BoxNode blk = blocks.get(k);
                        exc = layoutRun(node, marker, run, seg++, first, base, pct, cur, b, exc, lead, br, s);
                        b.inlineRelative(rel.get(k)); // 囲む相対位置のインラインのずれ（置く位置だけ。流れは変えない）
                        exc = inFlowBlock(blk, base, pct, cur, b, exc, s);
                        b.inlineRelative(null);
                    }
                }
                continue;
            }
            boolean floating = Floats.is(child);
            if (inline && floating) { // 文字の後ろの float は行の中に置く（M8-16 ⑱）
                run.add(child);
                continue;
            }
            exc = layoutRun(node, marker, run, seg, first, base, pct, cur, b, exc, lead, br, s);
            run.clear();
            seg = 0;
            first &= !inline && floating;
            inline = false;
            if (!floating) {
                exc = inFlowBlock(child, base, pct, cur, b, exc, s);
                continue;
            }
            exc = floatBox(Floats.size(child, base.availableWidth, pct.percentHeightBase, cur.find(child), s), null, base, b, exc, lead, br, s);
        }
        exc = layoutRun(node, marker, run, seg, first, base, pct, cur, b, exc, lead, br, s);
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
        if (fr != null || !(colH > BreakRules.EPS) || st.rare.columnFill != io.github.bulixengine.core.css.model.PropertyKeywords.ColumnFill.AUTO) return null;
        for (BoxNode k : kids.toList()) if (Multicol.spanner(k)) return null;
        return new Floats.Breaks(colH, colH, 0);
    }

    /** 整形した float を 1 つ、今の流れの位置に置く（{@code in} は囲むいちばん内側のインラインの箱か null）。更新した除外領域を返す。 */
    private static Floats.Space floatBox(Floats.Sized z, InlineSpans.Open in, ConstraintSpace base, ChunkBuilder b, Floats.Space exc, float lead,
                                        Floats.Breaks br, LayoutSession s) {
        // 流れの箱が始まる前の float は内容ボックスの上端（チャンク基準で -lead）から積み、位置は内容ボックス基準で持つ（ChunkedFlow.y）
        boolean leading = !b.started();
        Floats.Placed p = Floats.place(z, exc, leading ? -lead : b.flowY(), base.availableWidth, base.containerRtl(), br, s);
        b.addFloat(p.frag(), p.x(), leading ? p.y() + lead : p.y(), in);
        return p.space();
    }

    /** 流れの中のブロック水準の子を 1 つ置く（clear・float を避ける箱・float を受け取る箱）。更新した除外領域を返す。 */
    private static Floats.Space inFlowBlock(BoxNode child, ConstraintSpace base, ConstraintSpace pct, Cursor cur, ChunkBuilder b,
                                           Floats.Space exc, LayoutSession s) {
        var clear = child.style.box.clear;
        if (clear != null && clear != io.github.bulixengine.core.css.model.CssKeywords.Clear.NONE) b.clearTo(exc.clearance(clear, base.containerRtl()));
        ConstraintSpace sp = s.childSpace(child, base, pct);
        LayoutFragment prev = cur.find(child);
        if (!FloatAvoid.avoids(child)) return FloatAvoid.intrude(child, sp, exc, b, prev, s); // 外の float を渡し、子が置いた float を受け取る
        if (exc.isEmpty()) b.add(s.cache().layout(child, sp, prev, s), 0);
        else FloatAvoid.place(child, sp, exc, b, prev, s);
        return exc;
    }

    /**
     * インラインの連なり {@code run} の区間 {@code seg}（{@link InlineItems}）を匿名の塊にして置き、行の中の float をその後ろに並べる。更新した
     * 除外領域を返す。
     */
    private static Floats.Space layoutRun(BoxNode node, LayoutFragment marker, List<BoxNode> run, int seg, boolean first, ConstraintSpace base,
                                         ConstraintSpace pct, Cursor cur, ChunkBuilder b, Floats.Space exc, float lead, Floats.Breaks br, LayoutSession s) {
        boolean blank = true;
        for (BoxNode n : run) blank &= n.collapsibleWhitespace();
        if (blank) return exc;
        // ::first-line は箱の最初の行だけ（前に流れの中のブロックが無い連なり。ChunkedFlow#firstLines。混在の流れの塊は使い回さない）
        // LIMITATION: 最初の行が子のブロックの中にあるときは掛けない（CSS Pseudo 4 §2.2.2。子の断片の記憶の鍵に外のスタイルが要る）
        InlineFlow.Result r = InlineFlow.layout(run, node.style, first && seg == 0 ? node.firstLine() : null, base.availableWidth, null,
                new Floats.Around(exc, b.flowY(), cur, br), pct.percentHeightBase, seg, first, marker, s);
        boolean lines = r.lines().length > 0;
        if (lines || !r.pending().isEmpty()) {
            b.add(s.fragment(null, base, base.availableWidth, r.height()).collapseThrough(!lines).lines(lines ? r.lines() : null)
                    .pending(r.pending().isEmpty() ? null : r.pending().toArray(OutOfFlow.NONE)).build(), 0);
        }
        if (b.started()) {
            for (LineFloats.Put p : r.floats()) b.addFloat(p.sized().frag(), p.x(), p.y(), p.in());
            return r.space();
        }
        // 行の無い連なりで、流れの箱がまだ始まっていない: 直下の float と同じ原点（親と相殺する余白の前）に置く
        for (LineFloats.Put p : r.floats()) exc = floatBox(p.sized(), p.in(), base, b, exc, lead, br, s);
        return exc;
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
            MinMaxSizes m = InlineFlow.minMax(node.kind == BoxKind.TEXT ? List.of(node) : kids.toList(), st, true, kidCtx, s);
            min = m.min;
            max = m.max;
        } else {
            MinMaxSizes m = new FlowMinMax(st, kidCtx, s).measure(kids.toList());
            min = m.min;
            max = m.max;
        }
        if (node.kind != BoxKind.TEXT && Multicol.is(st)) { // 段組の容器: max-content は列の数だけ並べた幅
            MinMaxSizes m = Multicol.minMax(st, min, max, s);
            min = m.min;
            max = m.max;
        }
        return new MinMaxSizes(LayoutUnit.snap(min + g.hdec()), LayoutUnit.snap(max + g.hdec()));
    }
}
