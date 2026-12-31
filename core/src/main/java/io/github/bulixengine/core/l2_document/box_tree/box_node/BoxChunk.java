package io.github.bulixengine.core.l2_document.box_tree.box_node;

import io.github.bulixengine.core.l2_document.box_tree.box_types.BoxKind;
import io.github.bulixengine.core.l2_document.box_tree.box_types.MarkerRules;
import io.github.bulixengine.core.l2_document.css.computed_style.ParentChange;

/**
 * 子の不変チャンク（Engine v3 BX-170）。最大 {@link BoxChildren#MAX_CHUNK} 個の {@link BoxNode} を持つ。
 * 子が {@link BoxChildren#CHUNK} 個以下の親では、これがそのまま子の並び（{@link BoxChildren}）になる。
 *
 * <p>レイアウトはチャンク単位で {@code (BoxChunk ==, ConstraintSpace)} を鍵に {@code FlowChunk} を使い回す。
 * {@code equals} は定義しない（同一性）。</p>
 */
public final class BoxChunk extends BoxChildren {
    /** 子の無い並び（全ての葉が共有する）。 */
    public static final BoxChunk EMPTY = new BoxChunk(new BoxNode[0]);

    private final BoxNode[] items;
    /** 中身の事実（構築時に 1 回だけ求める不変の導出値）: インライン水準の子・ブロック水準の子があるか。 */
    private final boolean inline, block, floats, contents, ordinals, table;
    /** {@code display: contents} の子のどれかの中身が 2 塊以上か（中身のそのまた中身も。レイアウトは中身の塊ごとに分けて組む。BX-369）。 */
    private final boolean longContents;
    /** 項目でないかもしれない子の部分木の中に、この並びの項目と同じ {@code list-item} カウンタで数えるマーカーがあるか（{@code MarkerBoxes#renumber}）。 */
    private final boolean nested;
    /**
     * 流れの中のブロック水準の子（float・流れの外の箱でないもの）があるか・インライン要素として辿る子の内容の中にそれか float があるか
     * （インラインの中のブロック。CSS 2.1 §9.2.1.1。G1。float は BX-326 ③から: 持ち主のブロックの流れが float として置く）。辿る規則は
     * 行を組む側（{@code InlineItems#descends}）と同じで、ブロック水準の箱（float を含む）の中へは降りない。
     */
    private final boolean inFlowBlock, blockInInline;
    /** 全ての子が自分自身をレイアウトの入力とするか（{@link BoxNode#layout}。BX-176）。 */
    private final boolean self;
    /** 子かその部分木（{@link BoxNode#flow}）のどれかが補間を宣言しているか（{@code StyleFacts#declaresMotion}。BX-278）。 */
    private final boolean motion;

    /** {@code items} の所有権を受け取る（呼び出し側は以後書き換えない）。 */
    public BoxChunk(BoxNode[] items) {
        this.items = items;
        boolean in = false, bl = false, fl = false, co = false, od = false, ne = false, tb = false, sf = true, ib = false, bi = false, mo = false, lc = false;
        for (BoxNode b : items) {
            if (b.layout != b) sf = false;
            if ((b.style != null && b.style.facts.declaresMotion) || b.flow.declaresMotion()) mo = true;
            if (b.kind.tableInternal()) tb = true;
            BoxNode m = b.marker();
            if (m != null && m.ordinal() != MarkerRules.NO_ORDINAL) od = true;
            if (b.kind == BoxKind.CONTENTS) { // 中身の事実を引き継ぐ（中身のチャンクは構築済み）
                co = true;
                lc |= b.flow.chunkCount() > 1 || b.flow.hasLongContents();
                od |= b.children.hasOrdinalMarkers(); // 中身の項目は親の項目として数える（MarkerBoxes#renumber が中へ辿る）
                ne |= b.children.hasNestedOrdinals();
                in |= b.flow.hasInline();
                bl |= b.flow.hasBlock();
                fl |= b.flow.hasFloat();
                tb |= b.flow.hasTableInternal();
                ib |= b.flow.hasInFlowBlock();
                bi |= b.flow.hasBlockInInline();
                continue;
            }
            if (!ne && (b.children.hasOrdinalMarkers() || b.children.hasNestedOrdinals()) && !MarkerRules.ownsNumbers(b.style)) ne = true;
            var pos = b.kind == BoxKind.NONE || b.kind == BoxKind.TEXT ? null : b.style.box.position;
            boolean outOfFlow = pos == io.github.bulixengine.core.l2_document.css.keyword_types.Position.ABSOLUTE
                    || pos == io.github.bulixengine.core.l2_document.css.keyword_types.Position.FIXED;
            if (b.kind.blockLevel() && !b.style.facts.floating && !outOfFlow) ib = true;
            else if (!b.kind.blockLevel() && b.kind != BoxKind.NONE && b.kind != BoxKind.TEXT && !b.kind.atomicInline() && !outOfFlow
                    && (b.flow.hasInFlowBlock() || b.flow.hasBlockInInline() || b.flow.hasFloat())) bi = true;
            if (b.kind.blockLevel() && b.style.facts.floating) fl = true;
            if (b.kind.blockLevel()) bl = true;
            else if (b.kind == BoxKind.INLINE || b.kind.atomicInline() || (b.kind == BoxKind.TEXT && !b.collapsibleWhitespace())) in = true;
        }
        this.inline = in;
        this.block = bl;
        this.floats = fl;
        this.contents = co;
        this.longContents = lc;
        this.ordinals = od;
        this.nested = ne;
        this.table = tb;
        this.self = sf;
        this.inFlowBlock = ib;
        this.blockInInline = bi;
        this.motion = mo;
    }

