package io.github.bulixengine.core.l3_layout.block_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChildren;
import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l2_document.css.keyword_types.CssKeywords.Clear;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;
import io.github.bulixengine.core.l3_layout.layout_fragment.Baselines;
import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.flow_placement.Floats;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowEntry;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowEntry.Behind;

import io.github.bulixengine.core.l3_layout.layout_fragment.FlowExit;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.flow_placement.PriorFlow;
import io.github.bulixengine.core.l3_layout.inline_layout.InlineFlow;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineItems;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineSpans;
import io.github.bulixengine.core.l3_layout.inline_layout.LineFloats;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatBreaks;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import java.util.ArrayList;
import java.util.List;

/**
 * ブロックの流れの子を塊ごとに組んで縦に積む（1 回の整形の間だけの作業域。BX-369）。塊は前の塊から {@link FlowEntry} だけを受け取り、
 * {@link FlowExit} だけを返すので、箱・制約・入る状態が前回と同じ塊は {@link FlowChunk} をそのまま使う。
 *
 * <p>子の並びの種類で道を分けない: ブロックだけの並びも、文字・float・{@code display: contents} の混ざる並びも、同じ組み方と同じ鍵で組む
 * （以前は 1 つでも混ざれば全ての子を鍵の無い 1 つの塊にして、1 件の編集のたびに全部を並べ直した）。どこで箱の塊が切れても同じ配置になる
 * （{@code ChunkDivisionTest}）。インラインの連なりは匿名の塊にして並べ、float を左右に置く（{@link Floats}。同じ BFC のインラインの行は float を
 * 避ける。文字の後ろとインライン要素の中の float は連なりの項目で、行を組む側が行の中に置く。{@link LineFloats}）。</p>
 */
final class FlowChunks {
    /** 連なりを持たない流れの、空の並び（書くときに作る。ブロックだけの流れは作らない）。 */
    private static final List<BoxNode> NONE = List.of();

    /** 積んだ結果。 */
    final FlowStack out;

    private final BoxNode node;
    private final ConstraintSpace base, pct;
    private final PriorFlow prior;
    private final LayoutSession s;
    private final FlowSpans spans;
    private final BoxNode skip;
    private final boolean collapseTop, central;
    private final float insetT;
    private final FloatBreaks frame;
    /** 塊に入る float を比べる作業域（比べる float があれば作る）。 */
    private FloatSpace.Packed entering;

    // 塊に入るときの状態
    /** {@code first} はまだ行もブロックも置いていないか（字下げと {@code ::first-line} は容器の最初の行だけ。CSS Text 3 §8.1）。 */
    private boolean begun, cleared, first = true;
    private float y, pos, neg;
    private FloatSpace placed;
    private LayoutFragment marker;
    private Behind behind;

    // 今の塊を組む作業域
    private ChunkBuilder b;
    private FloatSpace exc, before;
    private FloatBreaks br;
    private List<BoxNode> run = NONE;
    /** 連なりのインラインの中のブロックと、囲む相対位置のインラインのずれ（{@link InlineItems#collect}）。 */
    private List<BoxNode> blocks = NONE;
    private List<float[]> rel;
    /** 連なりが行になるか（空白と流れの外の箱でない中身があるか、行の中身の後ろの続き）・後ろの float も連なりに入るか。 */
    private boolean inline, items;
    /** 連なりの最後の中身がブロックで終わるインラインか（{@link InlineItems#endsWithBlock}。流れの外の箱が続かなければ、次の中身の前で閉じる）。 */
    private boolean ended;
    /** この塊が流れの中のブロックも行も置いていないか・連なりを組んだか・float を置いたか。 */
    private boolean blank, lines, floated;
    /** 今の塊は、前回と同じ箱の並びを組み直しているか（{@code TextRun.Sink#keep}）。 */
    private boolean again;
    /** この塊の最後の中身（まだ無ければ null）と、塊の前の中身を見たか（{@link FlowEntry#BEHIND}）。 */
    private Behind seen;
    private boolean asked;
    /** 今の連なりの最初の行の中身の前の中身。 */
    private Behind head = Behind.INLINE;

