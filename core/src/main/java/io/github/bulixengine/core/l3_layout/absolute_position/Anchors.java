package io.github.bulixengine.core.l3_layout.absolute_position;

import io.github.bulixengine.core.l2_document.box_tree.box_node.BoxNode;

import io.github.bulixengine.core.l3_layout.layout_fragment.ChunkedFlow;
import io.github.bulixengine.core.l3_layout.layout_fragment.LayoutFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.LineFragment;
import io.github.bulixengine.core.l3_layout.layout_fragment.PlacedFragment;
import io.github.bulixengine.core.l3_layout.flow_placement.WritingModeConverter;
import io.github.bulixengine.core.l3_layout.constraint_space.FormattingKind;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 包含ブロックの中のアンカー（Engine v3 BX-179。CSS Anchor Positioning 1 §2）。流れの外の子を置く包含ブロックが、自分の中身（流れの
 * 塊・行・同じ回に先に置いた流れの外の断片）から {@code anchor-name} の要素と、ポップオーバーの呼び出し元（{@code popovertarget}）を
 * 探し、矩形を包含ブロックの border-box 基準で返す。
 *
 * <p>断片は不変で絶対座標を持たないので、包含ブロックの外にあるアンカーは見つからない（仕様の「受け入れられるアンカー」は包含ブロック
 * の中の要素が主。文書の根が包含ブロックなら文書全体）。名前が重なれば文書順で最初のもの（旧 {@code LayoutReads.findAnchor} と同じ）。
 * 表は最初の問い合わせで 1 回だけ作り、流れの外の断片を置くたびに足す（使わない包含ブロックでは作らない）。</p>
 *
 * <p>アンカーごとに、包含ブロックから降りる途中で通ったスクロールコンテナ（包含ブロック自身は含まない）を覚える（{@link Hit#scrollers}。
 * G8）。矩形は全てのスクロールコンテナが初期位置にあるときの位置で、覚えたスクロール量でずらすのは {@link AnchorPlacement}。</p>
 *
 * <p>矩形は包含ブロックの書字方向の論理の枠（BX-326 ④）。書字方向の根（{@code OrthogonalFlow}）の中の断片は根の軸で並ぶので、根を
 * 通るたびに根の軸から外の軸へ写す枠（{@link Frame}）を重ねる（旧は根の中の位置をそのまま足し、縦書きの根の中のアンカーの矩形が
 * 軸の入れ替わったままだった）。</p>
 */
public final class Anchors {
    private final ChunkedFlow flow;
    private final LineFragment[] lines;
    private final float insetL, insetT;
    private final boolean rtl;
    private static final BoxNode[] NO_SCROLLERS = new BoxNode[0];

    /** 断片の中の論理の矩形を包含ブロックの枠へ写す（書字方向の根を通るたびに重ねる）。 */
    @FunctionalInterface
    private interface Frame {
        float[] rect(float x, float y, float w, float h);
    }

    private static final Frame IDENTITY = (x, y, w, h) -> new float[]{x, y, w, h};

    /** アンカーの矩形 {x, y, 幅, 高さ} と、その上の（包含ブロックより下の）スクロールコンテナ（外から順）。 */
    record Hit(float[] rect, BoxNode[] scrollers) { }

    private Map<String, Hit> named, invokers;
    /** インライン要素の行ごとの箱を囲む矩形（同じ要素の箱を集める。表を作る間だけ）。 */
    private Map<BoxNode, float[]> spans;
    /** 表を作る前に置いた流れの外の断片（作るときに文書順の後ろとして足す）。 */
    private List<PlacedFragment> early;

    private Anchors(ChunkedFlow flow, LineFragment[] lines, float insetL, float insetT, boolean rtl) {
        this.flow = flow;
        this.lines = lines;
        this.insetL = insetL;
        this.insetT = insetT;
        this.rtl = rtl;
    }

    /**
     * 中身が流れ {@code flow} と行 {@code lines}（内容ボックスの左上が border-box の {@code (insetL, insetT)}）の包含ブロック。{@code rtl} は
     * 包含ブロックの {@code direction}（論理の語の向き。{@link AnchorLogical}）。
     */
    public static Anchors of(ChunkedFlow flow, LineFragment[] lines, float insetL, float insetT, boolean rtl) {
        return new Anchors(flow, lines, insetL, insetT, rtl);
    }

    /** 包含ブロックの {@code direction} が rtl か。 */
    boolean rtl() {
        return rtl;
    }

    /** 名前 {@code name} のアンカー（無ければ null）。 */
    Hit named(String name) {
        build();
        return named.get(name);
    }

    /** id が {@code id} のポップオーバーを呼び出す要素（{@code popovertarget}）の矩形（暗黙のアンカー。無ければ null）。 */
    Hit invoker(String id) {
        build();
        return invokers.get(id);
    }

    /** 同じ回に置いた流れの外の断片を、後ろの断片のアンカーにする（文書順で先のもの）。 */
    void placed(PlacedFragment p) {
        if (named != null) {
            collect(p.frag(), p.x(), p.y(), IDENTITY, NO_SCROLLERS);
        } else {
            if (early == null) early = new java.util.ArrayList<>();
            early.add(p);
        }
    }

    private void build() {
        if (named != null) return;
        named = new HashMap<>();
        invokers = new HashMap<>();
        spans = new java.util.IdentityHashMap<>();
        if (lines != null) lines(lines, insetL, insetT, IDENTITY, NO_SCROLLERS);
        if (flow != null) flow.forEach((c, x, y) -> collect(c, insetL + x, insetT + y, IDENTITY, NO_SCROLLERS));
        if (early != null) for (PlacedFragment p : early) collect(p.frag(), p.x(), p.y(), IDENTITY, NO_SCROLLERS);
        early = null;
    }

    /** 断片 {@code f}（枠 {@code fr} の中の {@code (x, y)}）とその中身。 */
    private void collect(LayoutFragment f, float x, float y, Frame fr, BoxNode[] scrollers) {
        BoxNode b = f.box;
        if (b != null && b.pseudo == BoxNode.Pseudo.NONE) record(b, fr.rect(x, y, f.width, f.height), scrollers);
        if (f.isOuter()) { // 書字方向の根: 中の断片は根の軸で、外の断片の (x, y) に重なる
            LayoutFragment in = f.inner();
            int own = FormattingKind.ownFlow(f.box), outer = f.space.writingMode;
            float iw = in.width, ih = in.height;
            Frame root = (x1, y1, w1, h1) -> {
                float[] r = WritingModeConverter.between(own, outer, x1, y1, w1, h1, iw, ih);
                return fr.rect(x + r[0], y + r[1], r[2], r[3]);
            };
            collect(in, 0, 0, root, scrollers);
            return;
        }
        // スクロールコンテナの中身（流れの子と、包含ブロックがそのコンテナの流れの外の子）はコンテナと一緒にスクロールする
        BoxNode[] inner = b != null && b.style.facts.scrollContainer ? with(scrollers, b) : scrollers;
        float cx = x + f.insetLeft, cy = y + f.insetTop;
        if (f.lines != null) lines(f.lines, cx, cy, fr, inner);
        if (f.flow != null) f.flow.forEach((c, x1, y1) -> collect(c, cx + x1, cy + y1, fr, inner));
        if (f.oof != null) for (PlacedFragment p : f.oof) collect(p.frag(), x + p.x(), y + p.y(), fr, inner);
    }

    private static BoxNode[] with(BoxNode[] chain, BoxNode b) {
        BoxNode[] out = java.util.Arrays.copyOf(chain, chain.length + 1);
        out[chain.length] = b;
        return out;
    }

    private void lines(LineFragment[] ls, float ox, float oy, Frame fr, BoxNode[] scrollers) {
        for (LineFragment l : ls) {
            float lx = ox + l.x(), ly = oy + l.y();
            for (PlacedFragment a : l.atoms()) collect(a.frag(), lx + a.x(), ly + a.y(), fr, scrollers);
            for (LineFragment.Span sp : l.spans()) { // インライン要素は行ごとの箱を囲む矩形
                if (sp.box().pseudo != BoxNode.Pseudo.NONE) continue;
                float[] r = fr.rect(lx + sp.x(), ly + sp.y(), sp.width(), sp.height());
                float[] prev = spans.get(sp.box());
                if (prev != null) {
                    float x0 = Math.min(prev[0], r[0]), y0 = Math.min(prev[1], r[1]);
                    prev[2] = Math.max(prev[0] + prev[2], r[0] + r[2]) - x0;
                    prev[3] = Math.max(prev[1] + prev[3], r[1] + r[3]) - y0;
                    prev[0] = x0;
                    prev[1] = y0;
                } else {
                    spans.put(sp.box(), r);
                    record(sp.box(), r, scrollers);
                }
            }
        }
    }

    private void record(BoxNode b, float[] rect, BoxNode[] scrollers) {
        var an = b.style.rare.anchorName;
        List<String> ns = an != null ? an.names() : List.of();
        boolean invokes = b.popover() != null && b.popover().invokes() != null;
        if (ns.isEmpty() && !invokes) return;
        Hit h = new Hit(rect, scrollers);
        for (String n : ns) named.putIfAbsent(n, h);
        if (invokes) invokers.putIfAbsent(b.popover().invokes(), h);
    }

}
