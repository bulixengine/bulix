package io.github.bulixengine.core.l3_layout.block_layout;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxChunk;
import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;
import io.github.bulixengine.core.l1_base.primitives.LayoutUnit;

import io.github.bulixengine.core.l3_layout.fieldset_and_marker.OutsideMarker;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowChunk;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowEntry;
import io.github.bulixengine.core.l3_layout.layout_fragment.FlowExit;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutSession;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.OofPath;
import io.github.bulixengine.core.l3_layout.layout_fragment.fragment_parts.PendingOof;
import io.github.bulixengine.core.l3_layout.inline_layout.inline_items.InlineSpans;
import io.github.bulixengine.core.l3_layout.constraint_space.ConstraintSpace;
import io.github.bulixengine.core.l3_layout.constraint_space.FloatSpace;
import java.util.ArrayList;
import java.util.List;

/**
 * 1 つの塊の子を縦に並べ、隣り合う余白を相殺する（1 回の整形の間だけの作業域）。塊に入るときの流れの状態（{@link FlowEntry}）を受け取って続けるので、
 * 塊の中の位置は初めから決まる（BX-369。以前は塊ごとに頭から相殺し、塊の境を跨ぐ余白・素通しの箱・静的位置を積むときに解き直していた）。原点は、
 * 流れの箱が始まる前に入る塊なら親の内容ボックスの上端、始まった後なら前の塊の最後の箱の border-box の下端。
 */
final class ChunkBuilder {
    private static final float NONE = Float.NEGATIVE_INFINITY;

    private LayoutFragment[] frags;
    private float[] xs, ys;
    private int n;
    /** 親が先頭の余白を子と相殺するか（流れの箱が始まる前だけに効く）。 */
    private final boolean collapseTop;
    private boolean started;
    /** 最後の流れの箱の後に、{@code clear} で float の下端に止まった素通しの箱があるか（{@link #cleared}）。 */
    private boolean cleared;
    /** 最後の流れの箱の border-box の下端と、その下に続く相殺中の余白（正の最大・負の最小）。 */
    private float cursor, pos, neg;
    /** この塊で流れの箱が始まったときの、最初の箱の上で相殺した余白。 */
    private float leadPos, leadNeg;
    /** 次の流れの箱に掛ける clear の float の下端（無ければ -∞。{@link #clearTo}）。 */
    private float clearY = NONE;
    /** そのうち、この塊で置いた float の下端（無ければ -∞）。 */
    private float clearOwn = NONE;
    /** 親の border の上端からの塊の原点の深さと、それを読んだ箱の {@link FlowEntry.Passed#limit}（読んでいなければ -∞）。 */
    private final float depth;
    private float limit = NONE;
    /** float を見た最も上の位置（{@link FlowEntry#reach}。見ていなければ +∞）。 */
    private float reach = Float.POSITIVE_INFINITY;
    /** まだ揃える行の無い外側のマーカー（無ければ null。{@link OutsideMarker#push}）。 */
    private LayoutFragment marker;
    private final boolean central;
    private final LayoutSession s;
    private List<PendingOof> pend;
    /** 次に置く箱に足す、囲む相対位置のインライン要素のずれ（インラインの中のブロック。{@link #inlineRelative}）。 */
    private float inlineRelX, inlineRelY;
    private boolean inInline;

    /** 余白 {@code (pos, neg)} を持って入る塊。{@code marker} はまだ揃えていない外側のマーカー（{@code central} はその行のベースラインの種類）。 */
    ChunkBuilder(int cap, boolean started, boolean cleared, boolean collapseTop, float pos, float neg, LayoutFragment marker, boolean central, float depth,
                 LayoutSession s) {
        this.s = s;
        this.depth = depth;
        this.cleared = cleared;
        this.started = started;
        this.collapseTop = collapseTop;
        this.pos = pos;
        this.neg = neg;
        this.marker = marker;
        this.central = central;
        frags = new LayoutFragment[Math.max(1, cap)];
        xs = new float[frags.length];
        ys = new float[frags.length];
    }