    /**
     * 箱 {@code node} の子を組む。{@code skip} は流れに入らない子（fieldset の描画される legend）、{@code marker} は外側のマーカーの断片（どちらも
     * 無ければ null）、{@code inherited} は外の float、{@code frame} は float を送る器の切れ目（どちらも内容ボックス基準）、{@code insetT} は内容ボックスの
     * 上端（border-box から）、{@code columns} は段組の容器か。
     */
    FlowChunks(BoxNode node, BoxNode skip, LayoutFragment marker, ConstraintSpace base, ConstraintSpace pct, ChunkedFlow priorFlow,
               FloatSpace inherited, FloatBreaks frame, boolean collapseTop, boolean collapseBottom, float insetT, boolean columns, LayoutSession s) {
        this.node = node;
        this.skip = skip;
        this.base = base;
        this.pct = pct;
        this.prior = new PriorFlow(priorFlow);
        this.s = s;
        this.collapseTop = collapseTop;
        this.central = marker != null && Baselines.central(node.style, s.writingMode());
        this.marker = marker != null && Float.isNaN(marker.firstBaseline) ? null : marker;
        this.frame = frame;
        this.insetT = insetT;
        this.behind = columns ? Behind.BLOCK : Behind.START; // 段組の容器の直下の行は、いつも匿名の箱に包まれる
        this.placed = inherited;
        this.spans = new FlowSpans(node, skip, behind, base.availableWidth, s);
        int n = spans.count();
        FlowChunk[] chunks = new FlowChunk[n];
        float[] chunkY = new float[n];
        float leadPos = 0, leadNeg = 0, trailPos = 0, trailNeg = 0, contentH;
        FlowChunk last = null;
        for (int k = 0; k < n; k++) {
            FlowChunk c = chunk(k, last);
            FlowExit left = (FlowExit) c.facts;
            chunks[k] = c;
            chunkY[k] = y;
            if (!begun && left.started() && collapseTop) {
                leadPos = left.leadPos();
                leadNeg = left.leadNeg();
            }
            begun = left.started();
            cleared = left.cleared();
            pos = left.pos();
            neg = left.neg();
            first &= left.blank();
            if (left.behind() != null) behind = left.behind();
            else if (behind == Behind.START && !left.floats().isEmpty()) behind = Behind.FLOAT;
            if (!left.unmarked()) this.marker = null;
            placed = placed.then(left.floats(), 0, y);
            y += c.height;
            last = c;
        }
        if (cleared) collapseBottom = false; // 続く余白は中に残る
        if (!begun) {
            contentH = collapseTop || collapseBottom ? 0 : Math.max(0, pos + neg);
            if (collapseTop) {
                leadPos = pos;
                leadNeg = neg;
            } else if (collapseBottom) { // 高さの無い子だけの、上に枠線か余白のある箱: 子の余白は下の余白と相殺して外へ出る
                trailPos = pos;
                trailNeg = neg;
            }
        } else if (collapseBottom) {
            contentH = y;
            trailPos = pos;
            trailNeg = neg;
        } else {
            contentH = y + pos + neg;
        }
        contentH = Math.max(0, LayoutUnit.snap(contentH)); // 負の余白で上へ抜けても、内容の高さは負にならない
        out = new FlowStack(chunks, chunkY, contentH, begun, leadPos, leadNeg, trailPos, trailNeg, placed.since(inherited));
    }

