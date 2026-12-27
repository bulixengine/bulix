package io.github.bulixengine.core.paint.scene;

import io.github.bulixengine.core.box.BoxChildren;
import io.github.bulixengine.core.box.BoxKind;
import io.github.bulixengine.core.box.BoxNode;
import io.github.bulixengine.core.layout.fragment.FlowChunk;
import io.github.bulixengine.core.layout.fragment.LayoutSession;
import io.github.bulixengine.core.layout.fragment.LineFragment;
import io.github.bulixengine.core.layout.fragment.LinePiece;
import io.github.bulixengine.core.paint.scene.SceneInlineBuilder.Child;
import io.github.bulixengine.core.paint.scene.SceneInlineBuilder.Draft;

import java.util.ArrayList;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * 1 つの子の並び（行だけの箱の子か、流れの 1 つの塊の子）の下書きと、行の中のインラインの箱の下書き（層を組む間だけの作業域。M8-24）。
 *
 * <p>行だけの箱は全ての子の下書きを文書の順に作る（{@link #all}）。流れの塊は子を登録し（{@link #cover}）、行に出た箱の下書きだけを、囲む
 * インラインの箱から順に作る（{@link #of}）。登録は塊の子だけをたどるので、塊を 1 つ組み直す費用は流れの長さに依らない（以前は行の片ごとに
 * 持ち主の子を先頭から探し、下書きを 1 つ足すたびに全ての子の番号の表を作った）。</p>
 */
final class InlineDrafts {
    /** 並びの直接の子（文書の順）。 */
    final List<Child> children;
    private final LatestBoxes latest;
    /** 内容の幅（% の辺の基準）。 */
    private final float cbw;
    private final LayoutSession session;
    /** ブロックの文字の箱の行なら、その箱の下書き（全ての片がこの箱のもの）。それ以外は null。 */
    private final Draft text;
    /** 箱の下書き。原子は、囲むインラインの箱の下書き（箱の効果・重ねの文脈が中の原子にも掛かる。M8-16 ㉓）。{@link #text} があれば null。 */
    private final Map<BoxNode, Draft> drafts;
    /** 並びの直接の子のおよその数（表の始めの大きさ）。 */
    private final int size;
    /** 登録した箱 → 囲むインラインの箱（並びの直接の子は null）と、並びの直接の子（最新の箱も）の文書の順の番号。行だけの箱では null。 */
    private Map<BoxNode, BoxNode> around;
    private Map<Object, Integer> order;
    /** 登録したインラインの箱（文書の順。流れの外の層を置く箱を探す）。 */
    private List<BoxNode> inlines;
    /** 並びの頭から番号を見た項目の数と、その最大の番号。 */
    private int ranked, highest = -1;

    /** {@code kids} は並びの直接の子のおよその数。 */
    InlineDrafts(int kids, LatestBoxes latest, float cbw, LayoutSession session) {
        this.size = Math.max(1, kids);
        this.drafts = new IdentityHashMap<>(size);
        this.children = new ArrayList<>(0);
        this.text = null;
        this.latest = latest;
        this.cbw = cbw;
        this.session = session;
    }

    /** ブロックの文字の箱の行（片は全て、その箱の下書き {@code text} のもの）。 */
    InlineDrafts(Draft text, LayoutSession session) {
        this.size = 0;
        this.drafts = null;
        this.children = text.children;
        this.text = text;
        this.latest = null;
        this.cbw = 0f;
        this.session = session;
    }

    /** 行だけの箱 {@code owner}（最新の箱 {@code latestOwner}）の子の下書きを、文書の順に全て作る。 */
    void all(BoxNode owner, BoxNode latestOwner) {
        children(owner, latestOwner, null);
    }

    /** {@code owner} の子の下書きを、囲むインラインの箱の下書き {@code parent}（無ければ null で、並び）に足す。 */
    private void children(BoxNode owner, BoxNode latestOwner, Draft parent) {
        for (int i = 0, n = owner.flow.size(); i < n; i++) {
            BoxNode c = owner.flow.get(i), lc = latestOwner.flow.get(i);
            if (c.kind == BoxKind.NONE || c.outOfFlowPositioned()) continue;
            if (c.kind.atomicInline()) {
                if (parent != null) drafts.put(c, parent);
            } else if (c.kind == BoxKind.CONTENTS) {
                children(c, lc, parent);
            } else {
                Draft d = SceneInlineBuilder.inlineDraft(c, lc, cbw, session);
                (parent != null ? parent.children : children).add(new Child(d, 0f, 0f));
                drafts.put(c, d);
                if (c.kind != BoxKind.TEXT) children(c, lc, d);
            }
        }
    }

    /** 流れの塊 {@code fc} の子を登録する（下書きは行に出たときに作る）。 */
    void cover(FlowChunk fc) {
        fc.forEachChild(this::cover);
    }

    /** 箱の子の全て {@code kids} を登録する。 */
    void cover(BoxChildren kids) {
        for (int i = 0, n = kids.size(); i < n; i++) cover(kids.get(i));
    }

    /** 並びの子 {@code child} と、その中のインラインの箱の子を登録する。 */
    private void cover(BoxNode child) {
        if (around == null) {
            around = new IdentityHashMap<>(size);
            order = new IdentityHashMap<>(size);
            inlines = new ArrayList<>(0);
        }
        if (child.kind == BoxKind.INLINE) latest.expandSubtree(child);
        cover(child, null);
    }

    private void cover(BoxNode c, BoxNode in) {
        if (c.kind == BoxKind.CONTENTS) {
            for (int i = 0, n = c.flow.size(); i < n; i++) cover(c.flow.get(i), in);
            return;
        }
        if (c.kind == BoxKind.NONE || c.outOfFlowPositioned()) return;
        around.put(c, in);
        if (in == null) {
            int at = order.size();
            order.put(c, at);
            order.putIfAbsent(latest.of(c), at);
        }
        if (c.kind != BoxKind.INLINE) return;
        inlines.add(c);
        for (int i = 0, n = c.flow.size(); i < n; i++) cover(c.flow.get(i), c);
    }

    /** 流れの外の層を置く箱 {@code hosts} を探す先: 登録したインラインの箱（文書の順）。行だけの箱では {@code hosts} の全て。 */
    List<BoxNode> inlines(Collection<BoxNode> hosts) {
        return around != null ? inlines : new ArrayList<>(hosts);
    }

    /** 箱 {@code box} の下書き（登録した箱で無ければ、囲むインラインの箱の下書きから順に作る）。並びに無い箱は null。 */
    Draft of(BoxNode box) {
        if (text != null) return text;
        Draft d = drafts.get(box);
        if (d != null || around == null || !around.containsKey(box)) return d;
        BoxNode in = around.get(box);
        d = SceneInlineBuilder.inlineDraft(box, latest.of(box), cbw, session);
        if (in == null) insert(d, order.get(box));
        else of(in).add(d, 0f, 0f);
        drafts.put(box, d);
        return d;
    }

    /** 原子か流れの中のブロック {@code box} の層を入れる子の並び（囲むインラインの箱の子。無ければこの並び）。 */
    List<Child> around(BoxNode box) {
        if (text != null) return children;
        Draft d = drafts.get(box);
        if (d != null) return d.children;
        BoxNode in = around != null ? around.get(box) : null;
        return in != null ? of(in).children : children;
    }

    /** 行 {@code lines} に片か箱の範囲のある箱の下書きを作る。 */
    void appear(LineFragment[] lines) {
        for (LineFragment l : lines) {
            for (LinePiece p : l.pieces()) of(p.text());
            for (LineFragment.Span sp : l.spans()) of(sp.box());
        }
    }

    /**
     * 並びの直接の子の下書き {@code d}（文書の順の番号 {@code mine}）を、番号の大きい最初の項目の前に差し込む（M9-2C ②。末尾に足すと後の兄弟の
     * ブロックの層より後になり、置いた流れの外の層が後の兄弟の上に出る）。番号の無い項目（描く側が足した箱）は飛ばす。
     */
    private void insert(Draft d, int mine) {
        for (; ranked < children.size(); ranked++) highest = Math.max(highest, rank(children.get(ranked)));
        int at = children.size();
        if (mine < highest) for (at = 0; rank(children.get(at)) <= mine; ) at++;
        children.add(at, new Child(d, 0f, 0f));
    }

    private int rank(Child c) {
        Integer at = order.get(c.item() instanceof Draft k ? k.box : ((SceneLayer) c.item()).box);
        return at != null ? at : -1;
    }
}