    /** 全ての子が自分自身をレイアウトの入力とするか（BX-176）。 */
    boolean self() { return self; }

    /**
     * 子を {@link BoxNode#layout} に替えたチャンク（BX-176）。{@code prev}（前回のレイアウトの入力の側の同じ位置のチャンク）と中身が同じなら
     * その参照（描画だけの変化でレイアウトのチャンク単位の照合を外さない）。
     */
    BoxChunk layoutChunk(BoxChunk prev) {
        if (self) return this;
        BoxNode[] out = new BoxNode[items.length];
        for (int i = 0; i < out.length; i++) out[i] = items[i].layout;
        return prev != null && prev.sameItems(out, 0, out.length) ? prev : new BoxChunk(out);
    }

    /** 表の内部の箱（{@link BoxKind#tableInternal()}）を含むか（{@code display: contents} の中身を含む。匿名の表の箱を作るかの判定）。 */
    public boolean hasTableInternal() { return table; }

    /** 番号に依るマーカー（{@code MarkerBoxes}）を持つ子を含むか（親が子の並びを組み直したら数え直す）。 */
    public boolean hasOrdinalMarkers() { return ordinals; }

    @Override public boolean hasNestedOrdinals() { return nested; }

    /** 子かその部分木のどれかが補間（{@code animation}・{@code transition}）を宣言しているか。 */
    public boolean declaresMotion() { return motion; }

    /** {@code display: contents} の子を含むか（レイアウトは中身を開いて並べる）。 */
    public boolean hasContents() { return contents; }

    @Override public boolean hasLongContents() { return longContents; }

    /** float の子（ブロック水準）を含むか。 */
    public boolean hasFloat() { return floats; }

    /** 畳まれない文字の節かインライン要素を含むか。 */
    public boolean hasInline() { return inline; }

    /** ブロック水準の子（{@link BoxKind#blockLevel()}）を含むか。 */
    public boolean hasBlock() { return block; }

    /** 流れの中のブロック水準の子（float・流れの外の箱でない）を含むか（{@code display: contents} の中身を含む）。 */
    public boolean hasInFlowBlock() { return inFlowBlock; }

    /** インライン要素として辿る子の内容の中に、流れの中のブロック水準の箱か float があるか（インラインの中のブロック。CSS 2.1 §9.2.1.1）。 */
    public boolean hasBlockInInline() { return blockInInline; }

    @Override public int size() { return items.length; }
    @Override public int chunkCount() { return 1; }
    @Override public BoxChunk chunk(int i) {
        if (i != 0) throw new IndexOutOfBoundsException(i);
        return this;
    }
    @Override public BoxNode get(int index) { return items[index]; }

    /** 節 {@code node} の箱（{@code hint} の位置を先に見る）。無ければ null。 */
    public BoxNode find(io.github.bulixengine.core.l2_document.dom.node_tree.HtmlNode node, int hint) {
        if (hint >= 0 && hint < items.length && items[hint].node == node) return items[hint];
        for (BoxNode b : items) if (b.node == node) return b;
        return null;
    }

    /** 親の変化 {@code change} で解き直しになる子（{@link #asks(BoxNode, ParentChange)}）を含むか。 */
    public boolean asks(ParentChange change) {
        for (BoxNode b : items) if (asks(b, change)) return true;
        return false;
    }

    /** 要素の子 {@code b} が、親から受け取った継承しない値の変化で解き直しになるか（文字の節は親の継承群だけで決まる。BX-369）。 */
    public static boolean asks(BoxNode b, ParentChange change) {
        return b.node.nodeType == io.github.bulixengine.core.l2_document.dom.dom_types.NodeType.ELEMENT && b.style.asks(change);
    }

    /** {@code list} の {@code from} から末尾までが、中身と同じ参照で同じ数だけ並んでいるか。 */
    public boolean sameItems(java.util.List<BoxNode> list, int from) {
        if (list.size() - from != items.length) return false;
        for (int i = 0; i < items.length; i++) if (items[i] != list.get(from + i)) return false;
        return true;
    }

    /** 中身が {@code other} の {@code from} から同じ参照で並んでいるか。 */
    boolean sameItems(BoxNode[] other, int from, int to) {
        if (to - from != items.length) return false;
        for (int i = 0; i < items.length; i++) if (items[i] != other[from + i]) return false;
        return true;
    }
}
