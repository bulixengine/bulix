package com.nishiyu.enderframelib.core.layout.fragment;

import com.nishiyu.enderframelib.core.box.BoxNode;

/**
 * 不変のレイアウト出力（Engine v3 M2a）。{@code (BoxNode, ConstraintSpace) → LayoutFragment} の純粋な変換の結果で、
 * 作った後は一切書き換えない。一時的な通信欄（旧 {@code overrideWidth}・{@code floatSpace}）は持たない。
 *
 * <p>入力の {@link #box} と {@link #space} を自分で持つので、断片がそのままキャッシュのスロットになる
 * （{@code box == 子 && space.equals(制約)} なら使い回せる）。</p>
 *
 * <p>余白の相殺: 親と相殺できる上下の余白は、正の最大と負の最小の組（margin strut）として外へ出す。
 * 親はこれを兄弟の間・自分の上下と組み合わせる（{@link BlockFlow}）。</p>
 */
public final class LayoutFragment {
    /** 元の箱（匿名のインラインの塊は null）。 */
    public final BoxNode box;
    /** この断片を作った制約。 */
    public final ConstraintSpace space;
    /** border-box の寸法。 */
    public final float width, height;
    /** ブロックの流れでの左の余白（auto の中央寄せを解いた後）。 */
    public final float marginLeft;
    /** 外へ出す上・下の余白（正の最大・負の最小）。親と相殺しない箱では自分の余白だけ。 */
    public final float topPos, topNeg, bottomPos, bottomNeg;
    /** 内容ボックスの左上（border-box の左上から。パディング＋枠線）。 */
    public final float insetLeft, insetTop;
    /** 高さ 0 で上下の余白が素通しに相殺される箱か。 */
    public final boolean collapseThrough;
    /** 子の断片（ブロック・flex の子。無ければ null）。 */
    public final ChunkedFlow flow;
    /** インライン整形の行（無ければ null）。 */
    public final LineFragment[] lines;
    /** 包含ブロックへ渡す流れの外の子孫の静的位置（border-box 基準。無ければ null）。 */
    final OutOfFlow.Pending[] pending;
    /** この箱が包含ブロックとして置いた流れの外の断片（無ければ null）。 */
    public final PlacedFragment[] oof;
    /**
     * ベースラインの組（M8-6 ④。CSS Box Alignment 3 §9.1。border-box の上端から）: 最初と最後のベースライン。整形コンテキストが決めた値
     * （flex・グリッドの最初の行の揃え・表の最初の行・置換要素の部品）か、行と子の流れから求めた値（{@link Baselines#derive}）。持たない（NaN）
     * ことが合成の印で、揃える側が自分の文脈の縁から合成する（{@link Baselines#resolve}）。
     */
    public final float firstBaseline, lastBaseline;
    /** 組の種類（{@link Baselines#FIRST_CENTRAL}・{@link Baselines#LAST_CENTRAL}: 中央のベースライン。無ければアルファベット）。 */
    public final byte baselineKinds;
    /**
     * この断片の部分木が置いた float の除外領域（自分の border-box 基準）。独立した整形コンテキストを作らないブロックだけが持ち、
     * 親が後ろの兄弟に避けさせる（{@link Floats}）。無ければ {@link Floats.Space#EMPTY}。
     */
    final Floats.Space floatsOut;
    /**
     * 段組の容器の希少な出力（列の間の線と、断片化の器を受けて組んだときの器の切れ目。{@link ColumnOutput}）。段組でない箱は null。
     */
    final ColumnOutput columns;

    LayoutFragment(BoxNode box, ConstraintSpace space, float width, float height, float marginLeft,
                   float topPos, float topNeg, float bottomPos, float bottomNeg, float insetLeft, float insetTop,
                   boolean collapseThrough, ChunkedFlow flow, LineFragment[] lines, OutOfFlow.Pending[] pending,
                   PlacedFragment[] oof) {
        this(box, space, width, height, marginLeft, topPos, topNeg, bottomPos, bottomNeg, insetLeft, insetTop, collapseThrough,
                flow, lines, pending, oof, Float.NaN);
    }