    /** 範囲 {@code k} の塊: 前回の塊の鍵が同じならそれ、違えば組む。 */
    private FlowChunk chunk(int k, FlowChunk previous) {
        FlowChunk pc = prior.at(spans.head(k));
        if (pc != null && pc.reusableFor(spans.source(k), pct) && pc.input instanceof FlowEntry e && enters(e, k)) {
            s.cache().chunkHit();
            prior.next();
            return pc;
        }
        s.cache().chunkComputed();
        again = pc != null && pc.source != null && pc.source == spans.source(k);
        before = placed.shift(0, -y);
        b = new ChunkBuilder(spans.size(k), begun, cleared, collapseTop, pos, neg, marker, central, y + insetT, s);
        exc = before;
        br = frame == null ? null : frame.below(y);
        blank = true;
        lines = floated = asked = false;
        seen = null;
        for (int p = spans.first(k), end = spans.end(k); p < end; p++) {
            for (int i = spans.from(p); i < spans.to(p); i++) child(spans.chunk(p).get(i));
        }
        flush();
        FlowEntry in = pc != null && pc.input instanceof FlowEntry e && entered(e, k) ? e // 前回か前の塊と同じ値なら、その物を共有する
                : previous != null && previous.input instanceof FlowEntry e && entered(e, k) ? e
                : new FlowEntry(state() & FlowEntry.read(lines, marker != null, asked), pos, neg, b.reach(), placed.from(-y, b.reach()), lines ? node.style : null,
                lines && first ? node.firstLine() : null,
                b.limit() == Float.NEGATIVE_INFINITY ? null : FlowEntry.Passed.of(b.limit(), placed, insetT, y + insetT), marker,
                !floated ? null : br == null ? FloatBreaks.NONE : br, spans.span(k));
        return b.build(spans.source(k), pct, in, b.exit(blank, seen, exc.since(before), pc, previous));
    }

    /** 組み終えた範囲 {@code k} の {@link FlowEntry} が {@code e} と同じ値か: 入る状態が同じで、塊がその中から読んだものも同じ。 */
    private boolean entered(FlowEntry e, int k) {
        return Float.compare(e.reach(), b.reach()) == 0 && (e.container() != null) == lines && e.asked() == asked && (e.breaks() != null) == floated
                && Float.compare(e.passed() == null ? Float.NEGATIVE_INFINITY : e.passed().limit(), b.limit()) == 0 && enters(e, k);
    }

    /** 今の状態の印（{@link FlowEntry#state} の、読まない分を落とす前）。 */
    private int state() {
        return (begun ? FlowEntry.STARTED : collapseTop ? FlowEntry.COLLAPSE_TOP : 0) | (cleared ? FlowEntry.CLEARED : 0) | (first ? FlowEntry.FIRST : 0)
                | (central ? FlowEntry.CENTRAL : 0) | behind.bits();
    }

    /** 範囲 {@code k} の塊に入る今の状態が {@code e} と同じか（{@link FlowEntry} を作らずに比べる）。 */
    private boolean enters(FlowEntry e, int k) {
        return ((e.state() ^ state()) & FlowEntry.read(e.container() != null, marker != null, e.asked())) == 0 && Float.compare(e.pos(), pos) == 0
                && Float.compare(e.neg(), neg) == 0 && e.marker() == marker
                && (e.container() == null || e.container() == node.style && (!first || e.firstLine() == node.firstLine())) && (e.passed() == null || e.passed().same(placed, insetT, y + insetT)) && spans.same(k, e.span())
                && (e.breaks() == null || e.breaks().equals(frame == null ? FloatBreaks.NONE : frame.below(y)))
                && (placed.isEmpty() ? e.floats().isEmpty() : placed.sameFrom(-y, e.reach(), e.floats(), entering == null ? entering = new FloatSpace.Packed() : entering));
    }

    /** 今の所の前の中身。 */
    private Behind at() {
        return seen != null ? seen : behind == Behind.START && floated ? Behind.FLOAT : behind;
    }