    /** 流れの箱を次の位置に置く（{@code dx} は外の float を避けて右へ寄せる分）。 */
    void add(LayoutFragment f, float dx) {
        float y = hypothetical(f.topPos(), f.topNeg());
        // clearance（CSS 2.2 §9.5.2）: clear が無いときの上端が float の下端に届かないので、border の上端を float の下端に置く。親の上へ余白が抜ける間は、
        // 上端がちょうど float の下端でも止まる（余白は float の下端を越えて抜けられない。Chrome と同じ）
        boolean stops = clearY > y || clearY == y && !started && collapseTop;
        if (stops && !f.collapseThrough) {
            addAt(f, dx, clearY);
            return;
        }
        if (f.collapseThrough) { // 素通しの箱の上端は、前の余白と自分の上の余白を相殺した位置（CSS 2 §8.3.1）
            boolean past = stops || passes(f);
            cleared |= past || inInline && clearY == y;
            if (past) { // 自分の上の余白（子の余白を含む）は float の下端の上に入り、そこから続く余白と相殺する
                y = Math.max(y, clearY);
                if (!started) {
                    leadPos = pos;
                    leadNeg = neg;
                }
                started = true;
                cursor = y - f.topPos() - f.topNeg();
                pos = neg = 0;
            }
            clearY = NONE;
            pos = Math.max(pos, Math.max(f.topPos(), f.bottomPos()));
            neg = Math.min(neg, Math.min(f.topNeg(), f.bottomNeg()));
            if (past && inInline) { // 止まったインラインの中のブロックの余白は、行の箱の中に残る
                cursor += pos + neg;
                pos = neg = 0;
                cleared = false;
            }
            place(f, dx, y);
            return;
        }
        clearY = NONE;
        if (!started) {
            leadPos = Math.max(pos, f.topPos());
            leadNeg = Math.min(neg, f.topNeg());
        }
        body(f, dx, y);
    }

    /**
     * float の下端より下にある素通しの箱 {@code f} も、{@code clear} で止まったものとするか: 親の上端に続く余白だけを足した位置が float の下端より上なら、
     * 位置は動かなくても、前の余白と後ろの余白を分ける（前の兄弟の高さを数えない。Chrome と同じ）。
     * LIMITATION: 段組の中では、前の段にある float も数える（流れを 1 本に組んでから段に割るので、どの段の float かがまだ決まっていない。Chrome は段ごとに見る）
     */
    private boolean passes(LayoutFragment f) {
        if (clearY == NONE || inInline || !started && collapseTop) return false;
        float strut = Math.max(pos, f.topPos()) + Math.min(neg, f.topNeg());
        limit = Math.max(limit, strut + 1 + Math.max(0, -clearOwn));
        return clearY + depth > strut;
    }

    /** 流れの箱の border-box の上端を {@code y} に置く（clearance・float の下へ下げた箱。自分の上の余白は前の余白とも親の上の余白とも相殺しない）。 */
    void addAt(LayoutFragment f, float dx, float y) {
        clearY = NONE;
        if (!started) {
            leadPos = pos;
            leadNeg = neg;
        }
        body(f, dx, y);
    }

    private void body(LayoutFragment f, float dx, float y) {
        started = true;
        cleared = false;
        if (marker != null) { // 最初の行を持つ子から下を、マーカーが収まるだけ下げる
            float d = OutsideMarker.push(marker, f, central);
            if (!Float.isNaN(d)) {
                y += d;
                marker = null;
            }
        }
        cursor = y + f.height;
        pos = f.bottomPos();
        neg = f.bottomNeg();
        place(f, dx, y);
    }