    LayoutFragment(BoxNode box, ConstraintSpace space, float width, float height, float marginLeft,
                   float topPos, float topNeg, float bottomPos, float bottomNeg, float insetLeft, float insetTop,
                   boolean collapseThrough, ChunkedFlow flow, LineFragment[] lines, OutOfFlow.Pending[] pending,
                   PlacedFragment[] oof, float baseline) {
        this(box, space, width, height, marginLeft, topPos, topNeg, bottomPos, bottomNeg, insetLeft, insetTop, collapseThrough,
                flow, lines, pending, oof, baseline, Floats.Space.EMPTY);
    }

    LayoutFragment(BoxNode box, ConstraintSpace space, float width, float height, float marginLeft,
                   float topPos, float topNeg, float bottomPos, float bottomNeg, float insetLeft, float insetTop,
                   boolean collapseThrough, ChunkedFlow flow, LineFragment[] lines, OutOfFlow.Pending[] pending,
                   PlacedFragment[] oof, float baseline, Floats.Space floatsOut) {
        this(box, space, width, height, marginLeft, topPos, topNeg, bottomPos, bottomNeg, insetLeft, insetTop, collapseThrough,
                flow, lines, pending, oof, baseline, floatsOut, null);
    }

    LayoutFragment(BoxNode box, ConstraintSpace space, float width, float height, float marginLeft,
                   float topPos, float topNeg, float bottomPos, float bottomNeg, float insetLeft, float insetTop,
                   boolean collapseThrough, ChunkedFlow flow, LineFragment[] lines, OutOfFlow.Pending[] pending,
                   PlacedFragment[] oof, float baseline, Floats.Space floatsOut, ColumnOutput columns) {
        this(box, space, width, height, marginLeft, topPos, topNeg, bottomPos, bottomNeg, insetLeft, insetTop, collapseThrough,
                flow, lines, pending, oof, baseline, baseline, Float.isNaN(baseline) ? Baselines.DERIVE : Baselines.OWN_KIND, floatsOut, columns);
    }

    /**
     * 組を明示する形。{@code kinds} は組の種類の印（{@link Baselines#OWN_KIND} なら箱自身の主なベースライン）、{@link Baselines#DERIVE}
     * なら {@code first}・{@code last} を読まずに行と子の流れから求める。明示した NaN は「組を持たない」（直交する書字方向の根）。
     */
    LayoutFragment(BoxNode box, ConstraintSpace space, float width, float height, float marginLeft,
                   float topPos, float topNeg, float bottomPos, float bottomNeg, float insetLeft, float insetTop,
                   boolean collapseThrough, ChunkedFlow flow, LineFragment[] lines, OutOfFlow.Pending[] pending,
                   PlacedFragment[] oof, float first, float last, int kinds, Floats.Space floatsOut, ColumnOutput columns) {
        this.floatsOut = floatsOut;
        this.columns = columns;
        this.box = box;
        this.space = space;
        this.width = width;
        this.height = height;
        this.marginLeft = marginLeft;
        this.topPos = topPos;
        this.topNeg = topNeg;
        this.bottomPos = bottomPos;
        this.bottomNeg = bottomNeg;
        this.insetLeft = insetLeft;
        this.insetTop = insetTop;
        this.collapseThrough = collapseThrough;
        this.flow = flow;
        this.lines = lines;
        this.pending = pending;
        this.oof = oof;
        boolean own = box != null && Baselines.central(box.style, space.writingMode);
        if (kinds == Baselines.DERIVE) {
            long f = Baselines.derive(box, lines, flow, insetTop, true, own), l = Baselines.derive(box, lines, flow, insetTop, false, own);
            this.firstBaseline = Baselines.position(f);
            this.lastBaseline = Baselines.position(l);
            this.baselineKinds = (byte) ((Baselines.centralOf(f) ? Baselines.FIRST_CENTRAL : 0) | (Baselines.centralOf(l) ? Baselines.LAST_CENTRAL : 0));
        } else {
            this.firstBaseline = first;
            this.lastBaseline = last;
            this.baselineKinds = (byte) (kinds != Baselines.OWN_KIND ? kinds : own ? Baselines.FIRST_CENTRAL | Baselines.LAST_CENTRAL : 0);
        }
    }