    private void child(BoxNode c) {
        if (c.kind == BoxKind.CONTENTS) {
            BoxChildren in = c.flow;
            for (int k = 0, n = in.chunkCount(); k < n; k++) for (int i = 0, m = in.chunk(k).size(); i < m; i++) child(in.chunk(k).get(i));
            return;
        }
        if (c.kind == BoxKind.NONE || c == skip) return;
        if (c.outOfFlowPositioned()) {
            // インラインの連なりの中・前の流れの外の箱は行の項目（行を割らず、静的位置は行の中。CSS 2.2 §10.3.7 の仮の箱。BX-344）
            follow(c);
            if (InlineItems.originallyInline(c)) {
                asked |= seen == null;
                items |= at() != Behind.BLOCK;
                inline |= at() == Behind.INLINE;
            }
            ended = false;
            return;
        }
        boolean space = c.collapsibleWhitespace();
        if (ended && !space) flush();
        if (!c.kind.blockLevel()) {
            if (space && run.isEmpty()) return; // 連なりの頭の畳まれる空白は、行にも静的位置にも効かない
            if (!space && !inline) {
                head = at();
                asked |= seen == null && !run.isEmpty(); // 前にあるのは流れの外の箱（と間の float）
            }
            follow(c);
            if (!space) {
                inline = items = true;
                seen = Behind.INLINE;
            }
            if (InlineItems.descends(c) && (c.flow.hasInFlowBlock() || c.flow.hasBlockInInline())) { // 原子の中は割らない
                if (blocks == NONE) {
                    blocks = new ArrayList<>(2);
                    rel = new ArrayList<>(2);
                }
                InlineItems.collect(c, blocks, rel, 0, 0, base.availableWidth, pct.percentHeightBase, s);
                ended = InlineItems.endsWithBlock(c, node.style, base.availableWidth, s);
            }
            return;
        }
        boolean floating = FloatSpace.isFloat(c);
        if (items && floating) { // 文字か、行に入る流れの外の箱の後ろの float は行の中に置く（BX-345 ⑱・BX-369）
            follow(c);
            return;
        }
        flush();
        if (floating) {
            directFloat(c);
            return;
        }
        blank = false;
        seen = Behind.BLOCK;
        block(c);
    }

    /** 子 {@code c} を連なりに入れる。 */
    private void follow(BoxNode c) {
        if (run == NONE) run = new ArrayList<>(4);
        run.add(c);
    }

    /**
     * 連なりを閉じて置く。インラインの中のブロック（CSS 2.1 §9.2.1.1）は、前の区間の行を匿名の塊にして、この流れの子として並べる。項目の列は連なりで 1 回だけ
     * 作る（BX-369。以前はブロックごとに連なりの頭から作り直した）。元がブロック水準の流れの外の箱だけなら行は無く、静的位置は流れの位置。
     */
    private void flush() {
        if (run.isEmpty()) return;
        if (inline) {
            lines = true;
            int before = head == Behind.BLOCK ? beforeLine() : 0, n = blocks.size();
            outOfFlow(0, before);
            InlineFlow.Content content = InlineFlow.Content.of(before == 0 ? run : run.subList(before, run.size()), node.style);
            for (int k = 0; k < n; k++) {
                lines(content, k, false);
                b.inlineRelative(true, rel.get(k)); // 囲む相対位置のインラインのずれ（置く位置だけ。流れは変えない）
                block(blocks.get(k));
                b.inlineRelative(false, null);
            }
            lines(content, n, false);
            if (n > 0) {
                blocks.clear();
                rel.clear();
            }
            blank = false;
        } else { // 行ができない: 流れの外の箱は float を避けない
            int from = 0, n = run.size();
            for (int i = 0; i < n; i++) {
                BoxNode c = run.get(i);
                if (c.outOfFlowPositioned() || !FloatSpace.isFloat(c)) continue;
                outOfFlow(from, i);
                directFloat(c);
                from = i + 1;
            }
            outOfFlow(from, n);
        }
        run.clear();
        inline = items = ended = false;
        head = Behind.INLINE;
    }

    /**
     * 行を作らない流れの外の箱（連なりの {@code [from, to)}）: 元がブロック水準の箱の静的位置は流れの位置、インライン水準の箱は高さ 0 の行の中（最初の行でなくても字下げが掛かる。
     * Chrome と同じ）。
     */
    private void outOfFlow(int from, int to) {
        for (int i = from; i < to; i++) {
            BoxNode c = run.get(i);
            if (!c.outOfFlowPositioned()) continue;
            if (!InlineItems.originallyInline(c)) {
                b.addOutOfFlow(c, base);
                continue;
            }
            lines = true;
            lines(InlineFlow.Content.of(List.of(c), node.style), 0, true);
        }
    }