    private void place(LayoutFragment f, float dx, float y) {
        grow();
        float x = f.marginLeft + dx + inlineRelX;
        float[] rel = f.relativeOffset(s); // position: relative は流れを変えず置く位置だけずらす
        if (rel != null) { x += rel[0]; y += rel[1]; }
        y += inlineRelY;
        frags[n] = f;
        xs[n] = x;
        ys[n++] = LayoutUnit.snap(y);
        if (f.pending != null) {
            if (pend == null) pend = new ArrayList<>();
            for (PendingOof p : f.pending) pend.add(p.lift(x, y, f.box));
        }
    }

    private void grow() {
        if (n < frags.length) return;
        frags = java.util.Arrays.copyOf(frags, n * 2);
        xs = java.util.Arrays.copyOf(xs, n * 2);
        ys = java.util.Arrays.copyOf(ys, n * 2);
    }

    boolean started() {
        return started;
    }

    /** 最後の流れの箱の後に、{@code clear} で float の下端に止まった素通しの箱があるか: 続く余白は親の下の余白と相殺しない（CSS 2 §8.3.1）。 */
    boolean cleared() {
        return cleared;
    }

    /** 上の余白 {@code (tp, tn)} の流れの箱を次に置いたときの border-box の上端（素通しの箱は除く。clear を含む）。 */
    float edge(float tp, float tn) {
        return Math.max(hypothetical(tp, tn), clearY);
    }

    /** clear が無いときの、上の余白 {@code (tp, tn)} の箱の border-box の上端（前の余白と相殺した位置。CSS 2.2 §9.5.2 の仮の位置）。 */
    private float hypothetical(float tp, float tn) {
        float y = started || !collapseTop ? cursor + Math.max(pos, tp) + Math.min(neg, tn) : 0;
        reads(y);
        return y;
    }

    /** 位置 {@code y} から下の float を見た（{@link FlowEntry#reach}）。 */
    void reads(float y) {
        reach = Math.min(reach, y);
    }

    float reach() {
        return reach;
    }

    /** {@code clear} を持つ素通しの箱が読んだ深さの上限（{@link FlowEntry.Passed#limit}。読んでいなければ -∞）。 */
    float limit() {
        return limit;
    }

    /** 次の流れの箱の上端が来るはずの位置（相殺前の余白は正の最大 ＋ 負の最小で足す）。 */
    float flowY() {
        return started || !collapseTop ? cursor + pos + neg : 0;
    }

    /**
     * {@code clear}: 次の流れの箱の border の上端を、clear が無いときの位置（前の余白と自分の上の余白を相殺した位置）が {@code y} に届かなければ
     * {@code y} に置く（clearance。CSS 2.2 §9.5.2。判定は箱の余白が分かってから {@link #add} が行う）。
     */
    void clearTo(float y, float own) {
        clearY = y;
        clearOwn = own;
    }

    /**
     * 次に置く箱（{@link #add}）がインラインの中のブロックか {@code in} と、囲む相対位置のインライン要素のずれ {@code d}（{dx, dy}。null で 0）を足す（CSS 2.1 §9.2.1.1。置く位置だけで、
     * 流れの位置は変えない。BX-345 ⑮）。
     */
    void inlineRelative(boolean in, float[] d) {
        inInline = in;
        inlineRelX = d == null ? 0 : d[0];
        inlineRelY = d == null ? 0 : d[1];
    }

    /**
     * float を流れに影響させずに置く（{@code x}, {@code y} はチャンク基準の border-box の左上）。自分と、囲むインライン要素 {@code in}（無ければ
     * null）の相対位置のずれは置く位置だけに足す（除外領域は変えない。CSS 2.2 §9.4.3）。
     */
    void addFloat(LayoutFragment f, float x, float y, InlineSpans.Open in) {
        grow();
        frags[n] = f;
        float[] rel = f.relativeOffset(s);
        if (rel != null) { x += rel[0]; y += rel[1]; }
        if (in != null) { x += in.relX; y += in.relY; }
        xs[n] = x;
        ys[n++] = y;
        if (f.pending != null) {
            if (pend == null) pend = new ArrayList<>();
            for (PendingOof p : f.pending) {
                PendingOof q = p.lift(x, y, f.box);
                for (InlineSpans.Open o = in; o != null; o = o.parent) q = q.through(o.box); // 囲むインライン要素も包含ブロックになれる
                pend.add(q);
            }
        }
    }