    /** 上下の余白を持たない（流れの余白と相殺しない）同じ断片（段組の中のスパナーを列の幅で組んだ断片。{@link Multicol#lift}）。 */
    LayoutFragment withoutBlockMargins() {
        return new LayoutFragment(box, space, width, height, marginLeft, 0, 0, 0, 0, insetLeft, insetTop, false, flow, lines, pending, oof,
                firstBaseline, lastBaseline, baselineKinds, floatsOut, columns);
    }

    /**
     * 段組の容器の列の間の線（{@code column-rule}。M3c）。矩形 {x, y, w, h} を border-box 基準で 4 つずつ並べた値。線が無ければ null。
     * 線の種類と幅はレイアウトの入力（{@code column-rule-style}・{@code -width}）で、色だけを描画が読む。
     */
    /**
     * 制約・子の流れ・置いた流れの外の断片だけを替えた断片（段組の列で、列をまたぐ流れの外の子孫を外した箱。{@link Fragmenter}。M8-7 ⑥）。
     * 寸法・余白・行・ベースラインはそのまま。
     */
    LayoutFragment withPlaced(ConstraintSpace s, ChunkedFlow f, PlacedFragment[] placed) {
        return new LayoutFragment(box, s, width, height, marginLeft, topPos, topNeg, bottomPos, bottomNeg, insetLeft, insetTop, collapseThrough,
                f, lines, pending, placed, firstBaseline, lastBaseline, baselineKinds, floatsOut, columns);
    }

    public float[] columnRules() {
        return columns != null ? columns.rules() : null;
    }

    /** 断片化の器（{@link Fragmentainer}）を受けて組んだ段組の容器の、次の器へ移る位置（border-box の上端から。無ければ null。M8-7 ①）。 */
    float[] fragmentBreaks() {
        return columns != null ? columns.breaks() : null;
    }

    /** 器を受けて組んだ段組の容器の、器の切れ目が変わり得る器の高さの最小の伸び（{@link ColumnOutput#shortage}。段組でなければ無限）。 */
    float fragmentShortage() {
        return columns != null ? columns.shortage() : Float.POSITIVE_INFINITY;
    }

    /**
     * 段組の列で切り出した断片か（M3c。同じ箱が列ごとに複数の断片になる。{@link Multicol}）。切り出した断片は制約に印を持つので、次のフレームの
     * 照合（{@link #matches}）で箱の全体の断片として使われない。
     */
    public boolean columnSlice() {
        return space.breakToken() != null;
    }

    /**
     * 切り出した断片の、物理の辺 {上, 右, 下, 左} ごとの「残す」印（1 は残す、0 は切り口。{@code box-decoration-break: slice}）。前の断片から続く
     * （{@code resumed}）なら論理の上の辺、次の断片へ続く（{@code continues}）なら論理の下の辺が切り口で、書字方向に従って物理の辺へ写す。
     * 切り出した断片でなければ null。描画が切り口の枠線・パディング・角丸を落とすのに読む。
     */
    public float[] sliceKeep() {
        BreakToken k = space.breakToken();
        if (k == null || !k.isSlice()) return null;
        return WritingModeConverter.physicalEdges(space.writingMode, k.resumed() ? 0 : 1, 1, k.continues() ? 0 : 1, 1);
    }

    /** この制約で作った、この箱の断片か（キャッシュの照合。{@code ==} の高速路つきの値等価）。 */
    public boolean matches(BoxNode b, ConstraintSpace s) {
        return box == b && (space == s || space.equals(s));
    }

    @Override
    public String toString() {
        return "Fragment[" + box + " " + width + "x" + height + "]";
    }
}