    /**
     * ブロックの後ろの、行のできる連なりの頭で、行の前に置く箱の数: 行の中身より前の流れの外の箱の、最後の 1 つを除いた全て（{@link Behind}。行が float の下へ
     * 下がっても、段組の切れ目で次の列へ移っても、前に残る。Chrome と同じ）。
     */
    private int beforeLine() {
        int before = 0;
        for (int i = 0, n = run.size(), last = -1; i < n; i++) {
            BoxNode c = run.get(i);
            if (c.collapsibleWhitespace()) continue;
            if (!c.outOfFlowPositioned()) break;
            if (last >= 0) before = last + 1;
            last = i;
        }
        return before;
    }

    /** 行の外の float を今の流れの位置に置く。 */
    private void directFloat(BoxNode c) {
        floatBox(Floats.size(c, base.availableWidth, pct.percentHeightBase, prior.find(c), s), null);
    }

    /** 流れの中のブロック水準の子を 1 つ置く（clear・float を避ける箱・float を受け取る箱）。 */
    private void block(BoxNode child) {
        Clear clear = child.style.box.clear;
        if (clear != null && clear != Clear.NONE) b.clearTo(exc.clearance(clear, base.containerRtl()), exc.since(before).clearance(clear, base.containerRtl()));
        ConstraintSpace sp = s.childSpace(child, base, pct);
        LayoutFragment prev = prior.find(child);
        if (!FloatAvoid.avoids(child)) exc = FloatAvoid.intrude(child, sp, exc, b, prev, s); // 外の float を渡し、子が置いた float を受け取る
        else if (exc.isEmpty()) b.add(s.cache().layout(child, sp, prev, s), 0);
        else FloatAvoid.place(child, sp, exc, b, prev, s);
    }

    /**
     * 整形した float を 1 つ、今の流れの位置に置く（{@code in} は囲むいちばん内側のインラインの箱か null）。
     */
    private void floatBox(Floats.Sized z, InlineSpans.Open in) {
        floated = true;
        float from = Math.max(b.flowY(), exc.lastTop());
        b.reads(from);
        Floats.Placed p = Floats.place(z, exc, from, base.availableWidth, base.containerRtl(), br, s);
        b.addFloat(p.frag(), p.x(), p.y(), in);
        exc = p.space();
    }

    /** インラインの連なりの区間 {@code k}（{@link InlineItems}）を匿名の塊にして置き、行の中の float をその後ろに並べる（{@code indent} は最初の行でなくても字下げするか）。 */
    private void lines(InlineFlow.Content content, int k, boolean indent) {
        float at = b.flowY();
        b.reads(at);
        // ::first-line は箱の最初の行だけ（前に流れの中のブロックが無い連なり。ChunkedFlow#firstLines）
        // LIMITATION: 最初の行が子のブロックの中にあるときは掛けない（CSS Pseudo 4 §2.2.2。子の断片の記憶の鍵に外のスタイルが要る）
        boolean top = first && blank;
        InlineFlow.Result r = InlineFlow.layout(content, node.style, top && k == 0 ? node.firstLine() : null, base.availableWidth, null, again,
                new Floats.Around(exc, at, prior, br, k == 0 && head == Behind.FLOAT), pct.percentHeightBase, k, top || indent, marker, s);
        PendingOof[] out = r.pending().isEmpty() ? null : r.pending().toArray(PendingOof.NONE);
        if (r.lines().length > 0) b.add(s.fragment(null, base, base.availableWidth, r.height()).lines(r.lines()).pending(out).build(), 0);
        else if (out != null) b.addOutOfFlow(out); // 流れの外の箱だけの連なりは行を作らない
        if (b.started()) {
            floated |= !r.floats().isEmpty();
            for (LineFloats.Put p : r.floats()) b.addFloat(p.sized().frag(), p.x(), p.y(), p.in());
            exc = r.space();
            return;
        }
        // 行の無い連なりで、流れの箱がまだ始まっていない: 直下の float と同じ原点（親と相殺する余白の前）に置く
        for (LineFloats.Put p : r.floats()) floatBox(p.sized(), p.in());
    }
}