    /**
     * 流れの外の子: 今の流れの位置（内容ボックスの左・次の子が来るはずの上端。{@link #flowY}）を静的位置として渡す（CSS 2.2 §10.6.4 の仮の箱。
     * 続く余白の下。余白が親の上へ抜ける間は親の内容ボックスの上端。Chrome と同じ）。右から左の親（{@code space} は子の制約）では、点は箱の右の辺
     * （CSS 2.2 §10.3.7。BX-344）。
     */
    void addOutOfFlow(BoxNode child, ConstraintSpace space) {
        if (pend == null) pend = new ArrayList<>();
        PendingOof p = new PendingOof(child, 0, flowY(), Float.NaN, Float.NaN, 0, 0, n, OofPath.of(child)); // 次の子は塊の n 番目
        pend.add(space.containerRtl() ? p.at(space.availableWidth, p.y(), true) : p);
    }

    /** 行を作らない連なりの中の流れの外の子（{@code out} は連なりの原点から）: 高さ 0 の素通しの箱と同じ位置を連なりの原点にする。次の子は塊の n 番目。 */
    void addOutOfFlow(PendingOof[] out) {
        if (pend == null) pend = new ArrayList<>();
        float y = hypothetical(0, 0) + inlineRelY;
        for (PendingOof p : out) pend.add(p.before(inlineRelX, y, n));
    }

    /**
     * 塊を出るときの流れの状態（{@code blank} は塊が流れの中のブロックも行も持たないか、{@code floats} は塊が置いた float）。前回の塊 {@code pc} か前の塊
     * {@code previous}（どちらも無ければ null）と同じ値なら、その物を共有する。前回とは float の中身まで比べない: float は囲む箱へ順に渡るので、入れ子の段ごとに
     * 並べて比べると深さの 2 乗になる。
     */
    FlowExit exit(boolean blank, FlowEntry.Behind behind, FloatSpace floats, FlowChunk pc, FlowChunk previous) {
        if (pc != null && pc.facts instanceof FlowExit e && leaves(e, blank, behind)
                && (e.floats() == floats || e.floats().isEmpty() && floats.isEmpty())) return e;
        if (previous != null && previous.facts instanceof FlowExit e && leaves(e, blank, behind) && e.floats().equals(floats)) return e;
        return new FlowExit(started, cleared, pos, neg, leadPos, leadNeg, marker != null, blank, behind, floats);
    }

    /** float のほかが {@code e} と同じか。 */
    private boolean leaves(FlowExit e, boolean blank, FlowEntry.Behind behind) {
        return e.started() == started && e.cleared() == cleared && Float.compare(e.pos(), pos) == 0 && Float.compare(e.neg(), neg) == 0
                && Float.compare(e.leadPos(), leadPos) == 0 && Float.compare(e.leadNeg(), leadNeg) == 0 && e.unmarked() == (marker != null) && e.blank() == blank && e.behind() == behind;
    }

    FlowChunk build(BoxChunk source, ConstraintSpace space, FlowEntry in, FlowExit out) {
        LayoutFragment[] fs = n == frags.length ? frags : java.util.Arrays.copyOf(frags, n);
        float[] x = n == xs.length ? xs : java.util.Arrays.copyOf(xs, n);
        float[] y = n == ys.length ? ys : java.util.Arrays.copyOf(ys, n);
        return new FlowChunk(source, space, fs, x, y, LayoutUnit.snap(cursor), null, pend == null ? null : pend.toArray(PendingOof.NONE), in, out);
    }
}
